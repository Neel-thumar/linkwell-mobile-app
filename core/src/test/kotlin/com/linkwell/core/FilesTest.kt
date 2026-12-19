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
}
