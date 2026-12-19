package com.linkwell.core

import com.linkwell.core.chat.ChangeCheck
import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.Me
import com.linkwell.core.chat.SendState
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.MemberDto
import com.linkwell.core.hub.PeerDto
import com.linkwell.core.protocol.ChannelFormat
import com.linkwell.core.protocol.Envelope
import com.linkwell.core.protocol.PayloadCodec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatEngineTest {
  private val hub = FakeHub().apply { channels += ChannelDto("c1", "json", "Friends", encrypted = true) }
  private val key = Enc1Key.generate()

  private inner class Phone(val deviceId: String, val name: String, pageSize: Int = 100) {
    val store = FakeStore()
    val keys = FakeKeys().apply { map["c1"] = key }
    val engine = ChatEngine(hub.device(deviceId), store, keys, { Me(deviceId, name) }, HubCapabilities(pageSize = pageSize))
  }

  @Test fun `messages flow between two phones, encrypted`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    alice.engine.refreshChats(); bob.engine.refreshChats()
    alice.engine.sync("c1"); bob.engine.sync("c1")
    val sent = alice.engine.send("c1", "hi bob")
    assertEquals(SendState.SENT, sent.state)
    assertEquals(1, bob.engine.sync("c1"))
    val got = bob.store.visible("c1").single()
    assertEquals("hi bob", got.body); assertEquals("alice", got.senderName); assertFalse(got.mine)
    // Alice's own message comes back from sync and is not duplicated.
    alice.engine.sync("c1")
    assertEquals(1, alice.store.visible("c1").size)
  }

  @Test fun `edit and delete only count from the sending device`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1") }
    alice.engine.send("c1", "original")
    bob.engine.sync("c1")
    val onBob = bob.store.visible("c1").single()
    // Bob tries to edit Alice's message: everyone ignores it.
    bob.engine.edit(onBob, "hacked")
    alice.engine.sync("c1")
    assertEquals("original", alice.store.visible("c1").single().body)
    // Alice edits, then deletes for everyone.
    alice.engine.edit(alice.store.visible("c1").single(), "fixed")
    bob.engine.sync("c1")
    assertEquals("fixed", bob.store.visible("c1").single().body)
    assertTrue(bob.store.visible("c1").single().edited)
    alice.engine.deleteForEveryone(alice.store.visible("c1").single())
    bob.engine.sync("c1")
    val deleted = bob.store.visible("c1").single()
    assertTrue(deleted.deleted); assertNull(deleted.body)
  }

  @Test fun `reactions per device and removal`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1") }
    val m = alice.engine.send("c1", "lunch?")
    bob.engine.sync("c1")
    bob.engine.react(bob.store.visible("c1").single(), "👍")
    bob.engine.react(bob.store.visible("c1").single(), "❤️")
    alice.engine.sync("c1")
    assertEquals(listOf("❤️"), alice.store.reactions.values.filter { it.messageId == m.serverId }.map { it.emoji })
    bob.engine.react(bob.store.visible("c1").single(), "")
    alice.engine.sync("c1")
    assertTrue(alice.store.reactions.isEmpty())
  }

  @Test fun `ops that arrive before their target wait and then apply`() = runTest {
    val alice = Phone("dA", "alice")
    alice.engine.refreshChats(); alice.engine.sync("c1")
    val m = alice.engine.send("c1", "v1")
    alice.engine.edit(m, "v2")
    // A fresh phone with a tiny page size sees the newest (the edit) first, the message later.
    val fresh = Phone("dC", "carol", pageSize = 1)
    fresh.engine.refreshChats(); fresh.engine.sync("c1")
    assertTrue(fresh.store.visible("c1").isEmpty())
    assertEquals(1, fresh.store.ops.size)
    assertTrue(fresh.engine.loadOlder("c1").not())
    assertEquals("v2", fresh.store.visible("c1").single().body)
    assertTrue(fresh.store.ops.isEmpty())
  }

  @Test fun `paging after a cursor fetches everything new`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob", pageSize = 2)
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1") }
    repeat(5) { alice.engine.send("c1", "m$it") }
    assertEquals(5, bob.engine.sync("c1"))
    assertEquals((0..4).map { "m$it" }, bob.store.visible("c1").map { it.body })
    assertEquals(hub.messages.last().cursor, bob.store.chat("c1")!!.syncCursor)
  }

  @Test fun `locked messages open once the key arrives`() = runTest {
    val alice = Phone("dA", "alice")
    alice.engine.refreshChats(); alice.engine.sync("c1")
    alice.engine.send("c1", "secret")
    val noKey = Phone("dD", "dave").apply { keys.map.clear() }
    noKey.engine.refreshChats(); noKey.engine.sync("c1")
    assertEquals(Content.LOCKED, noKey.store.visible("c1").single().content)
    noKey.keys.map["c1"] = key
    noKey.engine.unlock("c1")
    assertEquals("secret", noKey.store.visible("c1").single().body)
  }

  @Test fun `direct chat names are unique and give back the creator`() {
    val a = Chat.directName("alice"); val b = Chat.directName("alice")
    assertTrue(a != b && a.startsWith(Chat.DIRECT_PREFIX))
    assertEquals("alice", Chat.directCreator(a))
    assertEquals("alice", Chat.directCreator(Chat.DIRECT_PREFIX + "alice")) // chats made before the tag existed
  }

  @Test fun `direct chats are titled with the other member`() = runTest {
    hub.channels += ChannelDto("d1", "json", Chat.directName("alice"), encrypted = false)
    hub.members["d1"] = listOf(MemberDto("a", "alice", "owner"), MemberDto("b", "bob", "member"))
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    alice.engine.refreshChats(); bob.engine.refreshChats()
    assertEquals("bob", alice.store.chat("d1")!!.title)
    assertEquals("alice", bob.store.chat("d1")!!.title)
    // A chat that disappears from the hub is marked gone, not deleted.
    hub.channels.removeAll { it.id == "d1" }
    alice.engine.refreshChats()
    assertTrue(alice.store.chat("d1")!!.gone)
  }

  @Test fun `creator learns the other name when they join after the chat was listed`() = runTest {
    hub.channels += ChannelDto("d2", "json", Chat.directName("alice"), encrypted = false)
    hub.members["d2"] = listOf(MemberDto("a", "alice", "owner")) // nobody joined yet
    val alice = Phone("dA", "alice")
    alice.engine.refreshChats(); alice.engine.sync("d2")
    assertEquals("alice", alice.store.chat("d2")!!.title)
    assertTrue(alice.engine.waitingForOther(alice.store.chat("d2")!!))
    // Bob joins and writes; the chat list does not change for Alice, but sync fixes the title.
    hub.members["d2"] = listOf(MemberDto("a", "alice", "owner"), MemberDto("b", "bob", "member"))
    val bob = Phone("dB", "bob")
    bob.engine.refreshChats(); bob.engine.sync("d2"); bob.engine.send("d2", "hi")
    alice.engine.sync("d2")
    assertEquals("bob", alice.store.chat("d2")!!.title)
    // A later list refresh keeps it.
    alice.engine.refreshChats()
    assertEquals("bob", alice.store.chat("d2")!!.title)
  }

  @Test fun `group rename reaches everyone, newest wins, survives list refresh`() = runTest {
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1") }
    alice.engine.renameGroup("c1", "Weekend plans")
    assertEquals("Weekend plans", alice.store.chat("c1")!!.title)
    bob.engine.sync("c1")
    assertEquals("Weekend plans", bob.store.chat("c1")!!.title)
    val note = bob.store.visible("c1").single()
    assertEquals(Content.SYSTEM, note.content)
    assertTrue(note.body!!.contains("alice renamed the group"))
    bob.engine.renameGroup("c1", "Trip")
    alice.engine.sync("c1")
    assertEquals("Trip", alice.store.chat("c1")!!.title)
    alice.engine.refreshChats() // the hub still calls it "Friends"
    assertEquals("Trip", alice.store.chat("c1")!!.title)
    // A fresh phone reading the whole history ends with the newest name.
    val carol = Phone("dC", "carol")
    carol.engine.refreshChats(); carol.engine.sync("c1")
    assertEquals("Trip", carol.store.chat("c1")!!.title)
  }

  private val readCaps = HubCapabilities(
    features = setOf("changes", "changes-wait", "read-events", "presence"), changesWaitSeconds = 25,
  )

  @Test fun `read events from the feed move the ticks without polling the chat`() = runTest {
    val alice = ChatEngine(hub.device("dA"), FakeStore().also { it.chats["x"] = Chat("x", "json", "x", false) }, FakeKeys(), { Me("dA", "alice") }, readCaps)
    val aliceStore = FakeStore(); val keys = FakeKeys().apply { map["c1"] = key }
    val a = ChatEngine(hub.device("dA"), aliceStore, keys, { Me("dA", "alice") }, readCaps)
    a.refreshChats(); a.sync("c1")
    val sent = a.send("c1", "hello")
    var cursor = a.catchUp()
    assertEquals(0L, aliceStore.chat("c1")!!.othersReadCursor)
    // Bob reads it; the next wait returns the event and ticks move without reading the chat.
    hub.readBy("dB", "c1", sent.cursor!!)
    hub.reads.clear()
    val check = a.awaitChanges(cursor, 25)
    assertEquals(sent.cursor, aliceStore.chat("c1")!!.othersReadCursor)
    assertTrue(hub.reads.isEmpty())
    // Alice's own read position is never listed, and the cursor is sent back.
    hub.readBy("dA", "c1", 9999)
    a.awaitChanges(check.cursor, 25)
    assertEquals(sent.cursor, aliceStore.chat("c1")!!.othersReadCursor)
    assertEquals("", hub.changeCalls.first().second) // first call asks for the cursor
    assertTrue(hub.changeCalls.last().second != "")
    assertTrue(alice.peers.value.list.isEmpty())
  }

  @Test fun `peers refresh when the hub says the version changed, and I am not my own peer`() = runTest {
    hub.peers = listOf(
      PeerDto("dB", "bob phone", listOf("c1"), online = true, lastSeenAt = "2026-12-19T12:00:00Z", avatarVersion = "v3"),
      PeerDto("dA", "alice phone", listOf("c1"), online = true, lastSeenAt = null, avatarVersion = null),
    )
    val a = ChatEngine(hub.device("dA"), FakeStore(), FakeKeys().apply { map["c1"] = key }, { Me("dA", "alice") }, readCaps)
    a.catchUp()
    val p = a.peers.value
    assertEquals(listOf("dB"), p.list.map { it.deviceId })
    assertEquals(true, p.inChat("c1").single().online)
    assertEquals("v3", p.byDevice("dB")!!.avatarVersion)
    // Bob goes offline: version changes, the next feed answer refreshes the picture.
    hub.peers = listOf(PeerDto("dB", "bob phone", listOf("c1"), online = false, lastSeenAt = "2026-12-19T12:05:00Z"))
    hub.peersVersion = "2"
    a.awaitChanges(null, 25)
    assertEquals(false, a.peers.value.list.single().online)
    assertEquals("2", a.peers.value.version)
  }

  private fun plain(text: String) =
    PayloadCodec.encode(Envelope(kind = Envelope.Kind.MESSAGE, body = text, from = "xavier"), ChannelFormat("json", false), null)

  @Test fun `change feed syncs only the chats that changed`() = runTest {
    hub.channels += ChannelDto("c2", "json", "Work")
    val alice = Phone("dA", "alice"); val bob = Phone("dB", "bob")
    listOf(alice, bob).forEach { it.engine.refreshChats(); it.engine.sync("c1"); it.engine.sync("c2") }
    var cursor = bob.engine.catchUp()
    alice.engine.send("c1", "only c1")
    hub.reads.clear()
    val check = bob.engine.awaitChanges(cursor, waitSeconds = 25)
    assertEquals(listOf("c1"), check.synced)
    assertEquals(listOf("c1"), hub.reads) // c2 was not read at all
    assertEquals("only c1", bob.store.visible("c1").single().body)
    cursor = check.cursor
    assertEquals(hub.messages.last().cursor, cursor)
    // Nothing new: nothing synced, cursor unchanged.
    hub.reads.clear()
    assertEquals(ChangeCheck(cursor, emptyList()), bob.engine.awaitChanges(cursor, 25))
    assertTrue(hub.reads.isEmpty())
  }

  @Test fun `a new chat id in the feed refreshes the chat list`() = runTest {
    val bob = Phone("dB", "bob")
    bob.engine.refreshChats(); bob.engine.sync("c1")
    val cursor = bob.engine.catchUp()
    hub.channels += ChannelDto("c3", "json", "New")
    hub.inject("c3", 500, plain("welcome"))
    val check = bob.engine.awaitChanges(cursor, 25)
    assertEquals(listOf("c3"), check.synced)
    assertEquals("New", bob.store.chat("c3")!!.title)
    assertEquals("welcome", bob.store.visible("c3").single().body)
  }

  @Test fun `catch-up finds a message committed behind the global cursor`() = runTest {
    hub.channels += ChannelDto("c2", "json", "Work")
    val bob = Phone("dB", "bob")
    bob.engine.refreshChats(); bob.engine.sync("c1"); bob.engine.sync("c2")
    hub.inject("c1", 300, plain("late"))
    hub.inject("c2", 301, plain("first"))
    // Bob's loop saw only c2's message (cursor 301) because c1's 300 committed later.
    val c1Late = hub.messages.first { it.cursor == "300" }
    hub.messages.remove(c1Late)
    val cursor = bob.engine.awaitChanges(null, 25).cursor
    assertEquals("301", cursor)
    hub.messages.add(0, c1Late)
    // Waiting after 301 will never report 300 ...
    assertTrue(bob.engine.awaitChanges(cursor, 25).synced.isEmpty())
    // ... but the full catch-up compares each chat with its own syncCursor.
    bob.engine.catchUp()
    assertEquals("late", bob.store.visible("c1").single().body)
  }
}
