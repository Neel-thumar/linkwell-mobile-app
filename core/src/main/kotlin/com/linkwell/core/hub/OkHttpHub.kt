package com.linkwell.core.hub

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

/** Lenient on input (unknown fields), exact on output. */
val HubJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

/**
 * OkHttp implementation of all hub APIs for one server.
 * Account calls carry the app token (`hubs_`, from [appToken] or the last [appLogin])
 * as bearer when there is one; otherwise the cookie session + CSRF from [login]
 * (older hubs; kept in memory only, re-opened by AccountFlows).
 * Calls are cancellable: cancelling the coroutine aborts the HTTP call, which
 * matters for the 25 s changes long-poll.
 */
class OkHttpHub(
  baseUrl: String,
  private val deviceToken: () -> String?,
  private val appToken: () -> String? = { null },
  client: OkHttpClient = defaultClient(),
) : PublicApi, AccountApi, DeviceApi, CallApi, PushApi, FileTransfer {

  private val api: HttpUrl = (baseUrl.trimEnd('/') + "/api/v1/").toHttpUrl()
  private val cookies = MemoryCookieJar()
  private val http = client.newBuilder().cookieJar(cookies).eventListener(SentListener).build()
  /** For file bytes: no cookies, and room for 25 MiB on a slow phone connection (the API client gives up after 90 s). */
  private val transferHttp = client.newBuilder().callTimeout(10, TimeUnit.MINUTES).readTimeout(2, TimeUnit.MINUTES).writeTimeout(2, TimeUnit.MINUTES).build()
  @Volatile private var csrfToken: String? = null
  /** Token from [appLogin] during sign-in, before an Identity holds it. */
  @Volatile private var loginAppToken: String? = null

  // The identity's token first: after signing in again the one remembered from an earlier login is dead.
  private fun currentAppToken(): String? = appToken() ?: loginAppToken

  val hasAccountSession: Boolean get() = currentAppToken() != null || csrfToken != null

  // ---- public ----
  override suspend fun publicConfig(): PublicConfig = call(get("public-config"))
  override suspend fun capabilities(): CapabilitiesResponse = call(get("capabilities"))
  override suspend fun previewInvite(token: String): InvitePreview =
    call(post("invites/preview", obj { put("token", token) }))
  override suspend fun pair(code: String): PairResponse = call(post("pair", obj { put("code", code) }))

  // ---- account ----
  override suspend fun appLogin(username: String, password: String, label: String?): AppLoginResponse {
    val r: AppLoginResponse = call(
      post("auth/app-login", obj { put("username", username); put("password", password); label?.let { put("label", it) } }),
    )
    useAppToken(r.token)
    return r
  }

  override suspend fun googleLogin(idToken: String, label: String?): GoogleLoginResponse {
    val r: GoogleLoginResponse = call(post("auth/google/app-login", obj { put("idToken", idToken); label?.let { put("label", it) } }))
    r.token?.let(::useAppToken)
    return r
  }

  override suspend fun googleSignup(ticket: String, username: String, label: String?): AppLoginResponse {
    val r: AppLoginResponse = call(
      post("auth/google/app-signup", obj { put("ticket", ticket); put("username", username); label?.let { put("label", it) } }),
    )
    useAppToken(r.token)
    return r
  }

  /** Bearer only from now on: drops any cookie session so the hub never sees two identities. */
  private fun useAppToken(token: String) {
    loginAppToken = token
    csrfToken = null
    cookies.clear()
  }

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
    try {
      if (hasAccountSession) callUnit(post("auth/logout", null).account())
    } finally {
      loginAppToken = null
      csrfToken = null
      cookies.clear()
    }
  }

  override suspend fun appSessions(): List<AppSessionDto> =
    call<AppSessionListResponse>(get("auth/app-sessions").account()).sessions

  override suspend fun revokeAppSession(sessionId: String) =
    callUnit(request("auth/app-sessions/$sessionId", "DELETE", null).account())

  override suspend fun linkSessionDevice(deviceId: String) =
    callUnit(request("auth/app-sessions/current/device", "PUT", obj { put("deviceId", deviceId) }).account())

  override suspend fun signUpInvites(): SignUpInviteListResponse = call(get("auth/invites").account())

  override suspend fun createSignUpInvite(): CreateSignUpInviteResponse = call(postOnce("auth/invites", JsonObject(emptyMap())).account())

  override suspend fun revokeSignUpInvite(inviteId: String) = callUnit(request("auth/invites/$inviteId", "DELETE", null).account())

  override suspend fun createDevice(name: String): DeviceDto = call(postOnce("devices", obj { put("name", name) }).account())

  override suspend fun devices(): List<DeviceDto> = call<DeviceListResponse>(get("devices?limit=100").account()).devices

  override suspend fun enableDevice(deviceId: String): DeviceDto =
    call(request("devices/$deviceId", "PATCH", obj { put("status", "active") }).account())

  override suspend fun disableDevice(deviceId: String) = callUnit(post("devices/$deviceId/disable", null).account())

  override suspend fun credentials(deviceId: String): List<CredentialDto> = call<CredentialListResponse>(get("credentials?deviceId=$deviceId").account()).credentials

  override suspend fun assignments(channelId: String): List<AssignmentDto> = call<AssignmentListResponse>(get("assignments?channelId=$channelId").account()).assignments

  override suspend fun issueDeviceToken(deviceId: String, ttlDays: Int, label: String): String {
    val body = buildJsonObject {
      put("deviceId", deviceId)
      put("scopes", HubJson.parseToJsonElement("""["device:read","device:write","channel:read","channel:publish"]"""))
      put("ttlDays", ttlDays)
      put("label", label)
    }
    return call<IssueCredentialResponse>(postOnce("credentials", body).account()).token
  }

  override suspend fun channels(): List<ChannelDto> = call<ChannelListResponse>(get("channels?limit=100").account()).channels

  override suspend fun createChannel(type: String, name: String, retentionCount: Int, maxPayloadBytes: Int): ChannelDto =
    call(
      postOnce("channels", obj {
        put("type", type); put("name", name); put("retentionCount", retentionCount); put("maxPayloadBytes", maxPayloadBytes)
      }).account(),
    )

  override suspend fun setChannelEncrypted(channelId: String, encrypted: Boolean): ChannelDto =
    call(request("channels/$channelId", "PATCH", obj { put("encrypted", encrypted) }).account())

  // The hub rejects an empty JSON body here, so send no body and no content type.
  override suspend fun assignDevice(deviceId: String, channelId: String) =
    callUnit(request("devices/$deviceId/channels/$channelId", "PUT", null).account())

  override suspend fun createInvite(channelId: String, maxUses: Int?, ttlDays: Int, history: String): String {
    val body = buildJsonObject {
      put("audience", "account"); put("role", "member"); put("ttlDays", ttlDays); put("history", history)
      put("maxUses", maxUses?.let(::JsonPrimitive) ?: kotlinx.serialization.json.JsonNull)
    }
    return call<CreateInviteResponse>(postOnce("channels/$channelId/invites", body).account()).token
  }

  override suspend fun acceptInvite(token: String): AcceptInviteResponse =
    call(post("invites/accept", obj { put("token", token) }).account())

  override suspend fun leaveChannel(channelId: String) = callUnit(post("channels/$channelId/leave", null).account())

  override suspend fun removeMember(channelId: String, accountId: String) =
    callUnit(request("channels/$channelId/members/$accountId", "DELETE", null).account())

  override suspend fun setMemberRole(channelId: String, accountId: String, role: String) =
    callUnit(request("channels/$channelId/members/$accountId", "PATCH", obj { put("role", role) }).account())

  override suspend fun disableChannel(channelId: String) = callUnit(post("channels/$channelId/disable", null).account())

  override suspend fun setChannelKeyId(channelId: String, keyId: String?) =
    callUnit(request("channels/$channelId/key-id", "PUT", obj { put("keyId", keyId) }).account())
  suspend fun deviceSetKeyId(channelId: String, keyId: String?) =
    callUnit(request("channels/$channelId/key-id", "PUT", obj { put("keyId", keyId) }).bearer())

  override suspend fun pairingCode(deviceId: String, scopes: List<String>?): PairingCodeResponse =
    call(post("devices/$deviceId/pairing-code", if (scopes == null) JsonObject(emptyMap()) else obj { put("scopes", kotlinx.serialization.json.JsonArray(scopes.map(::JsonPrimitive))) }).account())

  // ---- chat management with the DEVICE token (scope `channel:manage`, feature `channel-manage`; no account session) ----
  suspend fun deviceLeave(channelId: String) = callUnit(post("channels/$channelId/leave", null).bearer())
  suspend fun deviceRemoveMember(channelId: String, accountId: String) = callUnit(request("channels/$channelId/members/$accountId", "DELETE", null).bearer())
  suspend fun deviceSetRole(channelId: String, accountId: String, role: String) =
    callUnit(request("channels/$channelId/members/$accountId", "PATCH", obj { put("role", role) }).bearer())
  suspend fun deviceDisable(channelId: String) = callUnit(post("channels/$channelId/disable", null).bearer())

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

  override suspend fun publish(channelId: String, payload: JsonElement, replyTo: String?, notify: Boolean?): MessageDto =
    call(postOnce("channels/$channelId/messages", buildJsonObject { put("payload", payload); replyTo?.let { put("replyTo", it) }; notify?.let { put("notify", it) } }).bearer())

  override suspend fun members(channelId: String): List<MemberDto> =
    call<MemberListResponse>(get("channels/$channelId/members").bearer()).members

  override suspend fun changes(after: String?, waitSeconds: Int, readsAfter: String?, peersVersion: String?, calls: Boolean): ChangesResponse {
    val url = api.resolve("devices/me/changes")!!.newBuilder()
      .apply {
        after?.let { addQueryParameter("after", it) }
        if (waitSeconds > 0) addQueryParameter("wait", waitSeconds.toString())
        // An EMPTY readsAfter asks for the current reads cursor (first call).
        readsAfter?.let { addQueryParameter("readsAfter", it) }
        peersVersion?.let { addQueryParameter("peersVersion", it) }
        // Marks this phone as able to take calls for a minute, and reports a ringing call.
        if (calls) addQueryParameter("calls", "1")
      }.build()
    return call(Request.Builder().url(url).get().bearer())
  }

  override suspend fun peers(): PeersResponse = call(get("devices/me/peers").bearer())

  override suspend fun setAvatar(bytes: ByteArray, type: String): AvatarResponse =
    call(Request.Builder().url(api.resolve("devices/me/avatar")!!).put(bytes.toRequestBody(type.toMediaType())).bearer())

  override suspend fun removeAvatar() = callUnit(request("devices/me/avatar", "DELETE", null).bearer())

  override suspend fun avatar(deviceId: String, version: String?): ByteArray? = try {
    val url = api.resolve("devices/$deviceId/avatar")!!.newBuilder().apply { version?.let { addQueryParameter("v", it) } }.build()
    executeBytes(Request.Builder().url(url).get().bearer())
  } catch (e: HubException.NotFound) {
    null
  }

  override suspend fun createBlob(channelId: String, size: Long): BlobCreateResponse =
    call(post("channels/$channelId/blobs", obj { put("size", size) }).bearer())

  override suspend fun completeBlob(blobId: String): BlobStatusResponse = call(post("blobs/$blobId/complete", null).bearer())

  override suspend fun blobDownload(blobId: String): BlobDownloadResponse = call(get("blobs/$blobId").bearer())

  override suspend fun ackBlob(blobId: String): Boolean = call<BlobAckResponse>(post("blobs/$blobId/ack", null).bearer()).deleted

  // The signed links point at the object store, not the hub: no cookies, no bearer, and the headers
  // must be exactly the ones the hub signed (Content-Length is part of the signature).
  override suspend fun upload(url: String, headers: Map<String, String>, bytes: ByteArray) = upload(url, headers, bytes) {}

  override suspend fun upload(url: String, headers: Map<String, String>, bytes: ByteArray, onProgress: (Long) -> Unit) {
    val b = Request.Builder().url(url).put(Counted(bytes, onProgress))
    headers.forEach { (k, v) -> if (!k.equals("content-length", ignoreCase = true) && !k.equals("host", ignoreCase = true)) b.header(k, v) }
    executeBytes(b, plain = transferHttp)
  }

  override suspend fun download(url: String): ByteArray = executeBytes(Request.Builder().url(url).get(), plain = transferHttp)

  override suspend fun signOutDevice() = callUnit(post("devices/me/sign-out", null).bearer())

  // ---- calls ----
  // Audio keeps the body-less POST (works on every hub); video sends JSON (never an empty JSON body).
  override suspend fun startCall(channelId: String, video: Boolean): CallDto =
    call(postOnce("channels/$channelId/calls", if (video) obj { put("media", "video") } else null).bearer())
  override suspend fun call(callId: String): CallDto = call(get("calls/$callId").bearer())
  override suspend fun acceptCall(callId: String): CallDto = call(post("calls/$callId/accept", null).bearer())
  override suspend fun endCall(callId: String): CallDto = call(post("calls/$callId/end", null).bearer())
  override suspend fun callConnected(callId: String): CallDto = call(post("calls/$callId/connected", null).bearer())
  override suspend fun sendCallSignal(callId: String, type: String, data: String) =
    callUnit(postOnce("calls/$callId/signals", obj { put("type", type); put("data", data) }).bearer())
  override suspend fun callSignals(callId: String, after: Int, waitSeconds: Int): CallSignalsResponse {
    val url = api.resolve("calls/$callId/signals")!!.newBuilder()
      .addQueryParameter("after", after.toString()).addQueryParameter("wait", waitSeconds.toString()).build()
    return call(Request.Builder().url(url).get().bearer())
  }

  // ---- push ----
  override suspend fun pushStatus(): PushStatusDto = call(get("devices/me/push").bearer())
  override suspend fun registerPush(token: String) = callUnit(request("devices/me/push", "PUT", obj { put("token", token) }).bearer())
  override suspend fun removePush() = callUnit(request("devices/me/push", "DELETE", null).bearer())
  override suspend fun testPush(): PushTestResponse = call(post("devices/me/push/test", null).bearer())
  // Without an end the PUT has no body at all, as in assignDevice.
  override suspend fun mute(channelId: String, until: String?) =
    callUnit(request("devices/me/channels/$channelId/mute", "PUT", until?.let { obj { put("until", it) } }).bearer())
  override suspend fun unmute(channelId: String) = callUnit(request("devices/me/channels/$channelId/mute", "DELETE", null).bearer())

  // ---- terminal ----
  /** Leaves [payload] (sealed, the hub cannot read it) for the computer that waits at [linkId]. Once only; 404 = the code ran out. */
  suspend fun answerTerminalLink(linkId: String, payload: String) = callUnit(request("terminal/links/$linkId", "PUT", obj { put("payload", payload) }).bearer())

  /** The live connection (hub `liveWebSocket`), with the same token and connection set-up. */
  fun live(): com.linkwell.core.live.LiveConnector = com.linkwell.core.live.OkHttpLive(http, api.resolve("live")!!, deviceToken)

  // ---- plumbing ----
  private fun obj(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject(block)
  private fun get(path: String) = Request.Builder().url(api.resolve(path)!!).get()
  private fun post(path: String, body: JsonElement?) = request(path, "POST", body)
  private fun request(path: String, method: String, body: JsonElement?): Request.Builder =
    Request.Builder().url(api.resolve(path)!!).method(method, body?.toString()?.toRequestBody(JSON) ?: EMPTY)

  /**
   * For requests that must not happen twice: OkHttp otherwise repeats a request by itself when a kept
   * connection turns out to be dead, although the hub may have received it.
   */
  private fun postOnce(path: String, body: JsonElement?) =
    Request.Builder().url(api.resolve(path)!!).post(OneShot(body?.toString()?.toRequestBody(JSON) ?: EMPTY))

  /** Written in small pieces, so that somebody can watch. */
  private class Counted(private val bytes: ByteArray, private val onProgress: (Long) -> Unit) : RequestBody() {
    override fun contentType() = null
    override fun contentLength() = bytes.size.toLong()
    override fun writeTo(sink: BufferedSink) {
      var done = 0
      while (done < bytes.size) {
        val n = minOf(PIECE, bytes.size - done)
        sink.write(bytes, done, n)
        sink.flush() // out of the buffer: otherwise the count would run ahead of the network
        done += n
        onProgress(done.toLong())
      }
    }
    private companion object { const val PIECE = 32 * 1024 }
  }

  private class OneShot(private val body: RequestBody) : RequestBody() {
    override fun contentType() = body.contentType()
    override fun contentLength() = body.contentLength()
    override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
    override fun isOneShot() = true
  }

  /** App token as bearer if we have one, else the cookie session's CSRF header. */
  private fun Request.Builder.account() = apply {
    val token = currentAppToken()
    val csrf = csrfToken
    when {
      token != null -> header("Authorization", "Bearer $token")
      csrf != null -> header("X-CSRF-Token", csrf)
      else -> throw HubException.Unauthorized("No account session")
    }
  }

  private fun Request.Builder.bearer() = apply {
    header("Authorization", "Bearer " + (deviceToken() ?: throw HubException.Unauthorized("No device token")))
  }

  // Parsing a page of 100 messages takes milliseconds: never on the caller's (maybe the main) thread.
  private suspend inline fun <reified T> call(builder: Request.Builder): T {
    val bytes = executeBytes(builder)
    return withContext(Dispatchers.Default) {
      try {
        HubJson.decodeFromString(bytes.decodeToString())
      } catch (e: SerializationException) {
        throw HubException.Server(200, "Unexpected answer", fromHub = false) // a login page of a Wi-Fi network, for example
      }
    }
  }

  private suspend fun callUnit(builder: Request.Builder) { executeBytes(builder) }

  /** Drops idle connections. Call when the phone changes networks: they are dead, and a request sent into one would look half-sent. */
  fun networkChanged() = http.connectionPool.evictAll()

  // enqueue + cancel instead of a blocking execute(), so a cancelled coroutine
  // (app left the screen) also ends a waiting changes request on the hub.
  private suspend fun executeBytes(builder: Request.Builder, plain: OkHttpClient = http): ByteArray = suspendCancellableCoroutine { cont ->
    val sent = SentFlag()
    val call = plain.newCall(builder.tag(SentFlag::class.java, sent).build())
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
      override fun onFailure(call: Call, e: IOException) {
        if (cont.isActive) cont.resumeWithException(HubException.Network(e, requestSent = plain !== http || sent.started))
      }

      override fun onResponse(call: Call, response: Response) {
        val result = runCatching { read(response, hub = plain === http) }
        if (cont.isActive) result.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
      }
    })
  }

  private fun read(response: Response, hub: Boolean): ByteArray = response.use { r ->
    val bytes = try { r.body.bytes() } catch (e: IOException) { throw HubException.Network(e) }
    if (r.isSuccessful) return@use bytes
    val text = bytes.decodeToString()
    if (r.code == 401 && r.request.header("X-CSRF-Token") != null) csrfToken = null
    // The object store speaks no hub JSON; there the status itself counts (404 = the file is gone).
    throw if (!hub && r.code == 404) HubException.NotFound("HTTP 404") else hubError(r.code, text, r.header("Retry-After"))
  }

  /** Set as soon as OkHttp starts writing the request (on any attempt): from then on the hub may have it. */
  private class SentFlag { @Volatile var started = false }

  private object SentListener : EventListener() {
    override fun requestHeadersStart(call: Call) { call.request().tag(SentFlag::class.java)?.started = true }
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
    private val base: OkHttpClient by lazy {
      OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(70, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()
    }

    /** Shares one connection pool and TLS set-up; each caller gets its own dispatcher, so waiting long-polls never queue others. */
    fun defaultClient(): OkHttpClient = base.newBuilder().dispatcher(Dispatcher()).build()
  }
}
