package com.linkwell.core

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.HalfSignedOut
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

/** Linking this phone's device to its app session, and what signing phones out does with it. */
class SessionDeviceTest {
  private val server = MockWebServer()
  private val url get() = server.url("/").toString().trimEnd('/')
  private val linking = HubCapabilities(features = setOf("app-sessions", "session-device", "device-sign-out"))
  private var asked = 0
  private lateinit var id: Identity

  @Before fun setUp() { server.start(); id = Identity(url, "d1", "Phone", "hubt", "priya", password = null, appToken = "hubs_1") }
  @After fun tearDown() = server.close()

  private fun flows(caps: HubCapabilities = linking) = AccountFlows(OkHttpHub(url, { id.token }, { id.appToken }), { id }, FakeKeys(), { caps }, { asked++ })
  private fun ok() { server.enqueue(MockResponse.Builder().code(204).build()) }
  private fun json(code: Int, body: String) { server.enqueue(MockResponse.Builder().code(code).body(body).build()) }
  private fun error(code: Int) = json(code, """{"error":{"code":"x","message":"no"}}""")
  private fun login() = json(200, """{"account":{"id":"a","username":"priya","role":"user"},"token":"hubs_NEW","session":{"id":"s","deviceId":null}}""")
  private fun paths() = List(server.requestCount) { server.takeRequest().let { it.method + " " + it.url.encodedPath.removePrefix("/api/v1/") } }

  @Test fun `the session is linked once, with the app token`() = runTest {
    ok()
    id = flows().linkDevice()!!
    assertTrue(id.linked)
    val r = server.takeRequest()
    assertEquals("PUT", r.method); assertEquals("/api/v1/auth/app-sessions/current/device", r.url.encodedPath)
    assertEquals("""{"deviceId":"d1"}""", r.body!!.utf8()); assertEquals("Bearer hubs_1", r.headers["Authorization"])
    assertNull(flows().linkDevice()); assertEquals(1, server.requestCount)
  }

  @Test fun `a failed link says nothing and is tried again`() = runTest {
    for (code in listOf(404, 500, 401)) { error(code); assertNull(flows().linkDevice()) }
    assertEquals("nobody is asked for a password", 0, asked)
    ok()
    assertTrue(flows().linkDevice()!!.linked); assertEquals(4, server.requestCount)
  }

  @Test fun `nothing to link without the feature or without an app session`() = runTest {
    assertNull(flows(HubCapabilities(features = setOf("app-sessions"))).linkDevice())
    id = id.copy(appToken = null); assertNull(flows().linkDevice())
    id = id.copy(password = "pw"); assertNull(flows().linkDevice())
    assertEquals(0, server.requestCount)
  }

  @Test fun `every new app session has to be linked again`() = runTest {
    val linked = id.copy(linked = true)
    suspend fun again(newToken: Boolean) = AccountFlows.signInAgain(OkHttpHub(url, { null }), linked, null, "pw", linking, newToken) { t -> OkHttpHub(url, { t }) }
    login(); json(200, """{"id":"d1","name":"Phone"}"""); json(201, """{"token":"hubt_NEW"}"""); json(200, """{"device":{"id":"d1","name":"Phone"}}""")
    again(newToken = true).let { assertEquals("hubs_NEW", it.appToken); assertFalse(it.linked) }
    login(); json(200, """{"id":"d1","name":"Phone"}""")
    assertFalse(again(newToken = false).linked)
    login()
    id = linked.copy(appToken = null, password = "pw")
    assertFalse(flows().upgradeToAppToken()!!.linked)
    login(); json(201, """{"id":"d2","name":"Phone"}"""); json(201, """{"token":"hubt_NEW"}"""); json(200, """{"channels":[]}""")
    val first = AccountFlows.signIn(OkHttpHub(url, { null }), url, "priya", "pw", "Phone", linking)
    assertEquals("d2", first.deviceId); assertFalse(first.linked)
  }

  // ---- signing out ----

  @Test fun `a linked phone is signed out by its device alone`() = runTest {
    ok()
    flows().signOutPhone("d2", emptyList())
    assertEquals(listOf("POST devices/d2/disable"), paths())
  }

  @Test fun `an unlinked phone loses its messages first, then its sign-ins`() = runTest {
    ok(); error(404); ok()
    flows().signOutPhone("d2", listOf("s1", "s2"))
    assertEquals(listOf("POST devices/d2/disable", "DELETE auth/app-sessions/s1", "DELETE auth/app-sessions/s2"), paths())
  }

  @Test fun `half signed out is told apart from not signed out`() = runTest {
    error(500)
    try { flows().signOutPhone("d2", listOf("s1")); fail() } catch (e: HubException.Server) { }
    ok(); error(500)
    try { flows().signOutPhone("d2", listOf("s1")); fail() } catch (e: HalfSignedOut) { }
    error(500)
    try { flows().signOutPhone(null, listOf("s1")); fail() } catch (e: HubException.Server) { }
  }

  @Test fun `my own sign-out does not mind that the linked session is over`() = runTest {
    id = id.copy(linked = true)
    ok(); error(401)
    flows().signOut()
    assertEquals(listOf("POST devices/me/sign-out", "POST auth/logout"), paths())
    assertEquals(0, asked)
  }
}
