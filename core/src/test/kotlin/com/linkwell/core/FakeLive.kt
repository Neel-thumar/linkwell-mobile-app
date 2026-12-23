package com.linkwell.core

import com.linkwell.core.hub.HubJson
import com.linkwell.core.hub.MessageDto
import com.linkwell.core.live.LiveConnector
import com.linkwell.core.live.LiveEnd
import com.linkwell.core.live.LiveEnded
import com.linkwell.core.live.LiveSocket
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The hub's live endpoint for one phone, as strict as the real one (packages/transport-websocket): fields, frame rate, 50 subscriptions. */
class FakeLive(private val hub: FakeHub, private val now: () -> Long) : LiveConnector {
  /** What the phone did, in order: frame types with their chat. */
  val log = mutableListOf<String>()
  /** Frames the real hub would have refused as wrong or too fast. */
  val violations = mutableListOf<String>()
  var opened = 0
  var goodbyes = 0
  /** Answers no `hello` / no request. */
  var silent = false
  var deaf = false
  /** Does not confirm `read`. */
  var losesReads = false
  /** Chats the hub refuses to subscribe. */
  val refused = mutableSetOf<String>()
  var current: Socket? = null

  init { hub.onStored = { m -> current?.takeIf { m.channelId in it.subscribed }?.deliver(m) } }

  override suspend fun open(): LiveSocket = Socket().also { current = it; opened++; if (!silent) it.say("""{"version":1,"type":"hello","deviceId":"dB","credentialId":"x","heartbeatSeconds":30,"maxFrameBytes":80000}""") }

  /** Something the hub says by itself. */
  fun say(text: String) = current!!.say(text)
  fun end(why: LiveEnd) { current!!.incoming.close(LiveEnded(why)); current = null }

  inner class Socket : LiveSocket {
    override val incoming = Channel<String>(Channel.UNLIMITED)
    val subscribed = linkedSetOf<String>()
    private var room = 30.0
    private var at = now()
    fun say(text: String) { incoming.trySend(text) }
    fun deliver(m: MessageDto) = say("""{"version":1,"type":"message","channelId":"${m.channelId}","message":${HubJson.encodeToString(MessageDto.serializer(), m)},"new":{"a":1}}""")

    override fun close() { goodbyes++; if (current === this) current = null }

    override fun send(text: String): Boolean {
      val t = now(); room = minOf(30.0, room + (t - at) / 100.0); at = t
      if (room < 1) { violations += "too fast"; return true }
      room -= 1
      val f = HubJson.parseToJsonElement(text).jsonObject
      val type = f["type"]!!.jsonPrimitive.content
      val id = f["requestId"]!!.jsonPrimitive.content
      val allowed = setOf("version", "type", "requestId") + when (type) {
        "watch" -> setOf("events"); "subscribe", "unsubscribe" -> setOf("channelId"); "read" -> setOf("channelId", "cursor"); "typing" -> setOf("channelId", "active"); else -> emptySet()
      }
      if (f.keys != allowed || f.values.any { it is JsonNull }) violations += text
      val chat = f["channelId"]?.jsonPrimitive?.content
      log += listOfNotNull(type, chat, (f as JsonObject)["cursor"]?.jsonPrimitive?.content, f["active"]?.jsonPrimitive?.content).joinToString(" ")
      if (deaf) return true
      when (type) {
        "watch" -> say("""{"version":1,"type":"watching","requestId":"$id","events":${f["events"]}}""")
        "subscribe" -> when {
          chat in refused -> error(id, "not_found")
          subscribed.size >= 50 -> error(id, "too_many_subscriptions")
          else -> { subscribed += chat!!; say("""{"version":1,"type":"subscribed","requestId":"$id","channelId":"$chat","replayed":0,"truncated":false}""") }
        }
        "unsubscribe" -> { subscribed -= chat!!; say("""{"version":1,"type":"unsubscribed","requestId":"$id","channelId":"$chat"}""") }
        "read" -> if (!losesReads) say("""{"version":1,"type":"read.saved","requestId":"$id","channelId":"$chat","cursor":"${f["cursor"]!!.jsonPrimitive.content}"}""")
      }
      return true
    }

    private fun error(id: String, code: String) = say("""{"version":1,"type":"error","requestId":"$id","code":"$code","message":"no"}""")
  }
}
