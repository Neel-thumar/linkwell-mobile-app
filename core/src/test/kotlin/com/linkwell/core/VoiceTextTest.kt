package com.linkwell.core

import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.Me
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubJson
import com.linkwell.core.voice.Heard
import com.linkwell.core.voice.VoiceText
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTextTest {
  private fun msg(body: String?, raw: String? = null, content: Content = Content.TEXT, mine: Boolean = false) =
    ChatMessage("l", "s", "c", 1, "d", "PC", mine, body, content, createdAt = "2026-12-30T00:00:00Z", raw = raw)
  private fun card(d: String) = msg("x", """{"k":"card","d":$d}""", Content.CONTROL)
  private fun reply(status: String) = msg("x", """{"k":"reply","d":{"re":"1","status":"$status","text":"Disk is fine"}}""", Content.CONTROL)

  @Test fun `the sender's own words win over the message`() {
    assertEquals(VoiceText.Spoken("All done.", true), VoiceText.spoken(msg("long log", VoiceText.meta(null, " All done. "))))
    assertEquals(VoiceText.Spoken("Deploy finished.", true), VoiceText.spoken(card("""{"id":"1","text":"t","say":"Deploy finished."}""")))
    assertEquals(VoiceText.Spoken("Needs you.", false), VoiceText.spoken(card("""{"id":"1","text":"Needs you"}""")))
  }

  @Test fun `nothing is read for my own, running or picture messages`() {
    assertNull(VoiceText.spoken(msg("hi", mine = true))); assertNull(VoiceText.spoken(msg("caption", content = Content.MEDIA)))
    assertNull(VoiceText.spoken(reply("running"))); assertEquals("Disk is fine.", VoiceText.spoken(reply("ok"))!!.text)
    assertNull(VoiceText.spoken(msg("```\nls\n```"))); assertNull(VoiceText.spoken(msg("👍")))
  }

  @Test fun `markdown, code, links and emoji are left out`() {
    assertEquals(
      "Result. Tests pass, see the log. Two files changed: snake_case stays.",
      VoiceText.plain("## Result\n- **Tests** pass, see [the log](https://x.y/z)\n```kotlin\nval a = 1\n```\n| a | b |\n* Two *files* changed: snake_case stays 🎉"),
    )
    assertEquals("Open a link now.", VoiceText.plain("Open https://example.com/a?b=c now"))
  }

  @Test fun `a long message ends early and says so`() {
    val t = VoiceText.spoken(msg((1..40).joinToString(" ") { "Sentence number $it is here." }))!!.text
    assertTrue(t.endsWith(VoiceText.REST)); assertTrue(t.length <= VoiceText.MAX_SPOKEN + VoiceText.REST.length + 2)
    val one = VoiceText.spoken(msg("word ".repeat(300)))!!.text
    assertTrue(one.endsWith(VoiceText.REST)); assertTrue(one.length <= VoiceText.MAX_SPOKEN + VoiceText.REST.length + 2)
  }

  @Test fun `sentences are pieces that sound well alone`() {
    assertEquals(listOf("The deploy is finished.", "Version 1.6.0 is live.", "Do you want more?"), VoiceText.sentences("The deploy is finished. Version 1.6.0 is live. Do you want more?"))
    assertEquals(listOf("Yes. It works now."), VoiceText.sentences("Yes. It works now."))
    assertEquals(listOf("Please ask Dr. Shah about it."), VoiceText.sentences("Please ask Dr. Shah about it."))
    val long = "one two three four, ".repeat(30).trim()
    val parts = VoiceText.sentences(long)
    assertTrue(parts.all { it.length <= 220 }); assertEquals(long, parts.joinToString(" "))
  }

  @Test fun `via and say cross the hub, an edit drops the old say`() = runTest {
    val hub = FakeHub().apply { channels += ChannelDto("c1", "json", "PC", encrypted = true) }
    val key = Enc1Key.generate(); val phoneStore = FakeStore(); val pcStore = FakeStore()
    fun engine(id: String, s: FakeStore) = ChatEngine(hub.device(id), s, FakeKeys().apply { map["c1"] = key }, { Me(id, id) }, HubCapabilities())
    val phone = engine("dP", phoneStore); val pc = engine("dS", pcStore)
    for (e in listOf(phone, pc)) { e.refreshChats(); e.sync("c1") }
    phone.send("c1", "status please", spoken = true); phone.send("c1", "typed"); pc.sync("c1")
    val got = pcStore.messages.values.filter { it.chatId == "c1" }.sortedBy { it.cursor }
    assertEquals(listOf("voice", null), got.map(VoiceText::via))
    assertEquals("status please", got.first().body)
    val said = got.first().copy(raw = VoiceText.meta(null, "old words"))
    pcStore.upsertMessage(said)
    phone.edit(phoneStore.messages.values.first { it.body == "status please" }, "other"); pc.sync("c1")
    assertEquals(VoiceText.Spoken("other.", false), VoiceText.spoken(pcStore.message(said.serverId!!)!!))
  }

  @Test fun `meta is empty for ordinary messages`() {
    assertNull(VoiceText.meta(null, null)); assertNull(VoiceText.meta("fax", "  "))
    assertEquals(setOf("via"), HubJson.parseToJsonElement(VoiceText.meta("voice", null)!!).jsonObject.keys)
  }

  @Test fun `Hindi and Gujarati answers are recognised and cut into sentences`() {
    assertEquals("hi", VoiceText.language("सर्वर चल रहा है। Docker भी ठीक है।")); assertEquals("gu", VoiceText.language("સર્વર ચાલુ છે."))
    assertEquals(null, VoiceText.language("The word नमस्ते means hello.")); assertEquals(null, VoiceText.language("123"))
    assertEquals(listOf("सर्वर अभी चल रहा है।", "सब कुछ बिल्कुल ठीक है।"), VoiceText.sentences("सर्वर अभी चल रहा है। सब कुछ बिल्कुल ठीक है।"))
    assertEquals("सब ठीक है।", VoiceText.plain("**सब ठीक है।**"))
  }

  @Test fun `heard words become text`() {
    assertEquals(Heard.Piece("Hello, world.", 1.2f), Heard.piece("""[{"text":"Hello,","start":0.10,"end":0.5},{"text":"wor","start":0.6,"end":0.9},{"text":"ld.","start":0.9,"end":1.20,"join":true}]"""))
    assertEquals(Heard.Piece("", 0f), Heard.piece("[]")); assertEquals(Heard.Piece("", 0f), Heard.piece("broken"))
  }
}
