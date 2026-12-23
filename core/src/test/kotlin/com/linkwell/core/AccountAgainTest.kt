package com.linkwell.core

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.ApprovalNeededException
import com.linkwell.core.account.ChatRole
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.Identity
import com.linkwell.core.account.NeedsAccountException
import com.linkwell.core.account.OtherServerException
import com.linkwell.core.chat.Chat
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Signing in again, adding the account to a QR phone, borrowing keys, codes and roles, against a mock hub. */
class AccountAgainTest {
  private val server = MockWebServer()
  private val url get() = server.url("/").toString().trimEnd('/')
  private val all = HubCapabilities(features = setOf("app-sessions", "device-sign-out", "channel-manage", "key-id"))
  private val old get() = Identity(url, "d1", "Phone", "hubt_OLD", "priya", password = null, appToken = "hubs_OLD")
  private val qrPhone get() = old.copy(appToken = null)

  @Before fun setUp() = server.start()
  @After fun tearDown() = server.close()

  private fun json(code: Int, body: String) { server.enqueue(MockResponse.Builder().code(code).body(body).build()) }
  private fun error(code: Int) = json(code, """{"error":{"code":"x","message":"no","requestId":"r"}}""")
  private fun ok() { server.enqueue(MockResponse.Builder().code(204).build()) }
  private fun login(user: String = "priya") = json(200, """{"account":{"id":"a","username":"$user","role":"user"},"token":"hubs_NEW","session":{"id":"s"}}""")
  private fun device(token: String) = OkHttpHub(url, deviceToken = { token })
  private suspend fun again(id: Identity = old, username: String? = null, newToken: Boolean = true, caps: HubCapabilities = all) =
    AccountFlows.signInAgain(OkHttpHub(url, deviceToken = { null }), id, username, "pw", caps, newToken, ::device)
  private fun paths() = List(server.requestCount) { server.takeRequest().let { it.method + " " + it.url.encodedPath.removePrefix("/api/v1/") } }

  @Test fun `signing in again keeps the device and gets a new token for it`() = runTest {
    login(); json(200, """{"id":"d1","name":"Phone"}"""); json(201, """{"token":"hubt_NEW"}""")
    json(200, """{"device":{"id":"d1","name":"Phone"},"channels":[]}""")
    assertEquals(old.copy(token = "hubt_NEW", appToken = "hubs_NEW"), again())
    server.takeRequest()
    val on = server.takeRequest()
    assertEquals("PATCH", on.method); assertEquals("""{"status":"active"}""", on.body!!.utf8()); assertEquals("Bearer hubs_NEW", on.headers["Authorization"])
    assertTrue(server.takeRequest().body!!.utf8().contains("\"deviceId\":\"d1\""))
    assertEquals("Bearer hubt_NEW", server.takeRequest().headers["Authorization"])
  }

  @Test fun `another account is refused and its new session ended`() = runTest {
    login("mallory"); error(404); ok()
    try { again(username = "mallory"); fail() } catch (e: DifferentAccountException) { }
    assertEquals(listOf("POST auth/app-login", "PATCH devices/d1", "POST auth/logout"), paths())
  }

  @Test fun `a wrong password does nothing else`() = runTest {
    error(401)
    try { again(); fail() } catch (e: HubException.Unauthorized) { }
    assertEquals(1, server.requestCount)
  }

  @Test fun `a failure half way ends the new session`() = runTest {
    login(); json(200, """{"id":"d1","name":"Phone"}"""); error(500); ok()
    try { again(); fail() } catch (e: HubException.Server) { }
    assertEquals("POST auth/logout", paths().last())
  }

  @Test fun `an old hub keeps the password for its cookie session`() = runTest {
    json(200, """{"account":{"id":"a","username":"priya","role":"user"},"csrfToken":"CS"}""")
    json(200, """{"id":"d1","name":"Phone"}"""); json(201, """{"token":"hubt_NEW"}"""); json(200, """{"device":{"id":"d1","name":"Phone"}}""")
    val id = again(caps = HubCapabilities.CURRENT)
    assertEquals("pw", id.password); assertNull(id.appToken); assertTrue(id.canManage)
  }

  @Test fun `password once adds the account and keeps the device token`() = runTest {
    login(); json(200, """{"id":"d1","name":"Phone"}""")
    // Paired from the hub's web page: the stored name was only the phone's name.
    val id = again(qrPhone.copy(username = "Phone"), username = " Priya ", newToken = false)
    assertEquals(qrPhone.copy(username = "priya", appToken = "hubs_NEW"), id); assertTrue(id.canManage)
    assertEquals(2, server.requestCount)
  }

  @Test fun `a late 401 of the old session does not sign the new one out`() = runTest {
    var id = old; var out = false
    val flows = AccountFlows(OkHttpHub(url, { id.token }, { id.appToken }), { id.also { id = old.copy(appToken = "hubs_NEW") } }, FakeKeys(), { all }, { out = true })
    error(401)
    runCatching { flows.devices() }
    assertFalse(out)
  }

  // ---- joining ----

  private fun flows(id: Identity = old, keys: FakeKeys = FakeKeys(), caps: HubCapabilities = all, now: () -> Long = { 0 }) =
    AccountFlows(OkHttpHub(url, { id.token }, { id.appToken }), { id }, keys, { caps }, now = now)

  @Test fun `scanning a chat I am in keeps my key first and the scanned one for reading`() = runTest {
    val mine = Enc1Key.generate(); val scanned = Enc1Key.generate()
    val keys = FakeKeys().apply { map["c1"] = mine }
    json(200, """{"status":"already_member","channelId":"c1"}"""); ok()
    val r = flows(keys = keys).accept(QrLink.Join(url, "t", scanned.encoded, true))
    assertTrue(r.alreadyMember)
    assertEquals(listOf(mine.keyId, scanned.keyId), keys.history("c1").map { it.keyId })
  }

  @Test fun `approval and foreign servers make no chat`() = runTest {
    json(200, """{"status":"pending","channelId":"c1"}""")
    try { flows().accept(QrLink.Join(url, "t", null, false)); fail() } catch (e: ApprovalNeededException) { }
    try { flows().accept(QrLink.Join("https://elsewhere.example", "t", null, false)); fail() } catch (e: OtherServerException) { }
    assertEquals(1, server.requestCount)
  }

  @Test fun `a code is shown again until it is old, joined or asked fresh`() = runTest {
    var now = 0L
    repeat(4) { json(201, """{"token":"t$it"}""") }
    val f = flows(now = { now })
    val waiting = Chat("c1", "json", "Direct · priya #aaaa", true, direct = true, title = "priya")
    val first = f.inviteCode(waiting)
    assertEquals(first, f.inviteCode(waiting)); assertEquals(1, server.requestCount)
    assertNotEquals(first.qr, f.inviteCode(waiting, fresh = true).qr)
    f.inviteCode(waiting.copy(title = "sam")); assertEquals(3, server.requestCount) // someone joined: that invite is used up
    now = 7 * 24 * 3600_000L
    f.inviteCode(waiting.copy(title = "sam")); assertEquals(4, server.requestCount)
  }

  @Test fun `roles come from the account, or from the member list on a QR phone`() = runTest {
    json(200, """{"channels":[{"id":"c1","type":"json","name":"x","role":"owner"}]}""")
    assertEquals(ChatRole.OWNER, flows().role("c1"))
    json(200, """{"members":[{"accountId":"1","username":"sam","role":"owner"},{"accountId":"2","username":"priya","role":"readonly"}]}""")
    assertEquals(ChatRole.READ_ONLY, flows(qrPhone).role("c1"))
  }

  // ---- keys from my other phone ----

  private val key = Enc1Key.generate()
  private fun code(user: String? = "priya") = QrLink.Pair(url, "ABCD", mapOf("c1" to key.encoded, "c2" to "broken"), user)

  @Test fun `keys from my other phone, and its device is switched off again`() = runTest {
    json(200, """{"deviceName":"x","token":"hubt_TMP"}"""); json(200, """{"device":{"id":"d9","name":"x"}}"""); ok()
    assertEquals(setOf("c1"), flows().keysFromPhone(code(), ::device).keys)
    assertEquals(listOf("POST pair", "GET devices/me/channels", "POST devices/d9/disable"), paths())
  }

  @Test fun `without the account the new device signs itself off`() = runTest {
    json(200, """{"deviceName":"x","token":"hubt_TMP"}"""); ok()
    assertEquals(1, flows(qrPhone).keysFromPhone(code(), ::device).size)
    assertEquals(listOf("POST pair", "POST devices/me/sign-out"), paths())
  }

  @Test fun `a code of another account gives no keys`() = runTest {
    try { flows().keysFromPhone(code("mallory"), ::device); fail() } catch (e: DifferentAccountException) { }
    try { flows().keysFromPhone(code(null), ::device); fail() } catch (e: DifferentAccountException) { }
    try { flows(qrPhone, caps = HubCapabilities.CURRENT).keysFromPhone(code(), ::device); fail() } catch (e: NeedsAccountException) { }
    assertEquals(0, server.requestCount)
    // Claims my name, but the device is not my account's.
    json(200, """{"deviceName":"x","token":"hubt_TMP"}"""); json(200, """{"device":{"id":"d9","name":"x"}}"""); error(404); ok()
    try { flows().keysFromPhone(code(), ::device); fail() } catch (e: DifferentAccountException) { }
  }

  // ---- did the request leave the phone? ----

  @Test fun `a refused connection never left, a lost answer may have arrived`() = runTest {
    val dead = MockWebServer().also { it.start() }; val deadUrl = dead.url("/").toString(); dead.close()
    try { OkHttpHub(deadUrl, { "t" }).session(); fail() } catch (e: HubException.Network) { assertFalse(e.requestSent) }
    val hub = OkHttpHub(url, { "t" })
    repeat(3) { server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()) }
    try { hub.session(); fail() } catch (e: HubException.Network) { assertTrue(e.requestSent) }
  }
}
