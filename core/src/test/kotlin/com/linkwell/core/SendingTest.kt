package com.linkwell.core

import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.FileMeta
import com.linkwell.core.chat.Me
import com.linkwell.core.chat.SendState
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** What happens to a message when the connection is bad: never lost, never sent twice by itself, never stuck. */
@OptIn(ExperimentalCoroutinesApi::class)
class SendingTest {
  private val hub = FakeHub().apply { channels += ChannelDto("c1", "json", "Friends", encrypted = true) }
  private val key = Enc1Key.generate()
  private val caps = HubCapabilities(features = setOf("blobs"), blobMaxBytes = 4096)
  private var online = true
  private val neverLeft get() = HubException.Network(IOException("no route"), requestSent = false)
  private val unclear get() = HubException.Network(java.net.SocketTimeoutException("timeout"))
  /** The connection broke at once, like an idle one the server had closed. */
  private val dropped get() = HubException.Network(IOException("unexpected end of stream"))

  private inner class Phone(val deviceId: String, val name: String, scope: CoroutineScope, val store: FakeStore = FakeStore(), val media: FakeMedia = FakeMedia()) {
    val engine = ChatEngine(
      hub.device(deviceId), store, FakeKeys().apply { map["c1"] = key }, { Me(deviceId, name) }, { caps }, media, hub.transfer,
      fetchScope = scope, online = { online },
    )
    fun row(m: ChatMessage) = store.messages[m.localId]!!
  }

  private suspend fun TestScope.phone(id: String = "dA", store: FakeStore = FakeStore(), media: FakeMedia = FakeMedia()) =
    Phone(id, "alice", backgroundScope, store, media).also { it.engine.refreshChats(); it.engine.sync("c1") }

  private suspend fun bodies(scope: TestScope) = scope.phone("dB").store.visible("c1").map { it.body }

  @Test fun `offline messages wait and go out in order`() = runTest {
    val a = phone()
    online = false
    val one = a.engine.send("c1", "one"); val two = a.engine.send("c1", "two")
    assertTrue(one.queued && two.queued); assertEquals(SendState.SENDING, one.state)
    assertEquals(0, hub.published); assertEquals(setOf("c1"), a.engine.queuedChats.value)
    online = true
    a.engine.flushQueued()
    assertEquals(listOf("one", "two"), bodies(this))
    assertEquals(SendState.SENT, a.row(one).state); assertFalse(a.row(two).queued)
    assertTrue(a.engine.queuedChats.value.isEmpty())
  }

  @Test fun `a new message goes behind the waiting ones`() = runTest {
    val a = phone()
    online = false; a.engine.send("c1", "one"); online = true
    assertEquals(SendState.SENT, a.engine.send("c1", "two").state)
    assertEquals(listOf("one", "two"), bodies(this))
  }

  @Test fun `no connection queues, an unclear failure does not`() = runTest {
    val a = phone()
    hub.publishErrors += neverLeft
    assertTrue(a.engine.send("c1", "queued").queued)
    a.engine.flushQueued()
    hub.publishErrors += unclear
    try { a.engine.send("c1", "unclear"); fail() } catch (e: HubException.Network) { }
    val row = a.store.visible("c1").last()
    assertEquals(SendState.FAILED, row.state); assertFalse(row.queued)
    a.engine.flushQueued()
    assertEquals(listOf("queued"), bodies(this))
  }

  @Test fun `a message whose answer was lost is recognised by sync, not doubled`() = runTest {
    val a = phone()
    hub.publishErrors += unclear; hub.storedAnyway = true
    runCatching { a.engine.send("c1", "hello") }
    assertEquals(SendState.FAILED, a.store.visible("c1").single().state)
    a.engine.sync("c1")
    val row = a.store.visible("c1").single()
    assertEquals(SendState.SENT, row.state); assertNotNull(row.serverId)
  }

  @Test fun `retry looks first and does not send twice`() = runTest {
    val a = phone()
    hub.publishErrors += unclear; hub.storedAnyway = true
    runCatching { a.engine.send("c1", "hello") }
    assertEquals(SendState.SENT, a.engine.retry(a.store.visible("c1").single().localId)!!.state)
    assertEquals(1, hub.published)
    assertEquals(listOf("hello"), bodies(this))
  }

  @Test fun `retry sends when it did not arrive, and a double tap sends once`() = runTest {
    val a = phone()
    hub.publishErrors += unclear
    runCatching { a.engine.send("c1", "hello") }
    val id = a.store.visible("c1").single().localId
    val taps = listOf(async { a.engine.retry(id) }, async { a.engine.retry(id) }).map { it.await() }
    assertEquals(1, hub.published); assertTrue(taps.any { it?.state == SendState.SENT })
  }

  @Test fun `retry offline waits, and is still not doubled when the first one had arrived`() = runTest {
    val a = phone()
    hub.publishErrors += unclear; hub.storedAnyway = true
    runCatching { a.engine.send("c1", "hello") }
    online = false
    assertTrue(a.engine.retry(a.store.visible("c1").single().localId)!!.queued)
    online = true
    a.engine.flushQueued()
    assertEquals(1, hub.published)
    assertEquals(SendState.SENT, a.store.visible("c1").single().state)
  }

  @Test fun `after a kill nothing stays sending and the queue survives`() = runTest {
    val a = phone()
    online = false
    val waiting = a.engine.send("c1", "waiting")
    a.store.messages["x"] = waiting.copy(localId = "x", body = "was running", queued = false)
    online = true
    val b = Phone("dA", "alice", backgroundScope, a.store) // the next process
    b.engine.recover()
    assertEquals(SendState.FAILED, a.store.messages["x"]!!.state)
    assertTrue(b.row(waiting).queued); assertEquals(setOf("c1"), b.engine.queuedChats.value)
    b.engine.flushQueued()
    assertEquals(SendState.SENT, b.row(waiting).state)
    assertEquals(SendState.FAILED, a.store.messages["x"]!!.state) // only the user retries this one
  }

  @Test fun `a hub that does not answer keeps the whole queue`() = runTest {
    val a = phone()
    online = false; repeat(3) { a.engine.send("c1", "m$it") }; online = true
    hub.readErrors += HubException.Server(502, "waking")
    a.engine.flushQueued()
    assertEquals(3, a.store.visible("c1").count { it.queued })
    // Signed out: kept too, and reported.
    hub.publishErrors += HubException.Unauthorized("no")
    try { a.engine.flushQueued(); fail() } catch (e: HubException.Unauthorized) { }
    assertEquals(3, a.store.visible("c1").count { it.queued })
    a.engine.flushQueued()
    assertEquals(listOf("m0", "m1", "m2"), bodies(this))
  }

  @Test fun `a broken connection is looked into, and the message sent again only when it is missing`() = runTest {
    val a = phone()
    hub.publishErrors += dropped
    assertEquals(SendState.SENT, a.engine.send("c1", "lost").state)
    assertEquals(1, hub.published)
    hub.publishErrors += dropped; hub.storedAnyway = true
    assertEquals(SendState.SENT, a.engine.send("c1", "arrived").state)
    assertEquals(2, hub.published)
    // Not again and again.
    hub.storedAnyway = false; hub.publishErrors += listOf(dropped, dropped)
    assertTrue(runCatching { a.engine.send("c1", "bad line") }.isFailure)
    assertEquals(SendState.FAILED, a.store.visible("c1").last().state)
    assertEquals(listOf("lost", "arrived"), bodies(this))
  }

  @Test fun `a command is not repeated by itself`() = runTest {
    val a = phone(); hub.publishErrors += dropped
    val d = kotlinx.serialization.json.JsonObject(mapOf("cmd" to kotlinx.serialization.json.JsonPrimitive("lock")))
    assertTrue(runCatching { a.engine.sendControl("c1", "cmd", d) }.isFailure)
    assertEquals(0, hub.published)
  }

  @Test fun `an edit survives a broken connection`() = runTest {
    val a = phone(); val m = a.engine.send("c1", "helo")
    hub.publishErrors += dropped
    a.engine.edit(m, "hello")
    assertEquals("hello", a.row(m).body)
  }

  @Test fun `an answer from the hosting instead of the hub keeps the queue`() = runTest {
    val a = phone(); val down = HubException.Server(404, "no server", fromHub = false)
    online = false; repeat(2) { a.engine.send("c1", "m$it") }; online = true
    hub.readErrors += down; a.engine.flushQueued()
    hub.publishErrors += down; a.engine.flushQueued()
    assertEquals(2, a.store.visible("c1").count { it.queued })
    a.engine.flushQueued()
    assertEquals(listOf("m0", "m1"), bodies(this))
  }

  @Test fun `trouble in one chat does not hold up the others`() = runTest {
    hub.channels += ChannelDto("c2", "json", "Plain", encrypted = false)
    val a = phone(); a.engine.sync("c2")
    online = false; a.engine.send("c1", "one"); a.engine.send("c2", "two"); online = true
    hub.readErrors += IllegalStateException("odd")
    a.engine.flushQueued()
    assertEquals(1, hub.published); assertEquals(setOf("c1"), a.engine.queuedChats.value)
  }

  @Test fun `the first message of a chat waits when the hub cannot be asked where the chat stands`() = runTest {
    val a = Phone("dA", "alice", backgroundScope); a.engine.refreshChats()
    hub.readErrors += unclear
    assertTrue(a.engine.send("c1", "hi").queued); assertEquals(0, hub.published)
    a.engine.flushQueued()
    assertEquals(1, hub.published)
  }

  @Test fun `a file that waited too long is uploaded again`() = runTest {
    val a = phone(); val photo = ByteArray(900) { it.toByte() }
    suspend fun stuck(): String { // uploaded, but the message about it was not sent
      hub.publishErrors += unclear
      runCatching { a.engine.sendFile("c1", photo, FileMeta("image/jpeg", "p.jpg")) }
      return a.store.visible("c1").last().localId
    }
    val gone = stuck(); hub.goneBlobs += a.store.attachments[gone]!!.blobId
    a.engine.retry(gone); assertEquals("b2", a.store.attachments[gone]!!.blobId)
    val old = stuck(); hub.blobExpires = java.time.Instant.now().plusSeconds(86_400).toString()
    a.engine.retry(old); assertEquals("b4", a.store.attachments[old]!!.blobId)
    val fresh = stuck(); hub.blobExpires = java.time.Instant.now().plusSeconds(13 * 86_400).toString()
    a.engine.retry(fresh); assertEquals("b5", a.store.attachments[fresh]!!.blobId)
    val b = phone("dB")
    for (m in b.store.visible("c1")) assertArrayEquals(photo, b.media.files[b.engine.downloadAttachment(m.localId)!!.path])
  }

  @Test fun `a queued photo is sent once, with its file`() = runTest {
    val a = phone(); val photo = ByteArray(900) { it.toByte() }
    online = false
    val m = a.engine.sendFile("c1", photo, FileMeta("image/jpeg", "p.jpg"))
    assertTrue(m.queued); assertTrue(hub.objects.isEmpty())
    a.engine.recover() // must not turn a waiting file into a failed one
    assertEquals(AttState.UPLOADING, a.store.attachments[m.localId]!!.state)
    online = true
    a.engine.flushQueued()
    assertEquals(SendState.SENT, a.row(m).state); assertEquals(AttState.READY, a.store.attachments[m.localId]!!.state)
    val b = phone("dB"); val got = b.store.visible("c1").single()
    assertArrayEquals(photo, b.media.files[b.engine.downloadAttachment(got.localId)!!.path])
  }

  @Test fun `commands are never queued`() = runTest {
    val a = phone()
    online = false
    hub.publishErrors += neverLeft
    val d = kotlinx.serialization.json.JsonObject(mapOf("cmd" to kotlinx.serialization.json.JsonPrimitive("lock")))
    assertTrue(runCatching { a.engine.sendControl("c1", "cmd", d) }.isFailure)
    assertEquals(SendState.FAILED, a.store.visible("c1").single().state)
    assertTrue(a.engine.queuedChats.value.isEmpty())
  }

  @Test fun `a waiting message that is deleted is not sent`() = runTest {
    val a = phone()
    online = false; val m = a.engine.send("c1", "oops"); online = true
    a.engine.deleteWithUndo(m.localId)
    a.engine.flushQueued()
    assertEquals(0, hub.published)
    assertTrue(a.engine.undoDelete(m.localId))
    a.engine.flushQueued()
    assertEquals(1, hub.published)
  }

  // ---- delete for me ----

  @Test fun `delete with undo hides at once, keeps the file, and can be undone`() = runTest {
    val a = phone(); val m = a.engine.sendFile("c1", ByteArray(50) { 1 }, FileMeta("image/jpeg", "p.jpg"), "sunset")
    a.engine.deleteWithUndo(m.localId, 5_000)
    assertTrue(a.store.visible("c1").isEmpty()); assertEquals(1, a.media.files.size)
    advanceTimeBy(3_000)
    assertTrue(a.engine.undoDelete(m.localId))
    advanceTimeBy(10_000); runCurrent()
    assertEquals("sunset", a.store.visible("c1").single().body); assertEquals(1, a.media.files.size)
  }

  @Test fun `after the window text and file are gone and sync cannot bring them back`() = runTest {
    val a = phone(); val m = a.engine.sendFile("c1", ByteArray(50) { 1 }, FileMeta("image/jpeg", "p.jpg"), "sunset")
    a.engine.deleteWithUndo(m.localId, 5_000)
    advanceTimeBy(5_001); runCurrent()
    assertFalse(a.engine.undoDelete(m.localId))
    assertTrue(a.media.files.isEmpty()); assertTrue(a.store.attachments.isEmpty()); assertTrue(a.store.ops.isEmpty())
    assertNull(a.row(m).body)
    a.store.chats["c1"] = a.store.chats["c1"]!!.copy(syncCursor = "0") // everything is fetched again
    a.engine.sync("c1")
    assertTrue(a.store.visible("c1").isEmpty())
  }

  @Test fun `a kill inside the window finishes the delete at the next start`() = runTest {
    val a = phone(); val m = a.engine.sendFile("c1", ByteArray(50) { 1 }, FileMeta("image/jpeg", "p.jpg"))
    a.engine.deleteWithUndo(m.localId, 60_000)
    val next = Phone("dA", "alice", backgroundScope, a.store, a.media)
    next.engine.recover()
    assertTrue(a.media.files.isEmpty()); assertTrue(a.store.ops.isEmpty()); assertTrue(a.store.visible("c1").isEmpty())
  }

  @Test fun `an edit that arrives later does not refill a deleted message`() = runTest {
    val a = phone(); val b = phone("dB")
    val sent = b.engine.send("c1", "secret")
    a.engine.sync("c1")
    a.engine.deleteForMe(a.store.visible("c1").single())
    b.engine.edit(sent, "secret 2")
    a.engine.sync("c1")
    assertTrue(a.store.messages.values.none { it.body?.contains("secret") == true })
  }
}
