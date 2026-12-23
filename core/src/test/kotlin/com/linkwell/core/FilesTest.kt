package com.linkwell.core

import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.FileMeta
import com.linkwell.core.chat.Me
import com.linkwell.core.chat.SendState
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.crypto.FileCrypto
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.HubCapabilities
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesTest {
  private val hub = FakeHub().apply {
    channels += ChannelDto("c1", "json", "Friends", encrypted = true)
    channels += ChannelDto("open", "json", "Open", encrypted = false)
  }
  private val key = Enc1Key.generate()
  private val caps = HubCapabilities(features = setOf("blobs"), blobMaxBytes = 4096)

  private inner class Phone(val deviceId: String, val name: String) {
    val store = FakeStore()
    val media = FakeMedia()
    val engine = ChatEngine(hub.device(deviceId), store, FakeKeys().apply { map["c1"] = key }, { Me(deviceId, name) }, { caps }, media, hub.transfer)
  }

  private val photo = ByteArray(1500) { (it * 7).toByte() }
  private val meta = FileMeta("image/jpeg", "beach.jpg", 800, 600, thumb = "dGh1bWI")

  @Test fun `file crypto round trip, tamper and wrong key`() {
    val e = FileCrypto.encrypt(photo)
    assertEquals(photo.size + FileCrypto.OVERHEAD, e.bytes.size)
    assertArrayEquals(photo, FileCrypto.decrypt(e.bytes, e.key))
    assertNull(FileCrypto.decrypt(e.bytes.copyOf().also { it[20] = (it[20] + 1).toByte() }, e.key))
    assertNull(FileCrypto.decrypt(e.bytes, FileCrypto.newKey()))
  }

  @Test fun `a photo goes encrypted through the relay and opens on the other phone`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1") }
    val sent = alice.engine.sendFile("c1", photo, meta, caption = "sunset")
    assertEquals(SendState.SENT, sent.state)
    assertEquals(AttState.READY, alice.store.attachments[sent.localId]!!.state)
    // The store only ever saw ciphertext.
    val stored = hub.objects.values.single()
    assertFalse(stored.contentEquals(photo))
    bob.engine.sync("c1")
    val got = bob.store.visible("c1").single()
    assertEquals(Content.MEDIA, got.content); assertEquals("sunset", got.body)
    val remote = bob.store.attachments[got.localId]!!
    assertEquals(AttState.REMOTE, remote.state); assertEquals("beach.jpg", remote.name); assertEquals(800, remote.width); assertEquals("dGh1bWI", remote.thumb)
    val done = bob.engine.downloadAttachment(got.localId)!!
    assertEquals(AttState.READY, done.state)
    assertArrayEquals(photo, bob.media.files[done.path])
    assertEquals("", done.key) // not kept once the file is here
    assertEquals(listOf("b1" to "dB"), hub.acks)
    // Alice's own copy is not duplicated by sync.
    alice.engine.sync("c1")
    assertEquals(1, alice.store.visible("c1").size)
  }

  @Test fun `a damaged download fails, a gone file is expired`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1") }
    alice.engine.sendFile("c1", photo, meta)
    alice.engine.sendFile("c1", photo, meta)
    bob.engine.sync("c1")
    val (first, second) = bob.store.visible("c1")
    hub.objects["fake://store/b1"] = hub.objects["fake://store/b1"]!!.copyOf().also { it[30] = (it[30] + 1).toByte() }
    assertEquals(AttState.FAILED, bob.engine.downloadAttachment(first.localId)!!.state)
    hub.goneBlobs += "b2"
    assertEquals(AttState.EXPIRED, bob.engine.downloadAttachment(second.localId)!!.state)
    assertTrue(hub.acks.isEmpty())
  }

  @Test fun `failed upload can be retried and is published once`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1") }
    hub.failUploads = 1
    assertTrue(runCatching { alice.engine.sendFile("c1", photo, meta) }.isFailure)
    val local = alice.store.visible("c1").single()
    assertEquals(SendState.FAILED, local.state)
    assertEquals(AttState.FAILED, alice.store.attachments[local.localId]!!.state)
    assertEquals(SendState.SENT, alice.engine.retry(local.localId)!!.state)
    bob.engine.sync("c1")
    assertEquals(1, bob.store.visible("c1").size)
  }

  @Test fun `files need an encrypted chat and must fit`() = runTest {
    val alice = Phone("dA", "alice")
    alice.engine.refreshChats()
    assertTrue(runCatching { alice.engine.sendFile("open", photo, meta) }.isFailure)
    assertTrue(runCatching { alice.engine.sendFile("c1", ByteArray(5000), meta) }.isFailure)
    assertTrue(alice.store.visible("c1").isEmpty())
  }

  @Test fun `delete for everyone removes the file on the other phone`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1") }
    val sent = alice.engine.sendFile("c1", photo, meta)
    bob.engine.sync("c1")
    val got = bob.store.visible("c1").single()
    bob.engine.downloadAttachment(got.localId)
    assertEquals(1, bob.media.files.size)
    alice.engine.deleteForEveryone(sent)
    bob.engine.sync("c1")
    assertTrue(bob.store.visible("c1").single().deleted)
    assertTrue(bob.media.files.isEmpty())
    assertNull(bob.store.attachments[got.localId])
  }

  // ---- progress and cancel ----

  @Test fun `an upload shows its progress`() = runTest {
    val alice = Phone("dA", "alice"); alice.engine.refreshChats(); alice.engine.sync("c1")
    val seen = mutableListOf<Float>()
    hub.onUpload = { size, tell ->
      for (part in listOf(4, 2, 1)) { tell((size / part).toLong()); seen += alice.engine.uploads.value.values.single() }
    }
    val sent = alice.engine.sendFile("c1", photo, meta)
    assertEquals(SendState.SENT, sent.state)
    assertEquals(listOf(.25f, .5f, 1f), seen.map { Math.round(it * 20) / 20f }); assertTrue(alice.engine.uploads.value.isEmpty())
  }

  @Test fun `cancelling an upload leaves nothing on either phone`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1") }
    val started = CompletableDeferred<Unit>()
    hub.onUpload = { _, _ -> started.complete(Unit); awaitCancellation() }
    val sending = async { alice.engine.sendFile("c1", photo, meta) }
    started.await()
    assertTrue(alice.engine.cancelUpload(alice.store.visible("c1").single().localId))
    sending.await() // no error to show
    assertTrue(alice.store.messages.isEmpty()); assertTrue(alice.store.attachments.isEmpty()); assertTrue(alice.media.files.isEmpty())
    assertTrue(alice.engine.uploads.value.isEmpty()); assertTrue(hub.messages.isEmpty())
    hub.onUpload = null
    assertEquals(SendState.SENT, alice.engine.sendFile("c1", photo, meta).state) // the chat is not blocked
    bob.engine.sync("c1"); assertEquals(1, bob.store.visible("c1").size)
  }

  @Test fun `a message that is being announced can no longer be cancelled`() = runTest {
    val alice = Phone("dA", "alice"); alice.engine.refreshChats(); alice.engine.sync("c1")
    val started = CompletableDeferred<Unit>(); val go = CompletableDeferred<Unit>()
    hub.onPublish = { started.complete(Unit); go.await() }
    val sending = async { alice.engine.sendFile("c1", photo, meta) }
    started.await()
    val cancelled = async { alice.engine.cancelUpload(alice.store.visible("c1").single().localId) }
    go.complete(Unit)
    assertFalse(cancelled.await()); assertEquals(SendState.SENT, sending.await().state)
    assertEquals(1, alice.media.files.size); assertFalse(alice.engine.cancelUpload(alice.store.visible("c1").single().localId))
  }

  @Test fun `a file waiting for the connection can be cancelled`() = runTest {
    var online = false
    val store = FakeStore(); val media = FakeMedia()
    val engine = ChatEngine(hub.device("dA"), store, FakeKeys().apply { map["c1"] = key }, { Me("dA", "alice") }, { caps }, media, hub.transfer, online = { online })
    engine.refreshChats()
    val waiting = engine.sendFile("c1", photo, meta)
    assertTrue(waiting.queued); assertTrue(engine.cancelUpload(waiting.localId))
    online = true; engine.flushQueued()
    assertTrue(store.messages.isEmpty()); assertTrue(media.files.isEmpty()); assertTrue(hub.messages.isEmpty())
  }

  // ---- several files, and a kill in between ----

  @Test fun `files are announced in the order they were picked, whichever upload ends first`() = runTest {
    val alice = Phone("dA", "alice"); alice.engine.refreshChats(); alice.engine.sync("c1")
    val slow = CompletableDeferred<Unit>(); var uploads = 0; var ended = 0
    hub.onUpload = { size, _ -> uploads++; if (size > 1200) slow.await(); ended++ }
    val first = launch { alice.engine.sendFile("c1", photo, meta, "one") }
    while (uploads < 1) delay(5)
    val second = launch { alice.engine.sendFile("c1", ByteArray(700) { 2 }, meta, "two", after = first) }
    while (ended < 1) delay(5) // the second is up already, but waits for its turn
    assertTrue(hub.messages.isEmpty())
    slow.complete(Unit); first.join(); second.join()
    val bob = Phone("dB", "bob"); bob.engine.refreshChats(); bob.engine.sync("c1")
    assertEquals(listOf("one", "two"), bob.store.visible("c1").map { it.body })
  }

  @Test fun `picked files that must wait for the connection do not wait for each other`() = runTest {
    var online = false
    val store = FakeStore()
    val engine = ChatEngine(hub.device("dA"), store, FakeKeys().apply { map["c1"] = key }, { Me("dA", "alice") }, { caps }, FakeMedia(), hub.transfer, online = { online })
    engine.refreshChats()
    val first = launch(start = CoroutineStart.UNDISPATCHED) { engine.sendFile("c1", photo, meta, "one") }
    Thread.sleep(3) // the time decides the order, in milliseconds
    val second = launch(start = CoroutineStart.UNDISPATCHED) { engine.sendFile("c1", photo, meta, "two", after = first) }
    first.join(); second.join(); online = true
    val third = launch { engine.sendFile("c1", photo, meta, "three", after = second) }
    engine.flushQueued(); third.join(); engine.flushQueued()
    assertEquals(listOf("one", "two", "three"), store.visible("c1").sortedBy { it.cursor }.map { it.body })
    assertEquals(3, hub.published)
  }

  @Test fun `a file whose upload was cut off by a kill goes out by itself, once`() = runTest {
    val alice = Phone("dA", "alice"); alice.engine.refreshChats(); alice.engine.sync("c1")
    val started = CompletableDeferred<Unit>()
    hub.onUpload = { _, _ -> started.complete(Unit); awaitCancellation() }
    val sending = launch { runCatching { alice.engine.sendFile("c1", photo, meta) } }
    started.await()
    val again = ChatEngine(hub.device("dA"), alice.store, FakeKeys().apply { map["c1"] = key }, { Me("dA", "alice") }, { caps }, alice.media, hub.transfer)
    hub.onUpload = null
    again.recover()
    assertTrue(alice.store.visible("c1").single().queued)
    again.flushQueued()
    assertEquals(SendState.SENT, alice.store.visible("c1").single().state); assertEquals(1, hub.published)
    sending.cancel()
  }

  @Test fun `files that were up and waited for their turn at a kill go out by themselves, in order`() = runTest {
    val alice = Phone("dA", "alice"); alice.engine.refreshChats(); alice.engine.sync("c1")
    var ended = 0
    hub.onUpload = { size, _ -> if (size > 1200) awaitCancellation(); ended++ }
    val first = launch { runCatching { alice.engine.sendFile("c1", photo, meta, "one") } }
    delay(50)
    val second = launch { runCatching { alice.engine.sendFile("c1", ByteArray(700) { 2 }, meta, "two", after = first) } }
    while (ended < 1) delay(5)
    delay(50)
    val again = ChatEngine(hub.device("dA"), alice.store, FakeKeys().apply { map["c1"] = key }, { Me("dA", "alice") }, { caps }, alice.media, hub.transfer)
    hub.onUpload = null
    again.recover(); again.flushQueued()
    assertTrue(alice.store.visible("c1").all { it.state == SendState.SENT })
    assertEquals(listOf("one", "two"), alice.store.visible("c1").sortedBy { it.cursor }.map { it.body }); assertEquals(2, hub.published)
    first.cancel(); second.cancel()
  }
}
