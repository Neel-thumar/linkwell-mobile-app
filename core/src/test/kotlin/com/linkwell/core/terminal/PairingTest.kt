package com.linkwell.core.terminal

import com.linkwell.core.FakeKeys
import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.Identity
import com.linkwell.core.account.OtherServerException
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.links.QrLink
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pairing with a computer (linkwell-terminal/PROTOCOL.md): its code, what it gets, and what stays when something fails. */
class PairingTest {
  private val server = MockWebServer()
  private val url get() = server.url("/").toString().trimEnd('/')
  private val secret = ByteArray(32) { it.toByte() }
  private val s = b64(secret)
  private val h = b64(ByteArray(32) { 7 })
  private val key = object : PhoneKey {
    override val public = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public as ECPublicKey
    override fun sign(data: ByteArray) = data
  }

  @Before fun setUp() = server.start()
  @After fun tearDown() = server.close()

  private fun b64(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
  private fun link(origin: String = url, extra: String = "") = QrLink.parse("$origin/terminal/pair#v=1&l=L1&s=$s&h=$h&n=neel%27s+laptop$extra") as QrLink.Computer
  private fun flows() = Identity(url, "d1", "Phone", "hubt", "priya", password = null, appToken = "hubs_1").let { id ->
    AccountFlows(OkHttpHub(url, { id.token }, { id.appToken }), { id }, FakeKeys(), { HubCapabilities(features = setOf("app-sessions", "terminal")) })
  }
  private fun json(code: Int, body: String) { server.enqueue(MockResponse.Builder().code(code).body(body).build()) }
  private fun ok() { server.enqueue(MockResponse.Builder().code(204).build()) }

  @Test fun `the code of a computer`() {
    val l = link("https://hub.example", "&d=dev-9")
    assertEquals("https://hub.example", l.server); assertEquals("L1", l.linkId); assertEquals("neel's laptop", l.name); assertEquals("dev-9", l.deviceId)
    assertArrayEquals(secret, l.secret)
    assertEquals("SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(ByteArray(32) { 7 }), l.fingerprint)
    assertFalse(s in l.toString() || "L1" in l.toString())
    assertNull(link("https://hub.example").deviceId)
    fun bad(fragment: String) = assertNull(fragment, QrLink.parse("https://hub.example/terminal/pair#$fragment"))
    bad("v=2&l=L1&s=$s&h=$h"); bad("l=L1&s=$s&h=$h"); bad("v=1&s=$s&h=$h"); bad("v=1&l=../x&s=$s&h=$h"); bad("v=1&l=L1&h=$h"); bad("v=1&l=L1&s=$s")
    bad("v=1&l=L1&s=${s.dropLast(4)}&h=$h"); bad("v=1&l=L1&s=$s&h=AAAA"); bad("v=1&l=L1&s=$s&h=$h&d=a/b")
  }

  @Test fun `only the secret opens what the computer gets`() {
    val p = Pairing.Payload("ABCD-EFGH", "d7", key.sshLine(), "Priya's phone")
    val sealed = Pairing.seal(secret, p)
    assertEquals(p, Pairing.open(secret, sealed))
    assertTrue(sealed != Pairing.seal(secret, p))
    assertTrue(runCatching { Pairing.open(ByteArray(32), sealed) }.isFailure)
  }

  @Test fun `the wake line is the same on both sides`() {
    val c = Pairing.computer(link("https://hub.example"), "dev", "https://hub.example/")
    assertEquals("https://ntfy.sh/lw-52d94455835ab0f5a6324e6e7d740c39149f8e9d", c.wakeUrl)
    assertEquals("GIzdJvuR8HF_CGNiklc0fE6kW2Mmols7WyTgLjIsZx8", c.wakeKey)
    assertEquals("1700000000000._XEcjOWwuhFJQJaDtq1fdSZ6q6Yxpbqtg8KRUtlSxCQ", wakeMessage("k".toByteArray(), 1_700_000_000_000))
    assertEquals(Computer("https://hub.example/api/v1/terminal/connect/dev", "tok", c.fingerprint), c.at("tok"))
  }

  @Test fun `a new computer gets a device, a code and this phone's key`() = runTest {
    json(201, """{"id":"d7","name":"neel's laptop"}"""); json(201, """{"code":"ABCD-EFGH","expiresAt":"2026-12-25T10:00:00Z"}"""); ok()
    val c = flows().connectComputer(link(), key, "My phone")
    assertEquals("d7", c.id); assertEquals("neel's laptop", c.name); assertEquals(url, c.server)
    assertEquals("/api/v1/devices", server.takeRequest().url.encodedPath)
    server.takeRequest().let { assertEquals("/api/v1/devices/d7/pairing-code", it.url.encodedPath); assertTrue("\"terminal:host\"" in it.body!!.utf8()) }
    server.takeRequest().let {
      assertEquals("PUT /api/v1/terminal/links/L1", it.method + " " + it.url.encodedPath); assertEquals("Bearer hubt", it.headers["Authorization"])
      val sealed = Regex("\"payload\":\"([^\"]+)\"").find(it.body!!.utf8())!!.groupValues[1]
      assertEquals(Pairing.Payload("ABCD-EFGH", "d7", key.sshLine(), "My phone"), Pairing.open(secret, sealed))
    }
  }

  @Test fun `a computer with a device gets only the key`() = runTest {
    ok()
    assertEquals("dev-9", flows().connectComputer(link(extra = "&d=dev-9"), key, "Second phone").id)
    assertEquals(1, server.requestCount)
    val body = server.takeRequest().body!!.utf8()
    assertEquals(Pairing.Payload(null, null, key.sshLine(), "Second phone"), Pairing.open(secret, Regex("\"payload\":\"([^\"]+)\"").find(body)!!.groupValues[1]))
  }

  @Test fun `a code that ran out leaves no device behind`() = runTest {
    json(201, """{"id":"d7","name":"x"}"""); json(201, """{"code":"ABCD-EFGH","expiresAt":"2026-12-25T10:00:00Z"}""")
    json(404, """{"error":{"code":"not_found","message":"no"}}"""); json(200, """{"id":"d7","name":"x"}""")
    assertTrue(runCatching { flows().connectComputer(link(), key, "P") }.exceptionOrNull() is HubException.NotFound)
    assertEquals("/api/v1/devices/d7/disable", List(server.requestCount) { server.takeRequest().url.encodedPath }.last())
  }

  @Test fun `a computer of another hub is refused before anything is made`() = runTest {
    assertTrue(runCatching { flows().connectComputer(link("https://other.example"), key, "P") }.exceptionOrNull() is OtherServerException)
    assertEquals(0, server.requestCount)
  }

  @Test fun `waking says whether the service took it`() = runBlocking {
    val c = Pairing.computer(link(), "d", url).copy(wakeUrl = "$url/lw-x")
    ok(); assertTrue(wake(OkHttpClient(), c, 5))
    assertTrue(server.takeRequest().body!!.utf8().startsWith("5."))
    json(429, ""); assertFalse(wake(OkHttpClient(), c))
    assertFalse(wake(OkHttpClient(), c.copy(wakeUrl = "http://127.0.0.1:1/x")))
  }
}
