package com.linkwell.core

import com.linkwell.core.chat.CallLine
import com.linkwell.core.chat.CallResult
import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.JoinWatch
import com.linkwell.core.chat.Me
import com.linkwell.core.chat.Peer
import com.linkwell.core.chat.Peers
import com.linkwell.core.chat.call
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.MemberDto
import com.linkwell.core.protocol.ChannelFormat
import com.linkwell.core.protocol.Envelope
import com.linkwell.core.protocol.PayloadCodec
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How much work the engine does (writes, key reads), keys that arrive later, the code screen, call lines. */
@OptIn(ExperimentalCoroutinesApi::class)
class EngineWorkTest {
  private val hub = FakeHub().apply { channels += ChannelDto("c1", "json", "Friends", encrypted = true) }
  private val key = Enc1Key.generate()

  private inner class Phone(val deviceId: String, val name: String, pageSize: Int = 100, withKey: Boolean = true) {
    val store = FakeStore()
    val keys = FakeKeys().apply { if (withKey) map["c1"] = key }
    val engine = ChatEngine(hub.device(deviceId), store, keys, { Me(deviceId, name) }, HubCapabilities(pageSize = pageSize))
  }

  private fun inject(cursor: Long, text: String, k: Enc1Key = key) =
    hub.inject("c1", cursor, PayloadCodec.encode(Envelope(kind = Envelope.Kind.MESSAGE, body = text, from = "x"), ChannelFormat("json", true), k))

  // ---- work ----

  @Test fun `loading older messages reads the keys once, not per message`() = runTest {
    for (i in 1L..20L) inject(i, "m$i")
    val a = Phone("dA", "alice", pageSize = 10)
    a.engine.refreshChats(); a.engine.sync("c1")
    a.keys.historyReads = 0
    a.engine.loadOlder("c1")
    assertEquals(20, a.store.visible("c1").size); assertEquals(1, a.keys.historyReads)
  }

  @Test fun `an unchanged list and an empty sync write nothing`() = runTest {
    hub.deviceNames = mapOf("dX" to "X phone")
    inject(5, "hi")
    val a = Phone("dA", "alice")
    a.engine.refreshChats(); a.engine.sync("c1")
    a.store.chatWrites = 0; a.store.nameWrites = 0
    a.engine.refreshChats(); a.engine.sync("c1"); a.engine.sync("c1")
    assertEquals(0, a.store.chatWrites); assertEquals(0, a.store.nameWrites)
  }

  @Test fun `pages that arrived stay when a later one fails`() = runTest {
    val a = Phone("dA", "alice", pageSize = 5)
    a.engine.refreshChats(); a.engine.sync("c1")
    for (i in 1L..12L) inject(i, "m$i")
    hub.readErrors += listOf(null, HubException.Network(IOException("lost")))
    assertTrue(runCatching { a.engine.sync("c1") }.isFailure)
    assertEquals("5", a.store.chats["c1"]!!.syncCursor)
    hub.reads.clear()
    assertEquals(7, a.engine.sync("c1"))
    assertEquals((1..12).map { "m$it" }, a.store.visible("c1").map { it.body })
  }

  @Test fun `peers are found by chat and device`() {
    fun p(id: String, vararg chats: String) = Peer(id, id, chats.toSet(), false, null, null)
    val peers = Peers("1", listOf(p("a", "c1", "c2"), p("b", "c1")))
    assertEquals(listOf("a", "b"), peers.inChat("c1").map { it.deviceId })
    assertEquals("b", peers.byDevice("b")?.name); assertNull(peers.byDevice("z")); assertTrue(peers.inChat("z").isEmpty())
  }

  // ---- keys ----

  @Test fun `a key that arrives later opens old messages and reports what stays locked`() = runTest {
    val lost = Enc1Key.generate()
    inject(1, "from before the key change", lost); inject(2, "hello"); inject(3, "again")
    val a = Phone("dA", "alice", withKey = false)
    a.engine.refreshChats(); a.engine.sync("c1")
    assertEquals(3, a.store.visible("c1").count { it.content == Content.LOCKED })
    assertEquals(1, a.engine.addKey("c1", key))
    assertEquals(listOf("hello", "again"), a.store.visible("c1").mapNotNull { it.body })
  }

  @Test fun `an old code does not replace the current key`() = runTest {
    val old = Enc1Key.generate()
    hub.channels[0] = hub.channels[0].copy(keyId = key.keyId)
    inject(1, "old words", old)
    val a = Phone("dA", "alice")
    a.engine.refreshChats(); a.engine.sync("c1")
    assertEquals(0, a.engine.addKey("c1", old))
    assertEquals(key.keyId, a.keys.key("c1")!!.keyId)
    assertEquals("old words", a.store.visible("c1").single().body)
    // The other way round: this phone was left behind and the code carries the hub's current key.
    val b = Phone("dB", "bob").apply { keys.map["c1"] = old }
    b.engine.refreshChats(); b.engine.addKey("c1", key)
    assertEquals(key.keyId, b.keys.key("c1")!!.keyId)
  }

  @Test fun `a key the chat goes on with becomes current although the hub's label is behind`() = runTest {
    hub.channels[0] = hub.channels[0].copy(keyId = key.keyId)
    val made = Enc1Key.generate() // by a member who could not publish its id
    inject(1, "before"); inject(2, "after", made)
    val a = Phone("dA", "alice"); a.engine.refreshChats(); a.engine.sync("c1")
    assertEquals(0, a.engine.addKey("c1", made))
    assertEquals(made.keyId, a.keys.key("c1")!!.keyId)
  }

  @Test fun `any member can type a key`() = runTest {
    val typed = Enc1Key.generate()
    hub.channels[0] = hub.channels[0].copy(keyId = key.keyId)
    val a = Phone("dA", "alice"); a.engine.refreshChats()
    a.engine.changeKey("c1", typed); a.engine.refreshChats()
    assertEquals(typed.keyId, a.keys.key("c1")!!.keyId)
  }

  // ---- clearing, signing out, late messages ----

  @Test fun `a cleared chat stays empty, with a page on its way and after later messages`() = runTest {
    for (i in 1L..60L) inject(i, "m$i")
    val a = Phone("dA", "alice", pageSize = 30); a.engine.refreshChats(); a.engine.sync("c1")
    hub.onRead = { hub.onRead = null; a.engine.clearHistory("c1") }
    assertEquals(false, a.engine.loadOlder("c1"))
    assertTrue(a.store.visible("c1").isEmpty()); assertNull(a.store.chats["c1"]!!.olderCursor)
    assertTrue(a.store.messages.values.all { it.body == null })
    inject(61, "new"); a.engine.sync("c1"); a.engine.sync("c1")
    assertEquals(listOf("new"), a.store.visible("c1").map { it.body })
    assertEquals(false, a.engine.loadOlder("c1"))
  }

  @Test fun `a chat cleared by an older version is not filled again`() = runTest {
    inject(1, "a"); inject(2, "b")
    val a = Phone("dA", "alice"); a.engine.refreshChats(); a.engine.sync("c1")
    a.store.messages.clear() // 1.3.0 left no trace
    a.engine.sync("c1"); assertTrue(a.store.visible("c1").isEmpty())
    inject(9, "later")
    hub.messages.replaceAll { if (it.cursor == "9") it.copy(createdAt = "2026-12-19T00:00:00Z") else it }
    a.engine.sync("c1"); a.engine.sync("c1")
    assertEquals(listOf("later"), a.store.visible("c1").map { it.body })
  }

  @Test fun `a message that was committed late counts as unread`() = runTest {
    val a = Phone("dA", "alice"); a.engine.refreshChats(); a.engine.sync("c1")
    inject(10, "ten"); inject(12, "twelve"); a.engine.sync("c1"); a.engine.markRead("c1")
    inject(11, "eleven")
    assertEquals(1, a.engine.sync("c1")); assertEquals(0, a.engine.sync("c1"))
    assertEquals(10L, a.store.chats["c1"]!!.readCursor); assertEquals("12", a.store.chats["c1"]!!.syncCursor)
  }

  @Test fun `after signing out a page on its way is not stored`() = runTest {
    val a = Phone("dA", "alice"); a.engine.refreshChats(); a.engine.sync("c1")
    inject(5, "late")
    hub.onRead = { hub.onRead = null; a.engine.close(); a.store.messages.clear(); a.store.chats.clear() }
    assertTrue(runCatching { a.engine.sync("c1") }.isFailure)
    assertTrue(runCatching { a.engine.refreshChats() }.isFailure)
    assertTrue(a.store.messages.isEmpty()); assertTrue(a.store.chats.isEmpty())
  }

  // ---- code screen ----

  @Test fun `an unused waiting chat is found, a used or joined one is not`() = runTest {
    hub.channels.clear()
    hub.channels += ChannelDto("w", "json", Chat.directName("alice"), encrypted = true)
    hub.members["w"] = listOf(MemberDto("1", "alice", "owner"))
    val a = Phone("dA", "alice").apply { keys.map["w"] = key }
    a.engine.refreshChats()
    assertEquals("w", a.engine.unusedWaitingChat()?.id)
    hub.members["w"] = listOf(MemberDto("1", "alice", "owner"), MemberDto("2", "priya", "member"))
    assertNull(a.engine.unusedWaitingChat())
    assertEquals("priya", a.store.chats["w"]!!.title)
    hub.members["w"] = listOf(MemberDto("1", "alice", "owner"))
    a.store.chats["w"] = a.store.chats["w"]!!.copy(title = "alice")
    a.engine.send("w", "anyone?")
    assertNull(a.engine.unusedWaitingChat())
  }

  @Test fun `watching joins reports people, survives trouble and stops when cancelled`() = runTest {
    hub.members["c1"] = listOf(MemberDto("1", "alice", "owner"))
    val a = Phone("dA", "alice"); a.engine.refreshChats()
    val seen = mutableListOf<JoinWatch>()
    val job = backgroundScope.launch { a.engine.watchJoins("c1").collect { seen += it } }
    runCurrent()
    hub.memberErrors += HubException.Network(IOException("x"))
    hub.memberErrors += HubException.RateLimited(20)
    advanceTimeBy(10_001) // two failed asks
    hub.members["c1"] = hub.members["c1"]!! + MemberDto("2", "priya", "member")
    advanceTimeBy(15_000)
    assertEquals(1, seen.size) // still inside the hub's 20 s wait
    advanceTimeBy(6_000)
    hub.members["c1"] = hub.members["c1"]!! + MemberDto("3", "sam", "member")
    advanceTimeBy(5_000); runCurrent()
    assertEquals(listOf(JoinWatch(emptyList()), JoinWatch(listOf("priya"), "priya"), JoinWatch(listOf("priya", "sam"), "sam")), seen)
    job.cancel(); runCurrent()
    hub.members["c1"] = emptyList(); advanceTimeBy(20_000)
    assertEquals(3, seen.size)
  }

  // ---- call lines ----

  @Test fun `a call line sorts after the newest message and before later ones`() = runTest {
    inject(7, "hi")
    val a = Phone("dA", "alice"); a.engine.refreshChats(); a.engine.sync("c1")
    a.store.messages.values.single().let { a.store.messages[it.localId] = it.copy(createdAt = "2099-01-01T00:00:00.000Z") } // hub clock ahead
    a.engine.addCallLine("c1", CallLine(outgoing = true, video = false, result = CallResult.NO_ANSWER))
    inject(8, "later"); a.engine.sync("c1")
    val order = a.store.visible("c1").sortedWith(compareBy<ChatMessage>({ it.cursor }, { it.createdAt }))
    assertEquals(listOf("hi", "You called · No answer", "later"), order.map { it.body })
    assertEquals(CallResult.NO_ANSWER, order[1].call?.result); assertNull(order[0].call)
  }
}
