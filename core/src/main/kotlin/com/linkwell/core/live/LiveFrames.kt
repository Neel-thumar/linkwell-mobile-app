package com.linkwell.core.live

import com.linkwell.core.hub.CallDto
import com.linkwell.core.hub.HubJson
import com.linkwell.core.hub.MessageDto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

// Live WebSocket protocol, version 1. Source of truth: /home/neel/commut/packages/contracts/src/index.ts
// ("Live WebSocket protocol") and packages/transport-websocket/src.

/** What the hub says. [parse] reads leniently: unknown types, unknown fields and odd frames never break the connection. */
internal sealed interface LiveFrame {
  data object Hello : LiveFrame

  /** The answer to a request of ours: `watching`, `subscribed`, `unsubscribed`, `read.saved`, or a refusal. */
  sealed interface Answer : LiveFrame { val requestId: String? }
  data class Done(override val requestId: String?) : Answer
  data class ReadSaved(override val requestId: String?, val channelId: String, val cursor: Long) : Answer
  /** Without a [requestId] the hub did not even look at the frame (sent too fast, not readable). */
  data class Refused(override val requestId: String?, val code: String) : Answer

  /** [message] null: something arrived in this chat, but not in a shape we can read; ask over REST. */
  data class Message(val channelId: String, val message: MessageDto?) : LiveFrame
  data class SubscriptionEnded(val channelId: String) : LiveFrame
  data class Read(val channelId: String, val deviceId: String, val cursor: Long) : LiveFrame
  data class Presence(val deviceId: String, val online: Boolean, val at: String?) : LiveFrame
  data class Typing(val channelId: String, val deviceId: String, val active: Boolean) : LiveFrame
  data class Call(val event: String, val call: CallDto) : LiveFrame
  data object ChannelsChanged : LiveFrame
  /** Something newer than this app. */
  data object Unknown : LiveFrame

  companion object {
    fun parse(text: String): LiveFrame {
      val o = runCatching { HubJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return Unknown
      fun s(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
      fun b(key: String) = (o[key] as? JsonPrimitive)?.booleanOrNull
      fun n(key: String) = (o[key] as? JsonPrimitive)?.longOrNull ?: s(key)?.toLongOrNull()
      return when (s("type")) {
        "hello" -> Hello
        "watching", "subscribed", "unsubscribed" -> Done(s("requestId"))
        "read.saved" -> ReadSaved(s("requestId"), s("channelId") ?: return Unknown, n("cursor") ?: return Unknown)
        "error" -> Refused(s("requestId"), s("code").orEmpty())
        "message" -> {
          val m = o["message"]?.let { runCatching { HubJson.decodeFromJsonElement<MessageDto>(it) }.getOrNull() }
          val chat = s("channelId") ?: m?.channelId ?: return Unknown
          Message(chat, m?.takeIf { it.channelId == chat && it.cursor.toLongOrNull() != null })
        }
        "subscription.ended" -> SubscriptionEnded(s("channelId") ?: return Unknown)
        "read" -> Read(s("channelId") ?: return Unknown, s("deviceId") ?: return Unknown, n("latestReadCursor") ?: return Unknown)
        "presence" -> Presence(s("deviceId") ?: return Unknown, b("online") ?: return Unknown, s("at"))
        "typing" -> Typing(s("channelId") ?: return Unknown, s("deviceId") ?: return Unknown, b("active") ?: return Unknown)
        "call" -> {
          val call = o["call"]?.let { runCatching { HubJson.decodeFromJsonElement<CallDto>(it) }.getOrNull() } ?: return Unknown
          Call(s("event") ?: call.status, call)
        }
        "channels.changed" -> ChannelsChanged
        else -> Unknown
      }
    }
  }
}

/** What we say. Written by hand, field by field: the hub refuses unknown fields and nulls. */
internal object LiveRequests {
  val EVENTS = listOf("reads", "presence", "calls", "typing", "channels")

  fun watch(id: String) = frame("watch", id) { put("events", JsonArray(EVENTS.map(::JsonPrimitive))) }
  /** Without `after`: what was missed is fetched over REST, see [LiveSync]. */
  fun subscribe(id: String, chatId: String) = frame("subscribe", id) { put("channelId", chatId) }
  fun unsubscribe(id: String, chatId: String) = frame("unsubscribe", id) { put("channelId", chatId) }
  fun read(id: String, chatId: String, cursor: Long) = frame("read", id) { put("channelId", chatId); put("cursor", cursor.toString()) }
  fun typing(id: String, chatId: String, active: Boolean) = frame("typing", id) { put("channelId", chatId); put("active", active) }

  private fun frame(type: String, id: String, more: JsonObjectBuilder.() -> Unit) =
    buildJsonObject { put("version", 1); put("type", type); put("requestId", id); more() }.toString()
}
