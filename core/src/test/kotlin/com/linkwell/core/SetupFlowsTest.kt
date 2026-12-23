package com.linkwell.core

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.Identity
import com.linkwell.core.account.Leftover
import com.linkwell.core.account.LeftoverStore
import com.linkwell.core.account.NoComputerException
import com.linkwell.core.chat.Chat
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Codes for phones and computers, and what stays on the hub when a set-up is not finished. */
class SetupFlowsTest {
  /** Devices and chats of one account. [refuse] and [drop]: "METHOD path-start" that answers 500, or whose answer gets lost. */
  private inner class Hub : Dispatcher() {
    val devices = linkedMapOf("me" to "active")
    val names = mutableMapOf("me" to "Phone")
    val chats = linkedMapOf<String, String>()
    val assigned = mutableSetOf<Pair<String, String>>()
    val paired = mutableSetOf<String>()
    val log = mutableListOf<String>()
    var refuse: String? = null
    var drop: String? = null
    private var n = 0

    override fun dispatch(request: RecordedRequest): MockResponse {
      val path = request.url.encodedPath.removePrefix("/api/v1/"); val line = "${request.method} $path"
      log += line
      refuse?.let { if (line.startsWith(it)) return answer(500, """{"error":{"code":"x","message":"no","requestId":"r"}}""") }
      val r = answer(path.split('/'), request)
      drop?.let { if (line.startsWith(it)) return MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() }
      return r
    }

    private fun answer(p: List<String>, r: RecordedRequest): MockResponse = when {
      p == listOf("devices") && r.method == "GET" -> answer(200, """{"devices":[${devices.keys.joinToString { device(it) }}]}""")
      p == listOf("devices") -> { val id = "d${++n}"; devices[id] = "active"; names[id] = field(r, "name"); answer(201, device(id)) }
      p == listOf("devices", "me", "channels") -> answer(200, """{"device":${device("me")},"channels":[${chats.filter { it.value == "active" && ("me" to it.key) in assigned }.keys.joinToString { chat(it) }}]}""")
      p.size == 3 && p[2] == "disable" -> { (if (p[0] == "devices") devices else chats)[p[1]] = "disabled"; answer(204, "") }
      p[0] == "devices" && p.size == 2 -> { devices[p[1]] = "active"; answer(200, device(p[1])) }
      p[0] == "devices" && p[2] == "pairing-code" -> if (devices[p[1]] == "active") answer(201, """{"code":"CODE-${++n}","expiresAt":"2026-12-23T00:00:00Z"}""") else answer(404, """{"error":{"code":"x"}}""")
      p[0] == "devices" && p.size == 4 -> { assigned += p[1] to p[3]; answer(204, "") }
      p == listOf("credentials") -> answer(200, """{"credentials":[${if (r.url.queryParameter("deviceId") in paired) """{"id":"k"}""" else ""}]}""")
      p == listOf("assignments") -> r.url.queryParameter("channelId").let { c -> answer(200, """{"assignments":[${assigned.filter { it.second == c }.joinToString { """{"deviceId":"${it.first}","channelId":"$c"}""" }}]}""") }
      p == listOf("channels") && r.method == "GET" -> answer(200, """{"channels":[${chats.keys.joinToString { chat(it) }}]}""")
      p == listOf("channels") -> field(r, "name").let { name ->
        if (name in names.values) answer(400, """{"error":{"code":"invalid_request","message":"taken"}}""")
        else { val id = "c${++n}"; chats[id] = "active"; names[id] = name; answer(201, chat(id)) }
      }
      p[0] == "channels" -> answer(200, chat(p[1]))
      else -> answer(404, "")
    }

    private fun field(r: RecordedRequest, name: String) = Regex("\"$name\":\"([^\"]*)\"").find(r.body!!.utf8())!!.groupValues[1]
    private fun device(id: String) = """{"id":"$id","name":"${names[id]}","status":"${devices[id]}"}"""
    private fun chat(id: String) = """{"id":"$id","type":"json","name":"${names[id]}"}"""
    private fun answer(code: Int, body: String) = MockResponse.Builder().code(code).body(body).build()
    fun activeDevices() = devices.filterValues { it == "active" }.keys
    fun activeChats() = chats.filterValues { it == "active" }.keys
  }

  private class Kept : LeftoverStore {
    val map = linkedMapOf<String, Leftover>()
    override suspend fun all() = map.values.toList()
    override suspend fun put(leftover: Leftover) { map[leftover.id] = leftover }
    override suspend fun remove(id: String) { map.remove(id) }
  }

  private val server = MockWebServer()
  private val hub = Hub()
  private val kept = Kept()
  private val keys = FakeKeys()
  private var now = 1_000_000L
  private val url get() = server.url("/").toString().trimEnd('/')

  @Before fun setUp() { server.dispatcher = hub; server.start() }
  @After fun tearDown() = server.close()

  /** A new one stands for the app's next start: only [kept] and [keys] stay. */
  private fun flows() = Identity(url, "me", "Phone", "hubt", "priya", password = null, appToken = "hubs").let { id ->
    AccountFlows(OkHttpHub(url, { id.token }, { id.appToken }), { id }, keys, { HubCapabilities(features = setOf("channel-manage")) }, now = { now }, leftovers = kept)
  }
  private fun chat(id: String, title: String = "Laptop") = Chat(id, "json", title, encrypted = true, direct = false, title = title)

  // ---- another phone ----

  @Test fun `a phone code says how long it works`() = runTest {
    val code = flows().phoneCode("New phone")
    assertEquals(now + 600_000, code.expiresAt)
    assertEquals("CODE-2", (QrLink.parse(code.qr) as QrLink.Pair).code); assertEquals(setOf("me", code.deviceId), hub.activeDevices())
  }

  @Test fun `an unused device is switched off when its code is replaced`() = runTest {
    val f = flows()
    val old = f.phoneCode("New phone"); f.addDeviceQr("New phone")
    assertEquals("disabled", hub.devices[old.deviceId]); assertEquals(2, hub.activeDevices().size)
  }

  @Test fun `a phone that used its code stays`() = runTest {
    val f = flows()
    val old = f.phoneCode("New phone"); hub.paired += old.deviceId; f.phoneCode("New phone")
    assertTrue(old.deviceId in hub.activeDevices()); assertEquals(1, kept.map.size)
  }

  @Test fun `an expired code's device goes at the next look, also after a restart`() = runTest {
    val code = flows().phoneCode("New phone")
    now = code.expiresAt; val before = hub.log.size
    flows().tidy(); assertTrue(code.deviceId in hub.activeDevices()); assertEquals(before, hub.log.size) // somebody may be scanning
    now += 61_000
    hub.refuse = "GET credentials"
    try { flows().tidy(); fail() } catch (e: HubException.Server) { }
    hub.refuse = null
    flows().tidy()
    assertEquals(setOf("me"), hub.activeDevices()); assertTrue(kept.map.isEmpty())
  }

  @Test fun `a failed phone code leaves no device`() = runTest {
    hub.refuse = "POST devices/d1/pairing-code"
    try { flows().phoneCode("New phone"); fail() } catch (e: HubException.Server) { }
    assertEquals(setOf("me"), hub.activeDevices())
  }

  // ---- a computer ----

  @Test fun `a computer gets a chat, a code and an end time`() = runTest {
    val s = flows().createScriptChat("Laptop")
    assertEquals(now + 600_000, s.expiresAt); assertEquals(keys.map[s.chatId]!!.encoded, s.key)
    assertEquals(setOf("me" to s.chatId, "d1" to s.chatId), hub.assigned); assertTrue(kept.map.isEmpty())
  }

  @Test fun `a second computer with the same name gets a number, a group does not`() = runTest {
    assertEquals("Laptop", flows().createScriptChat("Laptop").title)
    assertEquals("Laptop 2", flows().createScriptChat("Laptop").title); assertEquals("Laptop 3", flows().createScriptChat("Laptop").title)
    assertEquals(3, hub.activeChats().size); assertTrue(kept.map.isEmpty())
    try { flows().createChat("Laptop", direct = false); fail() } catch (e: HubException.BadRequest) { }
  }

  @Test fun `wherever a computer's setup breaks, nothing is left`() = runTest {
    for (step in listOf("POST devices", "POST devices/d1/pairing-code", "POST channels", "PATCH channels", "PUT devices/d1", "PUT devices/me")) {
      val hubNow = Hub().also { server.dispatcher = it; it.refuse = step }
      try { flows().createScriptChat("Laptop"); fail(step) } catch (e: HubException.Server) { }
      assertEquals(step, setOf("me"), hubNow.activeDevices()); assertTrue(step, hubNow.activeChats().isEmpty())
      assertTrue(step, keys.map.isEmpty()); assertTrue(step, kept.map.isEmpty())
    }
  }

  @Test fun `without a connection the rest goes at the next look`() = runTest {
    hub.drop = "PATCH"; hub.refuse = "POST channels/"
    try { flows().createScriptChat("Laptop"); fail() } catch (e: HubException.Network) { }
    assertEquals(1, hub.activeChats().size)
    hub.refuse = null
    flows().tidy()
    assertTrue(hub.activeChats().isEmpty()); assertEquals(setOf("me"), hub.activeDevices())
  }

  @Test fun `a chat this phone got after all is never switched off later`() = runTest {
    hub.drop = "PUT devices/me"; hub.refuse = "POST channels/" // it was assigned, the answer got lost, and so did the cleaning up
    try { flows().createChat("Trip", direct = false); fail() } catch (e: HubException.Network) { }
    hub.drop = null; hub.refuse = null
    flows().tidy()
    assertEquals(1, hub.activeChats().size); assertEquals(1, keys.map.size); assertTrue(kept.map.isEmpty())
  }

  @Test fun `an existing computer chat gets a new code for the same device`() = runTest {
    val f = flows(); val first = f.createScriptChat("Laptop")
    hub.devices["d1"] = "disabled"; now += 700_000
    val again = f.newScriptCode(chat(first.chatId))
    assertEquals(first.copy(pairingCode = again.pairingCode, expiresAt = now + 600_000), again); assertFalse(first.pairingCode == again.pairingCode)
    assertEquals("d1", f.computerOf(chat(first.chatId, "Renamed"))!!.id); assertEquals(setOf("me", "d1"), hub.activeDevices())
  }

  @Test fun `a chat without a computer of mine has nothing to renew`() = runTest {
    val f = flows(); val id = f.createChat("Trip", direct = false)
    assertNull(f.computerOf(chat(id)))
    try { f.newScriptCode(chat(id)); fail() } catch (e: NoComputerException) { }
  }
}
