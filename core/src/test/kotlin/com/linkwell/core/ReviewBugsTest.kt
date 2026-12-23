package com.linkwell.core

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.Identity
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.FileMeta
import com.linkwell.core.chat.Me
import com.linkwell.core.chat.SendState
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.FileTransfer
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.protocol.ChannelFormat
import com.linkwell.core.protocol.Envelope
import com.linkwell.core.protocol.PayloadCodec
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bugs found in the review of 2026-12-23. Each test failed before its fix. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReviewBugsTest {
  private val hub = FakeHub().apply { channels += ChannelDto("c1", "json", "Friends", encrypted = true) }
  private val key = Enc1Key.generate()
  private val caps = HubCapabilities(features = setOf("blobs"), blobMaxBytes = 4096)
  private val lostAnswer get() = HubException.Network(IOException("timeout"))

  private fun TestScope.engine(id: String, store: FakeStore, media: FakeMedia = FakeMedia(), transfer: FileTransfer = hub.transfer) = ChatEngine(
    hub.device(id), store, FakeKeys().apply { map["c1"] = key }, { Me(id, id) }, { caps }, media, transfer, fetchScope = backgroundScope,
  )

  /** A new chat is not in the change feed until it has a message, so its first send happens with syncCursor == null. */
  @Test fun `retrying the first message of a new chat does not send it twice`() = runTest {
    val store = FakeStore(); val a = engine("dA", store)
    a.refreshChats()
    hub.publishErrors += lostAnswer; hub.storedAnyway = true
    runCatching { a.send("c1", "hello") }
    a.catchUp()
    val shown = store.visible("c1").size
    store.visible("c1").firstOrNull { it.state == SendState.FAILED }?.let { a.retry(it.localId) }
    assertEquals("rows shown to sent copies", 1 to 1, shown to hub.published)
  }

  /** Two people send at the same moment: the lower cursor may commit after the higher one was already read. */
  @Test fun `a message committed behind the chat's own cursor is still fetched`() = runTest {
    val store = FakeStore(); val a = engine("dA", store)
    a.refreshChats()
    fun text(t: String) = PayloadCodec.encode(Envelope(kind = Envelope.Kind.MESSAGE, body = t), ChannelFormat("json", true), key)
    hub.inject("c1", 200, text("first")); a.catchUp()
    hub.inject("c1", 202, text("later number")); a.catchUp()
    hub.inject("c1", 201, text("late commit")); a.catchUp()
    assertEquals(3, store.visible("c1").size)
  }

  @Test fun `a photo deleted while it downloads does not stay on the phone`() = runTest {
    val sender = engine("dA", FakeStore()); sender.refreshChats(); sender.sync("c1")
    sender.sendFile("c1", ByteArray(50) { 1 }, FileMeta("image/jpeg", "p.jpg"))
    val started = CompletableDeferred<Unit>(); val go = CompletableDeferred<Unit>()
    val slow = object : FileTransfer by hub.transfer {
      override suspend fun download(url: String): ByteArray { started.complete(Unit); go.await(); return hub.transfer.download(url) }
    }
    val store = FakeStore(); val media = FakeMedia(); val b = engine("dB", store, media, slow)
    b.refreshChats(); b.sync("c1")
    val m = store.visible("c1").single()
    val download = async { b.downloadAttachment(m.localId) }
    started.await()
    b.deleteForMe(m)
    go.complete(Unit); download.await()
    assertTrue(media.files.isEmpty()); assertTrue(store.attachments.isEmpty())
  }

  @Test fun `a not sent message that did arrive does not come back after deleting it`() = runTest {
    val store = FakeStore(); val a = engine("dA", store)
    a.refreshChats(); a.sync("c1")
    hub.publishErrors += lostAnswer; hub.storedAnyway = true
    runCatching { a.send("c1", "oops") }
    a.deleteForMe(store.visible("c1").single())
    a.catchUp()
    assertTrue(store.visible("c1").isEmpty())
  }

  @Test fun `a deleted message is recognised without keeping its text`() = runTest {
    val store = FakeStore(); val a = engine("dA", store)
    a.refreshChats(); a.sync("c1")
    hub.publishErrors += HubException.Network(java.net.SocketTimeoutException()); hub.storedAnyway = true
    runCatching { a.send("c1", "oops") }
    val m = store.visible("c1").single(); assertEquals(SendState.FAILED, m.state)
    a.deleteForMe(m)
    assertFalse(store.messages.values.single().toString().contains("oops"))
    a.catchUp(); a.catchUp()
    assertTrue(store.visible("c1").isEmpty()); assertEquals("m101", store.messages.values.single().serverId)
  }

  @Test fun `an error page of the hosting is not an answer of the hub`() = runTest {
    MockWebServer().use { server ->
      server.start()
      val h = OkHttpHub(server.url("/").toString(), { "t" })
      suspend fun error(code: Int, body: String): Throwable? {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
        return runCatching { h.capabilities() }.exceptionOrNull()
      }
      for (code in listOf(401, 403, 404)) assertEquals(false, (error(code, "Not Found") as HubException.Server).fromHub)
      assertTrue(error(404, """{"error":{"code":"not_found","message":"Route not found."}}""") is HubException.NotFound)
      assertTrue(error(200, "<html>Welcome to our Wi-Fi</html>") is HubException.Server)
      server.enqueue(MockResponse.Builder().code(404).body("<Error><Code>NoSuchKey</Code></Error>").build())
      assertTrue(runCatching { h.download(server.url("/file").toString()) }.exceptionOrNull() is HubException.NotFound)
    }
  }

  private fun MockWebServer.json(code: Int, body: String) = enqueue(MockResponse.Builder().code(code).body(body).build())
  private fun MockWebServer.names(keyId: String) =
    json(200, """{"device":{"id":"d1","name":"Phone"},"channels":[{"id":"c1","type":"json","name":"Friends","encrypted":true,"keyId":"$keyId"}]}""")

  private fun withOwner(keyId: Boolean = true, block: suspend TestScope.(MockWebServer, AccountFlows, FakeKeys) -> Unit) = runTest {
    MockWebServer().use { server ->
      server.start()
      val url = server.url("/").toString().trimEnd('/')
      val id = Identity(url, "d1", "Phone", "hubt_T", "priya", password = null, appToken = "hubs_T")
      val keys = FakeKeys().apply { map["c1"] = key }
      block(server, AccountFlows(OkHttpHub(url, { id.token }, { id.appToken }), { id }, keys, { HubCapabilities(features = if (keyId) setOf("key-id") else emptySet()) }), keys)
    }
  }

  @Test fun `a new key counts once the hub knows it`() = withOwner { server, flows, keys ->
    server.json(200, "{}")
    flows.makeNewKey("c1")
    val now = keys.key("c1")!!
    assertEquals("""{"keyId":"${now.keyId}"}""", server.takeRequest().body!!.utf8())
    assertFalse(now.keyId == key.keyId); assertTrue(keys.history("c1").any { it.keyId == key.keyId }); assertTrue(keys.pending.isEmpty())
  }

  @Test fun `a refused new key leaves the old one in force and nothing pending`() = withOwner { server, flows, keys ->
    server.json(404, """{"error":{"code":"not_found","message":"Channel not found."}}""")
    assertTrue(runCatching { flows.makeNewKey("c1") }.exceptionOrNull() is com.linkwell.core.account.NeedsAccountException)
    assertEquals(key.keyId, keys.key("c1")!!.keyId); assertTrue(keys.pending.isEmpty())
  }

  @Test fun `a new key whose answer is lost is settled by what the hub names`() = withOwner { server, flows, keys ->
    // The hub cannot be asked either: the old key stays, the new one waits.
    repeat(2) { server.json(502, "") }
    assertTrue(runCatching { flows.makeNewKey("c1") }.isFailure)
    assertEquals(key.keyId, keys.key("c1")!!.keyId)
    val waiting = keys.pending["c1"]!!
    // Trying again does not make a third key. This time the request arrived, only its answer did not.
    server.json(502, ""); server.names(waiting)
    flows.makeNewKey("c1")
    assertEquals(waiting, keys.key("c1")!!.keyId); assertTrue(keys.pending.isEmpty()); assertEquals(2, keys.history("c1").size)
  }

  @Test fun `after a kill the next sync decides which key is current`() = withOwner { server, flows, keys ->
    repeat(2) { server.json(502, "") }
    runCatching { flows.makeNewKey("c1") }
    val made = keys.pending["c1"]!!
    val engine = ChatEngine(hub.device("dA"), FakeStore(), keys, { Me("dA", "priya") }, caps) // the next process
    hub.channels[0] = hub.channels[0].copy(keyId = key.keyId); engine.refreshChats()
    assertEquals(key.keyId, keys.key("c1")!!.keyId)
    hub.channels[0] = hub.channels[0].copy(keyId = made); engine.refreshChats()
    assertEquals(made, keys.key("c1")!!.keyId); assertTrue(keys.pending.isEmpty())
  }

  @Test fun `without key ids a new key needs no hub`() = withOwner(keyId = false) { server, flows, keys ->
    flows.makeNewKey("c1")
    assertFalse(keys.key("c1")!!.keyId == key.keyId); assertEquals(0, server.requestCount)
  }

  @Test fun `the HTTP client does not repeat a message by itself`() = runTest {
    MockWebServer().use { server ->
      server.start()
      val ok = MockResponse.Builder().code(201).body("""{"id":"m","channelId":"c1","senderDeviceId":"d","type":"t","payload":{},"createdAt":"2026-12-17T00:00:00Z","cursor":"1"}""").build()
      server.enqueue(ok) // leaves an open connection in the pool
      server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())
      repeat(2) { server.enqueue(ok) }
      val h = OkHttpHub(server.url("/").toString(), { "t" })
      val hi = PayloadCodec.encode(Envelope(kind = "msg", body = "hi"), ChannelFormat("json", false), null)
      h.publish("c1", hi, null)
      runCatching { h.publish("c1", hi, null) }
      assertEquals("complete requests that reached the server", 2, server.requestCount)
    }
  }

  /** AppContainer keeps one OkHttpHub per session, and it remembers the token of its own appLogin. */
  @Test fun `after an upgrade and signing in again the new app token is used`() = runTest {
    MockWebServer().use { server ->
      server.start()
      val url = server.url("/").toString().trimEnd('/')
      var id = Identity(url, "d1", "Phone", "hubt_T", "priya", password = "pw"); var out = false
      val h = OkHttpHub(url, { id.token }, { id.appToken })
      val flows = AccountFlows(h, { id }, FakeKeys(), { HubCapabilities(features = setOf("app-sessions")) }, { out = true })
      server.enqueue(MockResponse.Builder().code(200).body("""{"account":{"id":"a","username":"priya","role":"user"},"token":"hubs_OLD","session":{"id":"s"}}""").build())
      id = flows.upgradeToAppToken()!!
      id = id.copy(token = "hubt_NEW", appToken = "hubs_NEW") // what signInAgain saves
      server.enqueue(MockResponse.Builder().code(200).body("""{"devices":[]}""").build())
      flows.devices()
      server.takeRequest()
      assertEquals("Bearer hubs_NEW", server.takeRequest().headers["Authorization"])
      assertFalse(out)
    }
  }
}
