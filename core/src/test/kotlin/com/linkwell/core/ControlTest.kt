package com.linkwell.core

import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.Me
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import com.linkwell.core.control.ControlKind
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubJson
import com.linkwell.core.protocol.Envelope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlTest {
  /** The script's own example messages (copied from `agent room/fixtures/control-v1.jsonl`). */
  private val fixtures = javaClass.getResourceAsStream("/control-v1.jsonl")!!.bufferedReader().readLines()
    .filter { it.isNotBlank() }.map { HubJson.parseToJsonElement(it).jsonObject }

  @Test fun `every known script message in the fixtures parses`() {
    var seen = 0
    for (f in fixtures) {
      val e = f["envelope"]!!.jsonObject
      val kind = e["k"]!!.jsonPrimitive.content
      if (!ControlKind.isControl(kind)) continue
      val d = e["d"] as? JsonObject ?: continue
      val mine = f["dir"]!!.jsonPrimitive.content == "phone->script"
      val c = ControlCodec.parse(kind, d, mine)
      assertNotNull("fixture $kind (${f["note"]}) did not parse", c)
      seen++
    }
    assertTrue("expected many fixtures, saw $seen", seen >= 25)
  }

  @Test fun `hello carries typed caps`() {
    val hello = fixtures.map { it["envelope"]!!.jsonObject }.first { it["k"]!!.jsonPrimitive.content == "hello" }
    val h = ControlCodec.parse(Envelope(kind = "hello", data = hello["d"] as JsonObject), mine = false) as Control.Hello
    val sh = h.caps.first { it.name == "sh" }
    assertTrue(sh.gated); assertTrue(sh.heavy)
    assertEquals("text", sh.args.single().type); assertTrue(sh.args.single().required)
    assertFalse(h.caps.first { it.name == "ping" }.gated)
    assertTrue(h.caps.any { it.name == "reboot" && it.danger })
  }

  @Test fun `confirm card binds to a command hash and expires`() {
    val d = HubJson.parseToJsonElement("""{"id":"q1","re":"c9","cmdHash":"abc","text":"Dangerous: rm","yes":"Run","no":"Cancel","ttl":60}""").jsonObject
    val c = ControlCodec.parse("confirm", d, false) as Control.Confirm
    assertEquals("abc", c.cmdHash)
    assertFalse(ControlCodec.confirmExpired(c, 1000, 1000 + 59_000))
    assertTrue(ControlCodec.confirmExpired(c, 1000, 1000 + 61_000))
    val tap = ControlCodec.tapData("t1", "q1", "yes", c.cmdHash)
    assertEquals("abc", tap["cmdHash"]!!.jsonPrimitive.content)
  }

  @Test fun `typed line becomes typed args and the last text arg takes the rest`() {
    val caps = (ControlCodec.parse("hello", fixtures.map { it["envelope"]!!.jsonObject }.first { it["k"]!!.jsonPrimitive.content == "hello" }["d"] as JsonObject, false) as Control.Hello).caps
    val ps = ControlCodec.argsFromLine(caps.first { it.name == "ps" }, "3")
    assertEquals(3L, (ps["n"] as JsonPrimitive).content.toLong()); assertFalse((ps["n"] as JsonPrimitive).isString)
    val sh = ControlCodec.argsFromLine(caps.first { it.name == "sh" }, "echo hi there")
    assertEquals("echo hi there", sh["cmd"]!!.jsonPrimitive.content)
    assertTrue(ControlCodec.argsFromLine(caps.first { it.name == "ping" }, "").isEmpty())
  }

  @Test fun `job cards collapse to one card at the first position with the latest data`() {
    fun job(n: Int, state: String) = ControlCodec.raw("job", buildJsonObject { put("job", n); put("state", state); put("label", "backup") })
    val r1 = job(7, "running"); val r2 = job(7, "done"); val other = job(8, "running")
    val out = ControlCodec.collapseJobs(listOf("a" to r1, "x" to null, "b" to other, "c" to r2))
    assertEquals(r2, out["a"]); assertNull(out["c"]); assertEquals(other, out["b"])
    assertFalse(out.containsKey("x"))
  }

  @Test fun `a job that runs again gets a new card, and its running answer goes`() {
    fun job(state: String) = """{"k":"job","d":{"job":1,"state":"$state","label":"demo"}}"""
    val answer = """{"k":"reply","d":{"re":"c1","status":"running","text":"Job 1 running","job":1}}"""
    val out = ControlCodec.collapseJobs(listOf("a" to answer, "b" to job("running"), "c" to job("done"), "d" to job("running"), "e" to answer))
    assertNull(out["a"]); assertTrue(out.containsKey("a"))
    assertEquals(job("done"), out["b"]); assertNull(out["c"]); assertEquals(job("running"), out["d"])
    assertFalse(out.containsKey("e")) // no update after it yet
  }

  @Test fun `phone sends a command and receives a card from the script`() = runTest {
    val hub = FakeHub().apply { channels += ChannelDto("c1", "json", "Laptop", encrypted = true) }
    val key = Enc1Key.generate()
    val store = FakeStore()
    val phone = ChatEngine(hub.device("dP"), store, FakeKeys().apply { map["c1"] = key }, { Me("dP", "phone") }, HubCapabilities())
    val script = ChatEngine(hub.device("dS"), FakeStore(), FakeKeys().apply { map["c1"] = key }, { Me("dS", "laptop") }, HubCapabilities())
    phone.refreshChats(); script.refreshChats(); phone.sync("c1"); script.sync("c1")

    val sent = phone.sendControl("c1", "cmd", ControlCodec.cmdData("c1x", "status", null, 1000))
    assertEquals(Content.CONTROL, sent.content); assertEquals("▶ status", sent.body)

    script.sendControl("c1", "hello", buildJsonObject { put("v", 1); put("name", "laptop") }) // the script's engine only stands in for a script here
    script.sendControl("c1", "tap", ControlCodec.tapData("t", "q", "yes", null))
    phone.sync("c1")
    val rows = store.messages.values.filter { it.chatId == "c1" }
    assertEquals(3, rows.size)
    val hello = rows.single { it.raw!!.startsWith("""{"k":"hello"""") }
    assertTrue(hello.hidden)                       // the command list is kept but not shown
    assertEquals(1, rows.count { it.mine })        // own command is not duplicated by sync
  }
}
