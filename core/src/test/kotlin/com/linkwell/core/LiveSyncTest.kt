package com.linkwell.core

import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.Me
import com.linkwell.core.chat.SendState
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.CallPeerDto
import com.linkwell.core.hub.ChannelDto
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.IncomingCallDto
import com.linkwell.core.hub.PeerDto
import com.linkwell.core.live.LiveEnd
import com.linkwell.core.live.LiveEnded
import com.linkwell.core.live.LiveSync
import com.linkwell.core.protocol.ChannelFormat
import com.linkwell.core.protocol.Envelope
import com.linkwell.core.protocol.PayloadCodec
import java.net.SocketTimeoutException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The live connection against the engine: what is stored when, and that nothing gets lost or doubled. Virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveSyncTest {
  private val hub = FakeHub().apply { channels += ChannelDto("c1", "json", "Friends", encrypted = true); deviceNames = mapOf("dX" to "xavier") }
  private val key = Enc1Key.generate()
  private val caps = HubCapabilities(
    features = setOf("changes", "changes-wait", "read-events", "presence", "calls", "live-events"), changesWaitSeconds = 25, liveWebSocket = true,
  )

  private fun text(t: String, k: Enc1Key? = key) = PayloadCodec.encode(Envelope(kind = Envelope.Kind.MESSAGE, body = t, from = "xavier"), ChannelFormat("json", k != null), k)

  private inner class Phone(private val test: TestScope) {
    val store = FakeStore()
    val live = FakeLive(hub) { test.currentTime }
    val engine = ChatEngine(hub.device("dB"), store, FakeKeys().apply { map["c1"] = key }, { Me("dB", "bob") }, { caps }, fetchScope = test.backgroundScope)
    val open = MutableStateFlow<String?>(null)
    val asks = MutableStateFlow(0)
    val checked = mutableListOf<Int>()
    val sync = LiveSync(engine, live, open, { 300_000 }, { test.currentTime })
    fun connect(): Deferred<Throwable?> = test.backgroundScope.async { runCatching { sync.run(asks) { checked += it } }.exceptionOrNull() }.also { test.runCurrent() }
    fun texts(chat: String = "c1") = store.visible(chat).sortedBy { it.cursor }.map { it.body }
    /** From here on every REST request is unexpected. */
    fun forgetRequests() { hub.reads.clear(); hub.changeCalls.clear(); live.log.clear() }
  }

  // ---- connecting ----

  @Test fun `subscribes to everything first, then catches up once`() = runTest {
    hub.channels += ChannelDto("c2", "json", "Work")
    val b = Phone(this)
    b.engine.refreshChats()
    hub.inject("c1", 200, text("missed"))
    hub.onChanges = { b.live.log += "changes" }
    b.connect()
    assertEquals(listOf("watch", "subscribe c1", "subscribe c2", "changes"), b.live.log)
    assertEquals(listOf("missed"), b.texts()); assertEquals(listOf(0), b.checked)
    assertTrue(b.live.violations.isEmpty())
  }

  @Test fun `a phone without chats learns its list and then subscribes`() = runTest {
    hub.inject("c1", 200, text("old"))
    val b = Phone(this)
    b.connect()
    assertEquals(setOf("c1"), b.live.current!!.subscribed); assertEquals(listOf("old"), b.texts())
    hub.inject("c1", 201, text("new")); runCurrent()
    assertEquals(listOf("old", "new"), b.texts())
  }

  @Test fun `after the catch-up messages are stored without asking the hub`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this); b.connect(); b.forgetRequests()
    hub.inject("c1", 201, text("two")); hub.inject("c1", 202, text("three")); runCurrent()
    assertEquals(listOf("one", "two", "three"), b.texts()); assertEquals("202", b.store.chat("c1")!!.syncCursor)
    advanceTimeBy(3_600_000)
    assertTrue(hub.reads.isEmpty()); assertTrue(hub.changeCalls.isEmpty()); assertTrue(b.live.log.isEmpty())
  }

  @Test fun `a message that lands while catching up is neither lost nor doubled`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this); b.engine.refreshChats(); b.engine.sync("c1")
    hub.inject("c1", 201, text("missed"))
    hub.onChanges = { hub.onChanges = null; hub.inject("c1", 202, text("meanwhile")) }
    b.connect()
    assertEquals(listOf("one", "missed", "meanwhile"), b.texts())
  }

  @Test fun `what was missed between two connections is fetched, also when a new message comes first`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this)
    val first = b.connect()
    b.live.end(LiveEnd.Lost); runCurrent()
    assertEquals(LiveEnd.Lost, (first.getCompleted() as LiveEnded).why)
    for (i in 201L..203L) hub.inject("c1", i, text("away $i"))
    // The first thing on the new connection is a newer message, before the check has begun.
    hub.onChanges = { hub.onChanges = null; hub.inject("c1", 204, text("back")) }
    b.connect()
    assertEquals(listOf("one", "away 201", "away 202", "away 203", "back"), b.texts())
  }

  @Test fun `a message in a chat that was not caught up fetches the chat instead of hiding the gap`() = runTest {
    hub.channels += ChannelDto("c2", "json", "Work")
    hub.inject("c2", 200, text("start", null))
    val b = Phone(this)
    b.live.refused += "c2"
    b.connect()
    hub.inject("c2", 201, text("not told", null)); hub.inject("c2", 202, text("told", null))
    b.live.current!!.deliver(hub.messages.last()); runCurrent()
    assertEquals(listOf("start", "not told", "told"), b.texts("c2"))
  }

  @Test fun `more chats than the hub allows`() = runTest {
    hub.channels.clear()
    for (i in 1..55) { hub.channels += ChannelDto("k$i", "json", "Chat $i"); hub.inject("k$i", 100L + i, text("hi $i", null)) }
    val b = Phone(this)
    b.engine.refreshChats(); for (i in 1..55) b.engine.sync("k$i")
    b.connect(); advanceTimeBy(10_000)
    assertEquals((6..55).map { "k$it" }.toSet(), b.live.current!!.subscribed) // the newest ones
    assertTrue(b.live.violations.toString(), b.live.violations.isEmpty())
    // The others are looked after now and then.
    hub.inject("k2", 300, text("quiet chat", null)); runCurrent()
    assertEquals(1, b.texts("k2").size)
    advanceTimeBy(300_000)
    assertEquals(listOf("hi 2", "quiet chat"), b.texts("k2"))
    // Opening one gives it the place of the quietest.
    hub.inject("k1", 301, text("before opening", null))
    b.open.value = "k1"; runCurrent()
    assertTrue("k1" in b.live.current!!.subscribed); assertFalse("k6" in b.live.current!!.subscribed)
    b.forgetRequests()
    hub.inject("k1", 302, text("live now", null)); runCurrent()
    assertEquals(listOf("hi 1", "before opening", "live now"), b.texts("k1")); assertTrue(hub.reads.isEmpty())
    assertTrue(b.live.violations.isEmpty())
  }

  @Test fun `asking for a check does a full one and says which`() = runTest {
    val b = Phone(this); b.connect(); b.forgetRequests()
    b.asks.value = 7; runCurrent()
    assertEquals(listOf(0, 7), b.checked); assertEquals(1, hub.changeCalls.size); assertNull(hub.changeCalls.single().first)
  }

  // ---- my own messages ----

  @Test fun `the echo of my message before its answer makes one row`() = runTest {
    val b = Phone(this); b.engine.refreshChats(); b.engine.sync("c1"); hub.inject("c1", 200, text("hi")); b.connect()
    // The live connection is told first, the sender gets the answer half a second later.
    hub.onAnswer = { delay(500) }
    val sending = async { b.engine.send("c1", "mine") }
    runCurrent()
    assertEquals(1, b.store.visible("c1").count { it.mine }) // the echo is here and waits
    advanceTimeBy(600)
    assertEquals(SendState.SENT, sending.await().state); runCurrent()
    assertEquals(listOf("hi", "mine"), b.texts()); assertEquals("201", b.store.chat("c1")!!.syncCursor)
  }

  @Test fun `the echo settles a message whose answer got lost`() = runTest {
    val b = Phone(this); hub.inject("c1", 200, text("hi")); b.connect()
    hub.publishErrors += HubException.Network(SocketTimeoutException()); hub.storedAnyway = true
    val sending = async { runCatching { b.engine.send("c1", "mine") } }
    runCurrent()
    assertTrue(sending.await().isFailure); runCurrent()
    val mine = b.store.visible("c1").single { it.mine }
    assertEquals(SendState.SENT, mine.state); assertEquals("m201", mine.serverId)
  }

  // ---- order ----

  @Test fun `a message committed behind a newer one still arrives`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this); b.connect()
    hub.inject("c1", 203, text("newer")); runCurrent()
    hub.inject("c1", 202, text("late")); runCurrent()
    assertEquals(listOf("one", "late", "newer"), b.texts()); assertEquals("203", b.store.chat("c1")!!.syncCursor)
  }

  @Test fun `a late message behind a reaction, which leaves no row, still arrives`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this); b.connect()
    hub.inject("c1", 203, react("m200", "❤️")); runCurrent()
    hub.inject("c1", 202, text("late")); runCurrent()
    assertEquals(listOf("one", "late"), b.texts()); assertEquals(1, b.store.reactions.size)
  }

  private fun react(ref: String, emoji: String) =
    PayloadCodec.encode(Envelope(kind = Envelope.Kind.REACT, ref = ref, emoji = emoji, from = "xavier"), ChannelFormat("json", true), key)

  @Test fun `an old reaction frame does not undo what the catch-up brought`() = runTest {
    hub.inject("c1", 200, text("one")); hub.inject("c1", 201, react("m200", "❤️")); hub.inject("c1", 202, react("m200", ""))
    val b = Phone(this); b.connect()
    assertTrue(b.store.reactions.isEmpty())
    b.live.current!!.deliver(hub.messages.first { it.id == "m201" }); runCurrent()
    assertTrue(b.store.reactions.isEmpty())
  }

  @Test fun `a plain message of an unknown device gets its sender's name`() = runTest {
    hub.channels += ChannelDto("c2", "json", "Script")
    hub.inject("c2", 200, kotlinx.serialization.json.JsonPrimitive("a"), from = "dX")
    val b = Phone(this); b.connect()
    hub.deviceNames = mapOf("dX" to "xavier", "dY" to "my server")
    hub.inject("c2", 201, kotlinx.serialization.json.JsonPrimitive("b"), from = "dY"); runCurrent()
    assertEquals("my server", b.store.message("m201")!!.senderName)
  }

  // ---- reading ----

  @Test fun `messages in the open chat are read over the connection`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this); b.open.value = "c1"; b.connect(); b.forgetRequests()
    hub.inject("c1", 201, text("two")); runCurrent()
    assertEquals(listOf("read c1 201"), b.live.log); assertTrue(hub.reads.isEmpty()); assertEquals(201L, b.store.chat("c1")!!.readCursor)
    b.open.value = null
    hub.inject("c1", 202, text("three")); runCurrent()
    assertEquals(201L, b.store.chat("c1")!!.readCursor); assertEquals(1, b.live.log.size)
  }

  @Test fun `a read the hub did not confirm is said again on the next connection, a confirmed one is not`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this); b.live.losesReads = true; b.open.value = "c1"; b.connect()
    b.live.end(LiveEnd.Lost); runCurrent()
    b.live.losesReads = false; b.live.log.clear(); b.connect()
    assertEquals(1, b.live.log.count { it == "read c1 200" })
    b.live.end(LiveEnd.Lost); runCurrent()
    b.live.log.clear(); b.connect()
    assertTrue(b.live.log.none { it.startsWith("read") })
  }

  @Test fun `without a connection reading goes over REST`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this); val run = b.connect(); run.cancelAndJoin(); b.forgetRequests()
    b.engine.markRead("c1")
    assertEquals(listOf("c1"), hub.reads); assertTrue(b.live.log.isEmpty())
  }

  // ---- the other events ----

  @Test fun `reads and presence of others`() = runTest {
    hub.peers = listOf(PeerDto("dA", "alice", listOf("c1"), online = true))
    val b = Phone(this); b.connect()
    b.live.say("""{"version":1,"type":"read","channelId":"c1","deviceId":"dA","latestReadCursor":"150","readAt":"2026-12-24T00:00:00Z"}""")
    b.live.say("""{"version":1,"type":"read","channelId":"c1","deviceId":"dA","latestReadCursor":"140","readAt":"2026-12-24T00:00:00Z"}""")
    b.live.say("""{"version":1,"type":"presence","deviceId":"dA","online":false,"at":"2026-12-24T10:00:00Z"}""")
    runCurrent()
    assertEquals(150L, b.store.chat("c1")!!.othersReadCursor)
    assertEquals(false to "2026-12-24T10:00:00Z", b.engine.peers.value.list.single().let { it.online to it.lastSeenAt })
    // Someone new: only the hub knows the name.
    hub.peers = hub.peers + PeerDto("dC", "carol", listOf("c1"), online = true)
    b.live.say("""{"version":1,"type":"presence","deviceId":"dC","online":true,"at":"2026-12-24T10:00:00Z"}"""); runCurrent()
    assertEquals("carol", b.engine.peers.value.byDevice("dC")!!.name)
  }

  @Test fun `who went away while the app was closed is not shown online`() = runTest {
    // The hub's version stands for a state, so it is the same again once alice is back to offline.
    hub.peers = listOf(PeerDto("dA", "alice", listOf("c1"), online = false))
    val b = Phone(this); b.connect()
    b.live.say("""{"version":1,"type":"presence","deviceId":"dA","online":true,"at":"2026-12-24T10:00:00Z"}"""); runCurrent()
    assertTrue(b.engine.peers.value.byDevice("dA")!!.online)
    b.live.end(LiveEnd.Lost); runCurrent()
    b.connect()
    assertFalse(b.engine.peers.value.byDevice("dA")!!.online)
  }

  private fun call(event: String, id: String = "k", role: String = "callee") =
    """{"version":1,"type":"call","event":"$event","call":{"id":"$id","channelId":"c1","media":"video","status":"$event","role":"$role","peer":{"deviceId":"dA","name":"alice"}}}"""

  @Test fun `a call rings and stops`() = runTest {
    val b = Phone(this); b.connect()
    b.live.say(call("ringing")); runCurrent()
    val ring = b.engine.incomingCall.value!!
    assertEquals(listOf("k", "c1", "alice"), listOf(ring.id, ring.channelId, ring.from.name)); assertTrue(ring.video); assertTrue(ring.expiresInSeconds >= 30)
    b.live.say(call("ended", id = "another")); runCurrent()
    assertEquals("k", b.engine.incomingCall.value?.id)
    b.live.say(call("ended")); runCurrent()
    assertNull(b.engine.incomingCall.value)
    b.live.say(call("ringing", role = "caller")); runCurrent()
    assertNull(b.engine.incomingCall.value)
  }

  @Test fun `an answer from before the ring neither stops it nor brings back an ended one`() = runTest {
    val b = Phone(this); b.connect()
    hub.onChanges = { b.live.say(call("ringing")); testScheduler.runCurrent() }
    b.asks.value = 1; runCurrent()
    assertEquals("k", b.engine.incomingCall.value?.id)
    hub.ringing = IncomingCallDto("k", "c1", CallPeerDto("dA", "alice"), 20)
    hub.onChanges = { b.live.say(call("ended")); testScheduler.runCurrent() }
    b.asks.value = 2; runCurrent()
    assertNull(b.engine.incomingCall.value)
  }

  @Test fun `a call that was ringing before the connection comes with the catch-up`() = runTest {
    hub.ringing = IncomingCallDto("k", "c1", CallPeerDto("dA", "alice"), 20)
    val b = Phone(this); b.connect()
    assertEquals("k", b.engine.incomingCall.value?.id)
  }

  @Test fun `someone writes`() = runTest {
    val b = Phone(this); b.connect()
    fun typing(active: Boolean) = b.live.say("""{"version":1,"type":"typing","channelId":"c1","deviceId":"dX","active":$active}""").also { runCurrent() }
    typing(true)
    assertEquals(mapOf("c1" to setOf("dX")), b.engine.typing.chats.value)
    advanceTimeBy(4_000); typing(true); advanceTimeBy(5_900)
    assertEquals(1, b.engine.typing.chats.value.size)
    advanceTimeBy(200)
    assertTrue(b.engine.typing.chats.value.isEmpty())
    // Their message ends it at once.
    typing(true); hub.inject("c1", 201, text("done")); runCurrent()
    assertTrue(b.engine.typing.chats.value.isEmpty())
    typing(true); b.live.end(LiveEnd.Lost); runCurrent()
    assertTrue(b.engine.typing.chats.value.isEmpty())
  }

  @Test fun `my typing goes out for subscribed chats only`() = runTest {
    val b = Phone(this); b.engine.sendTyping("c1", true); b.connect(); b.live.log.clear()
    b.engine.sendTyping("c1", true); b.engine.sendTyping("elsewhere", true); b.engine.sendTyping("c1", false); runCurrent()
    assertEquals(listOf("typing c1 true", "typing c1 false"), b.live.log)
  }

  @Test fun `a new chat is subscribed and caught up, a lost one is marked gone`() = runTest {
    val b = Phone(this); b.connect()
    hub.channels += ChannelDto("c3", "json", "New"); hub.inject("c3", 400, text("welcome", null))
    b.live.say("""{"version":1,"type":"channels.changed","channelIds":["c1","c3"],"readOnlyChannelIds":[]}"""); runCurrent()
    assertEquals(listOf("welcome"), b.texts("c3")); assertTrue("c3" in b.live.current!!.subscribed)
    b.forgetRequests()
    hub.inject("c3", 401, text("live", null)); runCurrent()
    assertEquals(2, b.texts("c3").size); assertTrue(hub.reads.isEmpty())
    hub.channels.removeAll { it.id == "c3" }
    b.live.say("""{"version":1,"type":"subscription.ended","channelId":"c3","reason":"channel_unavailable"}"""); runCurrent()
    assertTrue(b.store.chat("c3")!!.gone)
  }

  @Test fun `frames nobody knows and broken ones do no harm`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this); val run = b.connect()
    for (odd in listOf("not json", "[1]", "{}", """{"version":1,"type":"party","x":1}""", """{"type":"read"}""", """{"type":"error","code":"rate_limited","message":"x"}""")) b.live.say(odd)
    // A message in a shape we cannot read: fetched instead of lost.
    hub.messages += hub.messages.first().copy(id = "m201", cursor = "201", payload = text("odd"))
    b.live.say("""{"version":1,"type":"message","channelId":"c1","message":{"id":5}}"""); runCurrent()
    assertEquals(listOf("one", "odd"), b.texts()); assertFalse(run.isCompleted)
  }

  // ---- ending ----

  @Test fun `leaving says goodbye at once`() = runTest {
    val b = Phone(this); val run = b.connect()
    run.cancelAndJoin()
    assertTrue(b.live.goodbyes > 0); assertNull(b.engine.live)
  }

  @Test fun `every ending comes out as it is`() = runTest {
    val b = Phone(this)
    for (why in listOf(LiveEnd.SignedOut, LiveEnd.Restarting, LiveEnd.Closed(1008), LiveEnd.Lost)) {
      val run = b.connect(); b.live.end(why); runCurrent()
      assertEquals(why, (run.getCompleted() as LiveEnded).why); assertNull(b.engine.live)
    }
  }

  @Test fun `a hub that says nothing counts as lost`() = runTest {
    val b = Phone(this)
    b.live.silent = true
    val hello = b.connect(); advanceTimeBy(30_001)
    assertEquals(LiveEnd.Lost, (hello.getCompleted() as LiveEnded).why)
    b.live.silent = false; b.live.deaf = true
    val answer = b.connect(); advanceTimeBy(30_001)
    assertEquals(LiveEnd.Lost, (answer.getCompleted() as LiveEnded).why)
    assertEquals(2, b.live.goodbyes.coerceAtMost(2)); assertTrue(b.checked.isEmpty())
  }

  @Test fun `a dead token found while catching up comes out as such`() = runTest {
    hub.inject("c1", 200, text("one"))
    val b = Phone(this); hub.readErrors += HubException.Unauthorized("no")
    val run = b.connect()
    assertTrue(run.getCompleted() is HubException.Unauthorized); assertTrue(b.checked.isEmpty()); assertTrue(b.live.goodbyes > 0)
  }
}
