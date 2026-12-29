package com.linkwell.core

import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.Me
import com.linkwell.core.control.Block
import com.linkwell.core.control.CardCodec
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubJson
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardsTest {
  private fun json(s: String): JsonObject = HubJson.parseToJsonElement(s).jsonObject
  private fun card(id: String, rev: Int, text: String) = json("""{"v":1,"rev":$rev,"text":"$text","id":"$id","blocks":[]}""")

  @Test fun `known blocks are read, unknown and broken ones show their fallback`() {
    val c = CardCodec.card(json("""{"id":"m1","text":"Needs you","from":{"name":"Manager"},"meta":{"x":1},"blocks":[
      {"type":"status","state":"odd","text":"Waiting"},{"type":"hologram","fallback":"3D"},{"type":"text","fallback":"no text"},
      {"type":"table","columns":["a","b"],"rows":[[1,null],"bad",["x",true]]},{"type":"progress","value":null,"label":"Working"},
      {"type":"actions","items":[{"id":"a1","label":"Stop","style":"danger","data":{"sid":"7"},"confirm":{"title":"Sure?"},"single_use":true,"expires_at":"2030-01-01T00:00:00Z"},{"label":"no id"}]}]}"""))!!
    assertEquals(1, c.rev); assertEquals("Manager", c.from)
    assertEquals(Block.Status("odd", "Waiting"), c.blocks[0])
    assertEquals(Block.Unknown("3D"), c.blocks[1]); assertEquals(Block.Unknown("no text"), c.blocks[2])
    assertEquals(listOf(listOf("1", ""), listOf("x", "true")), (c.blocks[3] as Block.Table).rows)
    assertNull((c.blocks[4] as Block.Progress).value)
    val a = (c.blocks[5] as Block.Actions).items.single()
    assertTrue(a.danger && a.singleUse); assertEquals("Cancel", a.confirm!!.cancel); assertNotNull(a.expiresAt)
    val sent = CardCodec.actionData("x1", c, a, 5)
    assertEquals(json("""{"sid":"7"}"""), sent["data"])
    val act = ControlCodec.parse("act", sent, mine = true) as Control.Act
    assertEquals("m1", act.ref); assertEquals("a1", act.what); assertTrue(act.danger)
  }

  @Test fun `an id is needed`() {
    assertNull(CardCodec.card(json("""{"text":"x"}"""))); assertNull(CardCodec.card(json("""{"id":"${"x".repeat(65)}"}""")))
  }

  @Test fun `form values keep their type`() {
    fun v(type: String, raw: String) = CardCodec.value(Block.Input("i", type, "I", false, null, emptyList()), raw)?.toString()
    assertEquals("3", v("number", "3")); assertNull(v("number", "three")); assertEquals("false", v("toggle", ""))
    assertEquals("\"2026-12-31\"", v("date", "2026-12-31")); assertNull(v("date", "31/12"))
    assertEquals("""["a","b"]""", v("multiselect", CardCodec.joined(listOf("a", "b")))); assertNull(v("multiselect", "")); assertNull(v("text", " "))
  }

  @Test fun `a newer rev replaces the card in place, an older one and a stranger's do not`() = runTest {
    val hub = FakeHub().apply { channels += ChannelDto("c1", "json", "Agents", encrypted = true) }
    val key = Enc1Key.generate(); val store = FakeStore()
    fun engine(id: String, s: FakeStore) = ChatEngine(hub.device(id), s, FakeKeys().apply { map["c1"] = key }, { Me(id, id) }, HubCapabilities())
    val phone = engine("dP", store); val pc = engine("dS", FakeStore()); val other = engine("dX", FakeStore())
    for (e in listOf(phone, pc, other)) { e.refreshChats(); e.sync("c1") }
    fun shown() = store.messages.values.filter { it.chatId == "c1" && !it.hidden }.map { it.body }

    pc.sendControl("c1", "card", card("m1", 1, "one")); phone.sync("c1")
    pc.sendControl("c1", "card", card("m1", 3, "three")); phone.sync("c1")
    pc.sendControl("c1", "card", card("m1", 2, "two")); pc.sendControl("c1", "card", card("m1", 3, "again")); phone.sync("c1")
    assertEquals(listOf("three"), shown())
    pc.sendControl("c1", "card", card("m10", 1, "ten")); other.sendControl("c1", "card", card("m1", 9, "stranger")); phone.sync("c1")
    assertEquals(listOf("three", "ten", "stranger"), shown())
  }
}
