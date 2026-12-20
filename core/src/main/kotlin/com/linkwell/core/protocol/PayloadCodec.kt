package com.linkwell.core.protocol

import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.crypto.KeyRing
import com.linkwell.core.hub.HubJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** What a hub payload turned out to be, after decryption. */
sealed interface Decoded {
  /** A LinkWell protocol message. */
  data class Lw(val envelope: Envelope) : Decoded
  /** Plain {"text"} from the web chat, scripts, or a "chat" channel. */
  data class Plain(val text: String) : Decoded
  /** Encrypted, and we have no key or the wrong one. */
  data class Locked(val keyId: String?) : Decoded
  /** Protocol from a newer app version. */
  data class TooNew(val version: Int) : Decoded
  /** Some other JSON (a device or script in a json channel). [raw] is for display. */
  data class Other(val raw: String) : Decoded
}

/** How to read and write payloads of one channel. */
data class ChannelFormat(val type: String, val encrypted: Boolean) {
  /** "json" channels carry our protocol; "chat" channels only plain text. */
  val supportsProtocol: Boolean get() = type == TYPE_JSON

  companion object {
    const val TYPE_JSON = "json"
    const val TYPE_CHAT = "chat"
  }
}

/**
 * Turns envelopes into hub payloads and back, for both channel types and with
 * or without enc1 encryption. Pure functions: safe to test on the JVM.
 */
object PayloadCodec {

  fun encode(envelope: Envelope, format: ChannelFormat, key: Enc1Key?): JsonElement {
    if (format.encrypted) requireNotNull(key) { "This chat is encrypted and the key is missing" }
    if (!format.supportsProtocol) {
      require(envelope.kind == Envelope.Kind.MESSAGE) { "Plain chats only carry messages" }
      val text = envelope.body.orEmpty()
      return buildJsonObject { put("text", if (format.encrypted) "enc1.${key!!.keyId}.${key.encrypt(text)}" else text) }
    }
    if (format.encrypted) {
      val plain = HubJson.encodeToString(Envelope.serializer(), envelope.copy(fallbackText = null))
      return buildJsonObject { put("enc", "1"); put("kid", key!!.keyId); put("ct", key.encrypt(plain)) }
    }
    val withFallback = envelope.copy(fallbackText = fallbackFor(envelope))
    return HubJson.encodeToJsonElement(Envelope.serializer(), withFallback)
  }

  fun decode(payload: JsonElement, key: Enc1Key?): Decoded = decode(payload, KeyRing.of(key))

  /** Decodes with every key the chat has had; the message's `kid` picks the key. */
  fun decode(payload: JsonElement, ring: KeyRing): Decoded {
    val obj = payload as? JsonObject ?: return Decoded.Other(payload.toString())
    val enc = obj["enc"].str()
    if (enc != null) {
      val kid = obj["kid"].str()
      val ct = obj["ct"].str()
      val key = ring.forId(kid)
      if (enc != "1" || ct == null || key == null) return Decoded.Locked(kid)
      val plain = key.decrypt(ct) ?: return Decoded.Locked(kid)
      return runCatching { decode(HubJson.parseToJsonElement(plain), KeyRing.EMPTY) }.getOrElse { Decoded.Plain(plain) }
    }
    val version = (obj["lw"] as? JsonPrimitive)?.intOrNull
    if (version != null) {
      if (version > Envelope.VERSION) return Decoded.TooNew(version)
      return runCatching { Decoded.Lw(HubJson.decodeFromJsonElement(Envelope.serializer(), obj)) }
        .getOrElse { Decoded.Other(obj.toString()) }
    }
    val text = obj["text"].str() ?: return Decoded.Other(obj.toString())
    if (text.startsWith("enc1.")) {
      val parts = text.split('.', limit = 3)
      val kid = parts.getOrNull(1)
      val key = ring.forId(kid)
      if (parts.size < 3 || key == null) return Decoded.Locked(kid)
      return key.decrypt(parts[2])?.let { Decoded.Plain(it) } ?: Decoded.Locked(kid)
    }
    return Decoded.Plain(text)
  }

  /** What the hub's web chat shows for our messages in unencrypted json channels. */
  private fun fallbackFor(e: Envelope): String? = when (e.kind) {
    Envelope.Kind.MESSAGE -> e.body
    com.linkwell.core.control.ControlKind.CMD -> "▶ " + (e.data?.get("cmd") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
    Envelope.Kind.EDIT -> "(edited) ${e.body.orEmpty()}"
    Envelope.Kind.DELETE -> "(deleted a message)"
    Envelope.Kind.FILE -> null // files need an encrypted chat; there is no readable form
    Envelope.Kind.RENAME -> "(renamed the group to ${e.body.orEmpty()})"
    Envelope.Kind.REACT -> if (e.emoji.isNullOrEmpty()) "(removed a reaction)" else "(reacted ${e.emoji})"
    else -> null
  }

  private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}
