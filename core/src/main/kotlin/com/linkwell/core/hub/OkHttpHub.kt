package com.linkwell.core.hub

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/** Lenient on input (unknown fields), exact on output. */
val HubJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

/**
 * OkHttp implementation of all hub APIs for one server.
 * Keeps the account session (cookie + CSRF) in memory only: it lasts 8 hours
 * on the hub and is re-opened by [com.linkwell.core.account.AccountSessions].
 */
class OkHttpHub(
  baseUrl: String,
  private val deviceToken: () -> String?,
  client: OkHttpClient = defaultClient(),
) : PublicApi, AccountApi, DeviceApi {

  private val api: HttpUrl = (baseUrl.trimEnd('/') + "/api/v1/").toHttpUrl()
  private val cookies = MemoryCookieJar()
  private val http = client.newBuilder().cookieJar(cookies).build()
  @Volatile private var csrfToken: String? = null

  val hasAccountSession: Boolean get() = csrfToken != null

  // ---- public ----
  override suspend fun publicConfig(): PublicConfig = call(get("public-config"))
  override suspend fun previewInvite(token: String): InvitePreview =
    call(post("invites/preview", obj { put("token", token) }))
  override suspend fun pair(code: String): PairResponse = call(post("pair", obj { put("code", code) }))

  // ---- account ----
  override suspend fun login(username: String, password: String): AccountSessionResponse {
    val r: AccountSessionResponse = call(post("auth/login", obj { put("username", username); put("password", password) }))
    csrfToken = r.csrfToken
    return r
  }

  override suspend fun signup(inviteToken: String, username: String, password: String): AccountSessionResponse {
    val r: AccountSessionResponse = call(
      post("auth/signup", obj { put("invite", inviteToken); put("username", username); put("password", password) }),
    )
    csrfToken = r.csrfToken
    return r
  }

  override suspend fun logout() {
    runCatching { callUnit(post("auth/logout", null).csrf()) }
    csrfToken = null
    cookies.clear()
  }

  override suspend fun createDevice(name: String): DeviceDto = call(post("devices", obj { put("name", name) }).csrf())

  override suspend fun issueDeviceToken(deviceId: String, ttlDays: Int, label: String): String {
    val body = buildJsonObject {
      put("deviceId", deviceId)
      put("scopes", HubJson.parseToJsonElement("""["device:read","device:write","channel:read","channel:publish"]"""))
      put("ttlDays", ttlDays)
      put("label", label)
    }
    return call<IssueCredentialResponse>(post("credentials", body).csrf()).token
  }

  override suspend fun channels(): List<ChannelDto> = call<ChannelListResponse>(get("channels?limit=100")).channels

  override suspend fun createChannel(type: String, name: String, retentionCount: Int, maxPayloadBytes: Int): ChannelDto =
    call(
      post("channels", obj {
        put("type", type); put("name", name); put("retentionCount", retentionCount); put("maxPayloadBytes", maxPayloadBytes)
      }).csrf(),
    )

  override suspend fun setChannelEncrypted(channelId: String, encrypted: Boolean): ChannelDto =
    call(request("channels/$channelId", "PATCH", obj { put("encrypted", encrypted) }).csrf())

  // The hub rejects an empty JSON body here, so send no body and no content type.
  override suspend fun assignDevice(deviceId: String, channelId: String) =
    callUnit(request("devices/$deviceId/channels/$channelId", "PUT", null).csrf())

  override suspend fun createInvite(channelId: String, maxUses: Int?, ttlDays: Int, history: String): String {
    val body = buildJsonObject {
      put("audience", "account"); put("role", "member"); put("ttlDays", ttlDays); put("history", history)
      put("maxUses", maxUses?.let(::JsonPrimitive) ?: kotlinx.serialization.json.JsonNull)
    }
    return call<CreateInviteResponse>(post("channels/$channelId/invites", body).csrf()).token
  }

  override suspend fun acceptInvite(token: String): AcceptInviteResponse =
    call(post("invites/accept", obj { put("token", token) }).csrf())

  override suspend fun leaveChannel(channelId: String) = callUnit(post("channels/$channelId/leave", null).csrf())

  override suspend fun pairingCode(deviceId: String): PairingCodeResponse =
    call(post("devices/$deviceId/pairing-code", JsonObject(emptyMap())).csrf())

  // ---- device ----
  override suspend fun session(): DeviceSessionResponse = call(get("devices/me/channels").bearer())

  override suspend fun messages(channelId: String, limit: Int, before: String?, after: String?, peek: Boolean): MessageListResponse {
    val url = api.resolve("channels/$channelId/messages")!!.newBuilder()
      .addQueryParameter("limit", limit.toString())
      .apply {
        before?.let { addQueryParameter("before", it) }
        after?.let { addQueryParameter("after", it) }
        if (peek) addQueryParameter("peek", "true")
      }.build()
    return call(Request.Builder().url(url).get().bearer())
  }

  override suspend fun publish(channelId: String, payload: JsonElement, replyTo: String?): MessageDto =
    call(post("channels/$channelId/messages", buildJsonObject { put("payload", payload); replyTo?.let { put("replyTo", it) } }).bearer())

  override suspend fun members(channelId: String): List<MemberDto> =
    call<MemberListResponse>(get("channels/$channelId/members").bearer()).members

  // ---- plumbing ----
  private fun obj(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject(block)
  private fun get(path: String) = Request.Builder().url(api.resolve(path)!!).get()
  private fun post(path: String, body: JsonElement?) = request(path, "POST", body)
  private fun request(path: String, method: String, body: JsonElement?): Request.Builder =
    Request.Builder().url(api.resolve(path)!!).method(method, body?.toString()?.toRequestBody(JSON) ?: EMPTY)

  private fun Request.Builder.csrf() = apply {
    header("X-CSRF-Token", csrfToken ?: throw HubException.Unauthorized("No account session"))
  }

  private fun Request.Builder.bearer() = apply {
    header("Authorization", "Bearer " + (deviceToken() ?: throw HubException.Unauthorized("No device token")))
  }

  private suspend inline fun <reified T> call(builder: Request.Builder): T =
    HubJson.decodeFromString(execute(builder))

  private suspend fun callUnit(builder: Request.Builder) { execute(builder) }

  private suspend fun execute(builder: Request.Builder): String = withContext(Dispatchers.IO) {
    val response = try {
      http.newCall(builder.build()).execute()
    } catch (e: IOException) {
      throw HubException.Network(e)
    }
    response.use { r ->
      val text = r.body.string()
      if (r.isSuccessful) return@use text
      val message = runCatching { HubJson.decodeFromString<ErrorBody>(text).error.message }.getOrNull() ?: "HTTP ${r.code}"
      throw when (r.code) {
        400 -> HubException.BadRequest(message)
        401 -> HubException.Unauthorized(message).also { if (r.request.header("X-CSRF-Token") != null) csrfToken = null }
        403 -> HubException.Forbidden(message)
        404 -> HubException.NotFound(message)
        429 -> HubException.RateLimited(r.header("Retry-After")?.toLongOrNull() ?: 5)
        else -> HubException.Server(r.code, message)
      }
    }
  }

  private class MemoryCookieJar : CookieJar {
    private val store = mutableMapOf<String, Cookie>()
    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
      cookies.forEach { store[it.name] = it }
    }
    @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> =
      store.values.filter { it.matches(url) && it.expiresAt > System.currentTimeMillis() }
    @Synchronized fun clear() = store.clear()
  }

  companion object {
    private val JSON = "application/json".toMediaType()
    private val EMPTY: RequestBody = ByteArray(0).toRequestBody(null)

    /** Long read timeout: the hosted hub may take up to a minute to wake from sleep. */
    fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
      .connectTimeout(30, TimeUnit.SECONDS)
      .readTimeout(70, TimeUnit.SECONDS)
      .callTimeout(90, TimeUnit.SECONDS)
      .build()
  }
}
