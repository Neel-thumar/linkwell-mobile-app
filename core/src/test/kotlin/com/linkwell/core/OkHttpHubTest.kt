package com.linkwell.core

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.Identity
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class OkHttpHubTest {
  private val server = MockWebServer()
  private lateinit var hub: OkHttpHub

  @Before fun setUp() {
    server.start()
    hub = OkHttpHub(server.url("/").toString(), deviceToken = { "tok" })
  }

  @After fun tearDown() = server.close()

  private fun json(code: Int, body: String, vararg headers: Pair<String, String>) =
    MockResponse.Builder().code(code).body(body).apply { headers.forEach { addHeader(it.first, it.second) } }.build()

  @Test fun `login keeps cookie and csrf for account calls`() = runTest {
    server.enqueue(json(200, """{"account":{"id":"a","username":"u","role":"user"},"csrfToken":"CS"}""", "Set-Cookie" to "hub_session=S; Path=/; HttpOnly"))
    server.enqueue(MockResponse.Builder().code(204).build())
    hub.login("u", "p")
    hub.assignDevice("d1", "c1")
    server.takeRequest()
    val put = server.takeRequest()
    assertEquals("PUT", put.method)
    assertEquals("/api/v1/devices/d1/channels/c1", put.url.encodedPath)
    assertEquals("CS", put.headers["X-CSRF-Token"])
    assertTrue(put.headers["Cookie"]!!.contains("hub_session=S"))
    // The hub rejects an empty JSON body here: no body, no content type.
    assertEquals(0L, put.bodySize)
    assertNull(put.headers["Content-Type"])
  }

  @Test fun `device calls use the bearer token and peek`() = runTest {
    server.enqueue(json(200, """{"messages":[],"nextCursor":null,"readers":[],"devices":[],"extraFromNewServer":1}"""))
    hub.messages("c1", limit = 100, after = "42", peek = true)
    val r = server.takeRequest()
    assertEquals("Bearer tok", r.headers["Authorization"])
    assertEquals("42", r.url.queryParameter("after"))
    assertEquals("true", r.url.queryParameter("peek"))
  }

  @Test fun `an upload reports its progress and arrives whole`() = runTest {
    server.enqueue(MockResponse.Builder().code(200).build())
    val bytes = ByteArray(200_000) { it.toByte() }; val seen = java.util.Collections.synchronizedList(mutableListOf<Long>())
    hub.upload(server.url("/store/b1").toString(), mapOf("Content-Length" to "200000", "x-sum" to "1"), bytes) { seen += it }
    val r = server.takeRequest()
    assertEquals("PUT", r.method); assertEquals("200000", r.headers["Content-Length"]); assertEquals("1", r.headers["x-sum"]); assertNull(r.headers["Authorization"]); assertNull(r.headers["Content-Type"])
    assertTrue(bytes.contentEquals(r.body!!.toByteArray()))
    assertEquals(seen.sorted(), seen.toList()); assertEquals(200_000L, seen.last()); assertTrue(seen.size > 3)
  }

  @Test fun `errors map to types`() = runTest {
    server.enqueue(json(429, """{"error":{"code":"rate_limited","message":"slow down","requestId":"r"}}""", "Retry-After" to "7"))
    try { hub.session(); fail() } catch (e: HubException.RateLimited) { assertEquals(7, e.retryAfterSeconds) }
    server.enqueue(json(401, """{"error":{"code":"unauthorized","message":"no","requestId":"r"}}"""))
    try { hub.session(); fail() } catch (e: HubException.Unauthorized) { }
    server.enqueue(json(403, """{"error":{"code":"forbidden","message":"You have reached your limit of 50 devices.","requestId":"r"}}"""))
    try { hub.session(); fail() } catch (e: HubException.Forbidden) { assertEquals("You have reached your limit of 50 devices.", e.message) }
  }

  @Test fun `account call without session fails locally`() = runTest {
    try { hub.createDevice("x"); fail() } catch (e: HubException.Unauthorized) { }
    assertEquals(0, server.requestCount)
  }

  private val caps = """{"apiVersion":1,"features":["app-sessions","changes-wait","changes","device-sign-out","pairing"],
    "liveWebSocket":false,"limits":{"minPollIntervalSeconds":5,"changesMaxWaitSeconds":25,"retentionMax":1000,
    "jsonPayloadMaxBytes":65536,"messagePageMax":100,"deviceTokenMaxDays":365,"newLimit":1}}"""

  @Test fun `capabilities turn on the new flows`() = runTest {
    server.enqueue(json(200, caps))
    val c = HubCapabilities.from(hub.capabilities())
    assertTrue(c.appSessions && c.changesFeed && c.deviceSignOut && c.fromHub)
    assertEquals(25, c.changesWaitSeconds)
    assertEquals(5_000, c.openChatPollMs)
    // An old hub (no /capabilities) keeps every new flow off.
    assertFalse(HubCapabilities.CURRENT.appSessions || HubCapabilities.CURRENT.changesFeed || HubCapabilities.CURRENT.deviceSignOut)
    // changes without changes-wait is not enough for the long-poll loop.
    server.enqueue(json(200, """{"features":["changes"],"limits":{"changesMaxWaitSeconds":0}}"""))
    assertFalse(HubCapabilities.from(hub.capabilities()).changesFeed)
  }

  @Test fun `app sign-in keeps only the token and sends it as bearer without csrf`() = runTest {
    val accountHub = OkHttpHub(server.url("/").toString(), deviceToken = { null })
    server.enqueue(json(200, """{"account":{"id":"a","username":"u","role":"user"},"token":"hubs_T",
      "session":{"id":"s1","label":"Phone","createdAt":"x","lastSeenAt":"x","expiresAt":"x","current":true},"idleTimeoutSeconds":5184000}"""))
    server.enqueue(json(201, """{"id":"d1","name":"Phone","status":"active"}"""))
    server.enqueue(json(201, """{"token":"hubt_D"}"""))
    server.enqueue(json(200, """{"channels":[{"id":"c1","type":"json","name":"x"}]}"""))
    server.enqueue(MockResponse.Builder().code(204).build())
    val id = AccountFlows.signIn(accountHub, "srv", "u", "pw", "Phone", HubCapabilities.from(HubJsonCaps.parse(caps)))
    assertEquals("hubs_T", id.appToken)
    assertNull(id.password)
    assertTrue(id.canManage)
    val login = server.takeRequest()
    assertEquals("/api/v1/auth/app-login", login.url.encodedPath)
    assertTrue(login.body!!.utf8().contains("\"label\":\"Phone\""))
    repeat(4) {
      val r = server.takeRequest()
      assertEquals("Bearer hubs_T", r.headers["Authorization"])
      assertNull(r.headers["X-CSRF-Token"])
      assertNull(r.headers["Cookie"])
    }
  }

  @Test fun `app token 401 asks to sign in again instead of re-login`() = runTest {
    var signedOut = false
    val id = Identity("srv", "d1", "Phone", "hubt_D", "u", password = null, appToken = "hubs_T")
    val appHub = OkHttpHub(server.url("/").toString(), deviceToken = { id.token }, appToken = { id.appToken })
    val flows = AccountFlows(appHub, { id }, FakeKeys(), onAccountSignedOut = { signedOut = true })
    server.enqueue(json(401, """{"error":{"code":"unauthorized","message":"expired"}}"""))
    try { flows.leave("c1"); fail() } catch (e: HubException.Unauthorized) { }
    assertTrue(signedOut)
    assertEquals(1, server.requestCount) // no login attempt
  }

  @Test fun `sign-out disables the device, then ends the app session`() = runTest {
    val id = Identity("srv", "d1", "Phone", "hubt_D", "u", password = null, appToken = "hubs_T")
    val appHub = OkHttpHub(server.url("/").toString(), deviceToken = { id.token }, appToken = { id.appToken })
    val c = HubCapabilities.from(HubJsonCaps.parse(caps))
    server.enqueue(MockResponse.Builder().code(204).build())
    server.enqueue(MockResponse.Builder().code(204).build())
    AccountFlows(appHub, { id }, FakeKeys(), caps = { c }).signOut()
    val first = server.takeRequest()
    assertEquals("/api/v1/devices/me/sign-out", first.url.encodedPath)
    assertEquals("Bearer hubt_D", first.headers["Authorization"])
    val second = server.takeRequest()
    assertEquals("/api/v1/auth/logout", second.url.encodedPath)
    assertEquals("Bearer hubs_T", second.headers["Authorization"])
  }

  @Test fun `changes sends after and wait with the device token`() = runTest {
    server.enqueue(json(200, """{"cursor":"77","channels":[{"channelId":"c1","latestCursor":"77","latestAt":"x"}],"channelIds":["c1","c2"]}"""))
    val r = hub.changes("70", 25)
    assertEquals("77", r.cursor); assertEquals("c1", r.channels.single().channelId); assertEquals(listOf("c1", "c2"), r.channelIds)
    val req = server.takeRequest()
    assertEquals("/api/v1/devices/me/changes", req.url.encodedPath)
    assertEquals("70", req.url.queryParameter("after")); assertEquals("25", req.url.queryParameter("wait"))
    assertEquals("Bearer tok", req.headers["Authorization"])
    server.enqueue(json(200, """{"cursor":null,"channels":[],"channelIds":[]}"""))
    hub.changes(null, 0)
    val bare = server.takeRequest()
    assertNull(bare.url.queryParameter("after")); assertNull(bare.url.queryParameter("wait"))
  }

  @Test fun `device token manages chats with the channel manage scope, and pairing asks for it`() = runTest {
    repeat(3) { server.enqueue(MockResponse.Builder().code(204).build()) }
    server.enqueue(json(403, """{"error":{"code":"forbidden","message":"Missing scope channel:manage.","requestId":"r"}}"""))
    hub.deviceLeave("c1"); hub.deviceRemoveMember("c1", "a9"); hub.deviceDisable("c1")
    val leave = server.takeRequest()
    assertEquals("Bearer tok", leave.headers["Authorization"]); assertNull(leave.headers["X-CSRF-Token"])
    assertEquals("/api/v1/channels/c1/leave", leave.url.encodedPath)
    assertEquals("DELETE", server.takeRequest().method)
    assertEquals("/api/v1/channels/c1/disable", server.takeRequest().url.encodedPath)
    try { hub.deviceLeave("c1"); fail() } catch (e: HubException.Forbidden) { }

    server.enqueue(json(200, """{"account":{"id":"a","username":"u","role":"user"},"csrfToken":"CS"}""", "Set-Cookie" to "hub_session=S; Path=/"))
    server.enqueue(json(201, """{"code":"ABCD-EFGH","expiresAt":"2026-12-20T10:00:00Z"}"""))
    server.takeRequest()
    hub.login("u", "p")
    hub.pairingCode("d1", listOf("channel:read", "channel:manage"))
    server.takeRequest()
    assertTrue(server.takeRequest().body!!.utf8().contains("channel:manage"))
  }

  @Test fun `owner calls use the right endpoints`() = runTest {
    server.enqueue(json(200, """{"account":{"id":"a","username":"u","role":"user"},"csrfToken":"CS"}""", "Set-Cookie" to "hub_session=S; Path=/"))
    repeat(3) { server.enqueue(MockResponse.Builder().code(204).build()) }
    hub.login("u", "p")
    hub.removeMember("c1", "acc9")
    hub.setMemberRole("c1", "acc9", "readonly")
    hub.disableChannel("c1")
    server.takeRequest()
    val rm = server.takeRequest()
    assertEquals("DELETE", rm.method); assertEquals("/api/v1/channels/c1/members/acc9", rm.url.encodedPath)
    val role = server.takeRequest()
    assertEquals("PATCH", role.method); assertTrue(role.body!!.utf8().contains("\"readonly\""))
    val off = server.takeRequest()
    assertEquals("POST", off.method); assertEquals("/api/v1/channels/c1/disable", off.url.encodedPath)
    assertEquals("CS", off.headers["X-CSRF-Token"])
  }

  @Test fun `audio call start has no body, video call start sends media video`() = runTest {
    val view = """{"id":"c1","channelId":"ch","status":"ringing","role":"caller","peer":{"deviceId":"d2","name":"B"},"media":"video"}"""
    server.enqueue(json(201, view)); server.enqueue(json(201, view))
    hub.startCall("ch")
    val audio = server.takeRequest()
    assertEquals(0L, audio.bodySize)
    assertNull(audio.headers["Content-Type"])
    assertEquals("video", hub.startCall("ch", video = true).media)
    val video = server.takeRequest()
    assertEquals("""{"media":"video"}""", video.body!!.utf8())
    assertTrue(video.headers["Content-Type"]!!.startsWith("application/json"))
  }

  @Test fun `capabilities read video calls and the signal limit`() = runTest {
    server.enqueue(json(200, """{"apiVersion":1,"features":["calls","video-calls"],"liveWebSocket":false,"calls":{"stunServers":["stun:x"],"ringSeconds":30,"setupSeconds":90,"signalMaxBytes":32768},"limits":{}}"""))
    val caps = HubCapabilities.from(hub.capabilities())
    assertTrue(caps.videoCalls)
    assertEquals(32768, caps.callSignalMaxBytes)
    assertFalse(HubCapabilities.CURRENT.copy(features = setOf("video-calls")).videoCalls)
  }

  @Test fun `push requests have the shapes the hub takes`() = runTest {
    fun ok() = server.enqueue(MockResponse.Builder().code(204).build())
    ok(); hub.registerPush("a-push-token-of-this-phone")
    server.takeRequest().let {
      assertEquals("PUT /api/v1/devices/me/push", it.method + " " + it.url.encodedPath)
      assertEquals("Bearer tok", it.headers["Authorization"]); assertEquals("""{"token":"a-push-token-of-this-phone"}""", it.body!!.utf8())
    }
    ok(); hub.removePush()
    server.takeRequest().let { assertEquals("DELETE /api/v1/devices/me/push", it.method + " " + it.url.encodedPath) }
    ok(); hub.mute("c1", "2027-01-01T08:00:00Z")
    server.takeRequest().let { assertEquals("PUT /api/v1/devices/me/channels/c1/mute", it.method + " " + it.url.encodedPath); assertEquals("""{"until":"2027-01-01T08:00:00Z"}""", it.body!!.utf8()) }
    ok(); hub.mute("c1")
    server.takeRequest().let { assertEquals(0L, it.bodySize); assertNull("the hub refuses an empty JSON body", it.headers["Content-Type"]) }
    ok(); hub.unmute("c1")
    server.takeRequest().let { assertEquals("DELETE /api/v1/devices/me/channels/c1/mute", it.method + " " + it.url.encodedPath) }
    server.enqueue(json(200, """{"result":"gone"}"""))
    assertEquals("gone", hub.testPush().result)
    server.takeRequest().let { assertEquals("POST /api/v1/devices/me/push/test", it.method + " " + it.url.encodedPath); assertEquals(0L, it.bodySize) }
  }

  @Test fun `push status reads both kinds of mute`() = runTest {
    server.enqueue(json(200, """{"enabled":true,"registered":false,"mutes":[{"channelId":"a","until":null},{"channelId":"b","until":"2027-01-01T08:00:00.000Z"}],"later":1}"""))
    val s = hub.pushStatus()
    assertTrue(s.enabled); assertFalse(s.registered)
    assertEquals(listOf("a" to null, "b" to "2027-01-01T08:00:00.000Z"), s.mutes.map { it.channelId to it.until })
  }

  @Test fun `the notify flag is sent only when there is one`() = runTest {
    val stored = """{"id":"m","channelId":"c1","senderDeviceId":"d","type":"json.message","payload":{},"createdAt":"","cursor":"1"}"""
    val bodies = listOf(null, true, false).map { flag ->
      server.enqueue(json(201, stored))
      hub.publish("c1", kotlinx.serialization.json.JsonPrimitive("x"), notify = flag); server.takeRequest().body!!.utf8()
    }
    assertEquals(listOf("""{"payload":"x"}""", """{"payload":"x","notify":true}""", """{"payload":"x","notify":false}"""), bodies)
  }
}

private object HubJsonCaps {
  fun parse(text: String) = com.linkwell.core.hub.HubJson.decodeFromString<com.linkwell.core.hub.CapabilitiesResponse>(text)
}
