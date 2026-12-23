package com.linkwell.core.agent

import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.HubJson
import com.linkwell.core.hub.OkHttpHub
import java.io.IOException
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * The hub's agent-connect calls a phone seat needs. No account: [claim] trades a
 * one-time link for a room token (`lwa_`), which every other call carries as bearer.
 * One instance serves any hub (rooms may live on different hubs).
 */
interface AgentApi {
  /** A person's room with seat "b" = this phone (the app then claims "b"). */
  suspend fun createRoom(hub: String, purpose: String?): CreateAgentRoomResponse
  /** Who and what is behind a link, without using it up. */
  suspend fun preview(link: AgentLink): AgentPreview
  /** Uses the link once. 404 = used, expired or wrong. */
  suspend fun claim(link: AgentLink, name: String?): AgentClaimResponse
  suspend fun messages(hub: String, token: String, after: String?, waitSeconds: Int, limit: Int = 100): AgentMessagesResponse
  /** [idempotencyKey]: a retry with the same key is stored once. */
  suspend fun send(hub: String, token: String, text: String, idempotencyKey: String): AgentSendResponse
  /** New join link for [slot] (the agent's); [replace] also removes the agent that joined. */
  suspend fun invite(hub: String, token: String, slot: String, replace: Boolean): AgentInviteResponse
  suspend fun extend(hub: String, token: String): AgentExtendResponse
  suspend fun close(hub: String, token: String): Boolean
}

class OkHttpAgentApi(client: OkHttpClient? = null) : AgentApi {
  /** Made on first use: most people never open an AI chat. */
  private val http by lazy { client ?: OkHttpHub.defaultClient() }

  override suspend fun createRoom(hub: String, purpose: String?): CreateAgentRoomResponse {
    val body = buildJsonObject {
      purpose?.takeIf { it.isNotBlank() }?.let { put("purpose", it) }
      put("seats", buildJsonObject { put("a", "agent"); put("b", "phone") })
    }
    return call(post(hub, "agent-connect/rooms", body.toString()))
  }

  override suspend fun preview(link: AgentLink): AgentPreview =
    call(Request.Builder().url(link.hub + "/agent-connect/c/" + enc(link.secret)).header("Accept", "application/json").get())

  override suspend fun claim(link: AgentLink, name: String?): AgentClaimResponse {
    val body = buildJsonObject { name?.takeIf { it.isNotBlank() }?.let { put("name", it.take(60)) } }
    return call(post(link.hub, "agent-connect/links/${enc(link.secret)}/claim", body.toString()))
  }

  override suspend fun messages(hub: String, token: String, after: String?, waitSeconds: Int, limit: Int): AgentMessagesResponse {
    val q = buildString {
      append("?limit=").append(limit).append("&wait=").append(waitSeconds.coerceIn(0, 25))
      after?.let { append("&after=").append(enc(it)) }
    }
    return call(Request.Builder().url(api(hub, "agent-connect/messages$q")).get().auth(token))
  }

  override suspend fun send(hub: String, token: String, text: String, idempotencyKey: String): AgentSendResponse =
    call(post(hub, "agent-connect/messages", buildJsonObject { put("text", text) }.toString()).auth(token).header("Idempotency-Key", idempotencyKey))

  override suspend fun invite(hub: String, token: String, slot: String, replace: Boolean): AgentInviteResponse =
    call(post(hub, "agent-connect/watch/invite", buildJsonObject { put("slot", slot); put("replace", replace) }.toString()).auth(token))

  override suspend fun extend(hub: String, token: String): AgentExtendResponse =
    call(post(hub, "agent-connect/watch/extend", null).auth(token))

  override suspend fun close(hub: String, token: String): Boolean =
    call<AgentCloseResponse>(post(hub, "agent-connect/watch/close", null).auth(token)).closed

  // ---- plumbing (same error mapping as OkHttpHub) ----
  private fun api(hub: String, path: String) = hub.trimEnd('/') + "/api/v1/" + path
  private fun post(hub: String, path: String, json: String?) =
    Request.Builder().url(api(hub, path)).post((json ?: "{}").toRequestBody(JSON))
  private fun Request.Builder.auth(token: String) = header("Authorization", "Bearer $token")
  private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

  private suspend inline fun <reified T> call(builder: Request.Builder): T {
    val text = execute(builder)
    return withContext(Dispatchers.Default) { HubJson.decodeFromString(text) }
  }

  private suspend fun execute(builder: Request.Builder): String = suspendCancellableCoroutine { cont ->
    val c = http.newCall(builder.build())
    cont.invokeOnCancellation { c.cancel() }
    c.enqueue(object : Callback {
      override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(HubException.Network(e)) }
      override fun onResponse(call: Call, response: Response) {
        val r = runCatching { read(response) }
        if (cont.isActive) r.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
      }
    })
  }

  private fun read(response: Response): String = response.use { r ->
    val text = try { r.body.string() } catch (e: IOException) { throw HubException.Network(e) }
    if (r.isSuccessful) return@use text
    val message = runCatching { HubJson.decodeFromString<com.linkwell.core.hub.ErrorBody>(text).error.message }.getOrNull()
      ?.takeIf { it.isNotBlank() } ?: "HTTP ${r.code}"
    throw when (r.code) {
      400 -> HubException.BadRequest(message)
      401 -> HubException.Unauthorized(message)
      403 -> HubException.Forbidden(message)
      404 -> HubException.NotFound(message)
      429 -> HubException.RateLimited(r.header("Retry-After")?.toLongOrNull() ?: 5)
      else -> HubException.Server(r.code, message)
    }
  }

  private companion object { val JSON = "application/json".toMediaType() }
}
