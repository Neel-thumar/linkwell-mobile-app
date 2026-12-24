package com.linkwell.core

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.GoogleResult
import com.linkwell.core.account.Identity
import com.linkwell.core.hub.CapabilitiesResponse
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.HubJson
import com.linkwell.core.hub.OkHttpHub
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Google sign-in, sign-up and signing in again, against a mock hub (answers as in the hub's HUB-UPDATES of 2026-12-24). */
class GoogleAccountTest {
  private val server = MockWebServer()
  private val url get() = server.url("/").toString().trimEnd('/')
  private val caps = HubCapabilities(features = setOf("app-sessions", "google-app-login"))
  private val old get() = Identity(url, "d1", "Phone", "hubt_OLD", "priya", password = null, appToken = "hubs_OLD", linked = true)

  @Before fun setUp() = server.start()
  @After fun tearDown() = server.close()

  private fun json(code: Int, body: String) { server.enqueue(MockResponse.Builder().code(code).body(body).build()) }
  private fun error(code: Int, message: String = "no") = json(code, """{"error":{"code":"x","message":"$message","requestId":"r"}}""")
  private val session = """"account":{"id":"a","username":"priya","role":"user"},"token":"hubs_NEW","session":{"id":"s"},"idleTimeoutSeconds":5184000"""
  private fun signedIn() = json(200, """{"status":"signed_in",$session}""")
  private fun usernameNeeded() = json(200, """{"status":"username_needed","ticket":"TICKET","ticketExpiresInSeconds":900,"suggestedUsername":"ada"}""")
  private fun registers() { json(201, """{"id":"d9","name":"Phone"}"""); json(201, """{"token":"hubt_NEW"}"""); json(200, """{"channels":[]}""") }
  private fun hub() = OkHttpHub(url, deviceToken = { null })
  private fun device(token: String) = OkHttpHub(url, deviceToken = { token })
  private fun paths() = List(server.requestCount) { server.takeRequest().let { it.method + " " + it.url.encodedPath.removePrefix("/api/v1/") } }

  @Test fun `someone with an account is signed in and the phone registered`() = runTest {
    signedIn(); registers()
    val r = AccountFlows.googleSignIn(hub(), url, "ID", "Phone", caps) as GoogleResult.SignedIn
    assertEquals(Identity(url, "d9", "Phone", "hubt_NEW", "priya", null, "hubs_NEW", viaGoogle = true), r.identity)
    assertEquals("""{"idToken":"ID","label":"Phone"}""", server.takeRequest().body!!.utf8())
    assertEquals("Bearer hubs_NEW", server.takeRequest().headers["Authorization"])
  }

  @Test fun `a new person gets a ticket and nothing is made yet`() = runTest {
    usernameNeeded()
    val r = AccountFlows.googleSignIn(hub(), url, "ID", "Phone", caps) as GoogleResult.NewPerson
    assertEquals("TICKET", r.ticket); assertEquals("ada", r.suggestedUsername)
    assertEquals(1, server.requestCount)
  }

  @Test fun `the ticket and a username make the account`() = runTest {
    json(201, "{$session}"); registers()
    val id = AccountFlows.googleSignUp(hub(), url, "TICKET", "priya", "Phone", caps)
    assertTrue(id.viaGoogle); assertEquals("hubs_NEW", id.appToken); assertNull(id.password)
    val sent = server.takeRequest()
    assertEquals("/api/v1/auth/google/app-signup", sent.url.encodedPath)
    assertEquals("""{"ticket":"TICKET","username":"priya","label":"Phone"}""", sent.body!!.utf8())
  }

  @Test fun `a taken name is told and keeps the ticket usable`() = runTest {
    error(400, "Username is already taken."); json(201, "{$session}"); registers()
    val hub = hub()
    try { AccountFlows.googleSignUp(hub, url, "TICKET", "ada", "Phone", caps); fail() } catch (e: HubException.BadRequest) { assertTrue("taken" in e.message!!) }
    assertEquals("priya", AccountFlows.googleSignUp(hub, url, "TICKET", "priya", "Phone", caps).username)
  }

  @Test fun `a failure after signing in ends that session`() = runTest {
    signedIn(); error(500); server.enqueue(MockResponse.Builder().code(204).build())
    try { AccountFlows.googleSignIn(hub(), url, "ID", "Phone", caps); fail() } catch (e: HubException.Server) { }
    assertEquals(listOf("POST auth/google/app-login", "POST devices", "POST auth/logout"), paths())
  }

  @Test fun `signing in again keeps the device`() = runTest {
    signedIn(); json(200, """{"id":"d1","name":"Phone"}"""); json(201, """{"token":"hubt_NEW"}""")
    json(200, """{"device":{"id":"d1","name":"Phone"},"channels":[]}""")
    val id = AccountFlows.signInAgainWithGoogle(hub(), old, "ID", caps, newToken = true, ::device)
    assertEquals(old.copy(token = "hubt_NEW", appToken = "hubs_NEW", linked = false, viaGoogle = true), id)
  }

  @Test fun `signing in again never makes an account`() = runTest {
    usernameNeeded(); error(403)
    repeat(2) {
      try { AccountFlows.signInAgainWithGoogle(hub(), old, "ID", caps, newToken = true, ::device); fail() } catch (e: DifferentAccountException) { }
    }
    assertEquals(2, server.requestCount)
  }

  @Test fun `somebody else's Google account is refused and its session ended`() = runTest {
    signedIn(); error(404); server.enqueue(MockResponse.Builder().code(204).build())
    try { AccountFlows.signInAgainWithGoogle(hub(), old, "ID", caps, newToken = true, ::device); fail() } catch (e: DifferentAccountException) { }
    assertEquals(listOf("POST auth/google/app-login", "PATCH devices/d1", "POST auth/logout"), paths())
  }

  @Test fun `Google is offered only when the hub names the feature`() {
    fun caps(features: String) = HubCapabilities.from(HubJson.decodeFromString<CapabilitiesResponse>("""{"features":[$features],"google":{"serverClientId":"x.apps","signup":true}}"""))
    assertEquals("x.apps", caps("\"google-app-login\"").googleClientId)
    assertTrue(caps("\"google-app-login\"").googleSignUp)
    assertNull(caps("").googleClientId)
    assertNull(HubCapabilities.from(CapabilitiesResponse(features = listOf("google-app-login"))).googleClientId)
  }
}
