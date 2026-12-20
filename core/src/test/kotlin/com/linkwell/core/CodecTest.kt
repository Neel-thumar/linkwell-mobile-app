package com.linkwell.core

import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.crypto.KeyRing
import com.linkwell.core.hub.HubJson
import com.linkwell.core.links.QrLink
import com.linkwell.core.protocol.ChannelFormat
import com.linkwell.core.protocol.Decoded
import com.linkwell.core.protocol.Envelope
import com.linkwell.core.protocol.PayloadCodec
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodecTest {
  private val msg = Envelope(kind = Envelope.Kind.MESSAGE, body = "héllo 👋", from = "alice")

  @Test fun `enc1 key id matches the hub test vector`() {
    val key = Enc1Key.parse("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8")!!
    assertEquals("630dcd29", key.keyId)
  }

  @Test fun `enc1 round trip and wrong key`() {
    val key = Enc1Key.generate()
    assertEquals("secret", key.decrypt(key.encrypt("secret")))
    assertNull(Enc1Key.generate().decrypt(key.encrypt("secret")))
    assertEquals(key.keyId, Enc1Key.parse(key.encoded)!!.keyId)
  }

  @Test fun `json channel without encryption carries a web fallback`() {
    val payload = PayloadCodec.encode(msg, ChannelFormat("json", false), null)
    assertEquals("héllo 👋", payload.jsonObject["text"]!!.jsonPrimitive.content)
    assertEquals(Decoded.Lw(msg.copy(fallbackText = "héllo 👋")), PayloadCodec.decode(payload, null))
  }

  @Test fun `encrypted json channel hides everything`() {
    val key = Enc1Key.generate()
    val payload = PayloadCodec.encode(msg, ChannelFormat("json", true), key)
    assertEquals(setOf("enc", "kid", "ct"), payload.jsonObject.keys)
    assertEquals(Decoded.Lw(msg), PayloadCodec.decode(payload, key))
    assertEquals(Decoded.Locked(key.keyId), PayloadCodec.decode(payload, null))
    assertTrue(PayloadCodec.decode(payload, Enc1Key.generate()) is Decoded.Locked)
  }

  @Test fun `chat channels use plain and enc1 text`() {
    val key = Enc1Key.generate()
    val plain = PayloadCodec.encode(msg, ChannelFormat("chat", false), null)
    assertEquals("""{"text":"héllo 👋"}""", plain.toString())
    val enc = PayloadCodec.encode(msg, ChannelFormat("chat", true), key)
    assertTrue(enc.jsonObject["text"]!!.jsonPrimitive.content.startsWith("enc1.${key.keyId}."))
    assertEquals(Decoded.Plain("héllo 👋"), PayloadCodec.decode(enc, key))
  }

  @Test fun `newer protocol and foreign json are recognised`() {
    assertEquals(Decoded.TooNew(2), PayloadCodec.decode(HubJson.parseToJsonElement("""{"lw":2,"k":"msg"}"""), null))
    assertTrue(PayloadCodec.decode(HubJson.parseToJsonElement("""{"temp":21.5}"""), null) is Decoded.Other)
    // Unknown fields from a newer v1 app are ignored.
    val d = PayloadCodec.decode(HubJson.parseToJsonElement("""{"lw":1,"k":"msg","b":"hi","future":true}"""), null)
    assertEquals("hi", (d as Decoded.Lw).envelope.body)
  }

  @Test fun `qr links round trip and accept hub web links`() {
    val join = QrLink.join("https://hub.example", "tok_A/b+c", "KEY", direct = true)
    assertEquals(QrLink.Join("https://hub.example", "tok_A/b+c", "KEY", true), QrLink.parse(join))
    val pair = QrLink.pair("http://10.0.2.2:3000", "ABCD-EFGH", mapOf("c1" to "k1", "c2" to "k2"), "neel")
    assertEquals(QrLink.Pair("http://10.0.2.2:3000", "ABCD-EFGH", mapOf("c1" to "k1", "c2" to "k2"), "neel"), QrLink.parse(pair))
    assertEquals(QrLink.Join("https://hub.example", "T0K", null, false), QrLink.parse("https://hub.example/join#T0K"))
    assertEquals("WXYZ-1234", (QrLink.parse("https://hub.example/linkwell-chat#pair=WXYZ-1234") as QrLink.Pair).code)
    assertNull(QrLink.parse("https://example.com/whatever"))
    assertNull(QrLink.parse("not a link"))
  }

  @Test fun `key ring reads messages from before a key change`() {
    val old = Enc1Key.generate()
    val new = Enc1Key.generate()
    val format = ChannelFormat("json", true)
    val first = PayloadCodec.encode(Envelope(kind = "msg", body = "old"), format, old)
    val second = PayloadCodec.encode(Envelope(kind = "msg", body = "new"), format, new)
    val ring = KeyRing(listOf(new, old)) // newest first
    assertEquals("old", ((PayloadCodec.decode(first, ring)) as Decoded.Lw).envelope.body)
    assertEquals("new", ((PayloadCodec.decode(second, ring)) as Decoded.Lw).envelope.body)
    assertEquals(new, ring.current)
    // A member who only has the old key cannot read the new message, and says which key is missing.
    assertEquals(Decoded.Locked(new.keyId), PayloadCodec.decode(second, KeyRing.of(old)))
    assertTrue(PayloadCodec.decode(first, Enc1Key.generate()) is Decoded.Locked)
  }
}
