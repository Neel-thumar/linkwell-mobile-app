package com.linkwell.core

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.Identity
import com.linkwell.core.account.SignUpTokens
import com.linkwell.core.hub.CapabilitiesResponse
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import java.time.Instant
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

/** Inviting a new person (feature `user-invites`) against a mock hub. */
class SignUpInvitesTest {
  private class Kept : SignUpTokens {
    val map = linkedMapOf<String, String>()
    override suspend fun ids() = map.keys.toSet()
    override suspend fun get(inviteId: String) = map[inviteId]
    override suspend fun put(inviteId: String, token: String?) { if (token == null) map.remove(inviteId) else map[inviteId] = token }
  }

  private val server = MockWebServer()
  private val url get() = server.url("/").toString().trimEnd('/')
  private val kept = Kept()
  private val now = Instant.parse("2026-12-24T10:00:00Z")

  @Before fun setUp() = server.start()
  @After fun tearDown() = server.close()

  /** A new one stands for the app's next start. The stored server may end in a slash. */
  private fun flows() = Identity("$url/", "d1", "Phone", "hubt", "priya", password = null, appToken = "hubs").let { id ->
    AccountFlows(OkHttpHub(url, { id.token }, { id.appToken }), { id }, FakeKeys(), { HubCapabilities.CURRENT }, now = now::toEpochMilli, signUpTokens = kept)
  }
  private fun json(code: Int, body: String) { server.enqueue(MockResponse.Builder().code(code).body(body).build()) }
  private fun error(code: Int) = json(code, """{"error":{"code":"x","message":"no"}}""")
  private fun invite(id: String, used: Int = 0, until: String = "2026-12-30T10:00:00Z", made: String = "2026-12-23T10:00:00Z", revoked: String? = null) =
    """{"id":"$id","label":null,"maxUses":1,"useCount":$used,"createdAt":"$made","expiresAt":"$until","revokedAt":${revoked?.let { "\"$it\"" }}}"""
  private fun list(vararg invites: String, limit: Int = 5, remaining: Int = 3) = json(200, """{"invites":[${invites.joinToString()}],"limit":$limit,"remaining":$remaining}""")

  @Test fun `a new invite is a sign-up link, and can be shown again after a restart`() = runTest {
    json(201, """{"link":${invite("i1")},"token":"hubi_SECRET.x"}""")
    val made = flows().newSignUpInvite()
    assertEquals("$url/signup#hubi_SECRET.x", made.link); assertEquals("2026-12-30T10:00:00Z", made.expiresAt)
    val r = server.takeRequest()
    assertEquals("POST", r.method); assertEquals("/api/v1/auth/invites", r.url.encodedPath); assertEquals("{}", r.body!!.utf8()); assertEquals("Bearer hubs", r.headers["Authorization"])
    list(invite("i1"))
    assertEquals(made.link, flows().signUpInvites().open.single().link)
    assertFalse("SECRET" in made.toString())
  }

  @Test fun `only invites that still work are listed, newest first`() = runTest {
    kept.map += mapOf("used" to "t", "old" to "t", "back" to "t", "mine" to "hubi_M")
    list(invite("used", used = 1), invite("old", until = "2026-12-24T09:59:59Z"), invite("back", revoked = "2026-12-23T11:00:00Z"),
      invite("mine"), invite("elsewhere", made = "2026-12-24T09:00:00Z"), limit = 5, remaining = 2)
    val r = flows().signUpInvites()
    assertEquals(listOf("elsewhere", "mine"), r.open.map { it.id })
    assertNull("made on another phone", r.open[0].link); assertEquals("$url/signup#hubi_M", r.open[1].link)
    assertEquals(5, r.limit); assertEquals(2, r.remaining)
    assertEquals("secrets nobody needs are dropped", setOf("mine"), kept.map.keys)
  }

  @Test fun `an invite taken back is forgotten, also when it was gone already`() = runTest {
    kept.map += mapOf("a" to "t", "b" to "t", "c" to "t")
    server.enqueue(MockResponse.Builder().code(204).build())
    flows().takeBackSignUpInvite("a")
    assertEquals("DELETE /api/v1/auth/invites/a", server.takeRequest().let { it.method + " " + it.url.encodedPath })
    error(404); flows().takeBackSignUpInvite("b")
    error(500); try { flows().takeBackSignUpInvite("c"); fail() } catch (e: HubException.Server) { }
    assertEquals("still works, so still shown", setOf("c"), kept.map.keys)
  }

  @Test fun `off and none left are told apart, and leave nothing behind`() = runTest {
    error(403); try { flows().newSignUpInvite(); fail() } catch (e: HubException.Forbidden) { }
    error(409); try { flows().newSignUpInvite(); fail() } catch (e: HubException.Conflict) { }
    assertTrue(kept.map.isEmpty())
  }

  @Test fun `the hub decides whether there are invites and linked sign-ins`() {
    fun caps(vararg f: String) = HubCapabilities.from(CapabilitiesResponse(features = f.toList()))
    assertTrue(caps("user-invites").userInvites); assertFalse(caps("app-sessions").userInvites); assertFalse(HubCapabilities.CURRENT.userInvites)
    assertTrue(caps("session-device").sessionDevice); assertFalse(HubCapabilities.CURRENT.sessionDevice)
  }
}
