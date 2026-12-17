package com.linkwell.core

import com.linkwell.core.hub.HubException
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
}
