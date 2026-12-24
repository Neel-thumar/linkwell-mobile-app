package com.linkwell.core

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.Identity
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.Me
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import com.linkwell.core.links.QrLink
import com.linkwell.core.live.LiveEnd
import com.linkwell.core.live.LiveEnded
import com.linkwell.core.live.LiveSync
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * End-to-end check against a REAL local hub (skipped unless LINKWELL_LIVE_HUB=1).
 * Reads the test users from `.local/test-accounts.env` (HUB_URL, TEST_USER_A, TEST_USER_B, TEST_PASSWORD).
 * Signs in twice as user A (two phones), reuses one chat named [CHAT], checks app tokens,
 * the changes long-poll, app-session revoke and device sign-out, and leaves no device active.
 * Run: LINKWELL_LIVE_HUB=1 ./gradlew :core:test --tests '*LiveHubTest*'
 */
class LiveHubTest {
  private val env: Map<String, String> by lazy {
    File("../.local/test-accounts.env").readLines()
      .filter { '=' in it && !it.trimStart().startsWith("#") }
      .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
  }

  private inner class Phone(val keys: FakeKeys, name: String, val account: String = "TEST_USER_A") {
    val store = FakeStore()
    lateinit var id: Identity
    var signedOut = false
    var caps = HubCapabilities.CURRENT
    val server = env.getValue("HUB_URL")
    val hub = OkHttpHub(server, deviceToken = { id.token }, appToken = { id.appToken })
    val engine = ChatEngine(hub, store, keys, { Me(id.deviceId, id.username) }, { caps })
    val flows = AccountFlows(hub, { id }, keys, { caps }, onAccountSignedOut = { signedOut = true })

    suspend fun signIn(label: String) {
      val login = OkHttpHub(server, deviceToken = { null })
      caps = HubCapabilities.from(login.capabilities())
      id = AccountFlows.signIn(login, server, env.getValue(account), env.getValue("TEST_PASSWORD"), label, caps)
    }
  }

  @Test fun `new hub flows work end to end`() = runBlocking {
    assumeTrue(System.getenv("LINKWELL_LIVE_HUB") == "1")
    val keys = FakeKeys()
    val a1 = Phone(keys, "a1"); val a2 = Phone(keys, "a2")
    a1.signIn("LinkWell live check 1")
    assertTrue(a1.caps.appSessions && a1.caps.changesFeed && a1.caps.deviceSignOut)
    assertTrue(a1.id.appToken!!.startsWith("hubs_")); assertNull(a1.id.password)
    try {
      // Reuse one chat across runs (the hub has no channel delete; accounts cap at 50 channels).
      val chatId = a1.hub.channels().firstOrNull { it.name == CHAT }?.id ?: a1.flows.createChat(CHAT, direct = false)
      keys.map[chatId] = Enc1Key.generate()
      a2.signIn("LinkWell live check 2") // registerDevice assigns the chat to phone 2
      try {
        a1.engine.refreshChats(); a2.engine.refreshChats()
        a1.engine.sync(chatId); a2.engine.sync(chatId)
        val cursor = a2.engine.catchUp()
        val started = System.currentTimeMillis()
        val waiting = async { a2.engine.awaitChanges(cursor, 25) }
        delay(1_500)
        a1.engine.send(chatId, "live check ${System.currentTimeMillis()}")
        val check = waiting.await()
        val took = System.currentTimeMillis() - started
        assertEquals(listOf(chatId), check.synced)
        assertTrue("long-poll should answer when the message lands, took $took ms", took < 15_000)
        assertTrue(a2.store.visible(chatId).last().body.orEmpty().startsWith("live check"))
        // The hub's page order: several at once must move the position to the newest.
        repeat(3) { a1.engine.send(chatId, "live check more $it") }
        a2.engine.sync(chatId)
        assertEquals(a2.store.visible(chatId).maxOf { it.cursor!! }.toString(), a2.store.chats[chatId]!!.syncCursor)

        // App sessions: both phones listed; phone 1 signs phone 2 out.
        val sessions = a1.flows.appSessions()
        assertTrue(sessions.count { it.current } == 1)
        val other = a2.flows.appSessions().single { it.current }
        a1.flows.revokeAppSession(other.id)
        try { a2.flows.appSessions(); fail("revoked session still works") } catch (e: HubException.Unauthorized) { }
        assertTrue(a2.signedOut)
      } finally {
        a2.flows.signOut()
      }
    } finally {
      a1.flows.signOut()
    }
    // Device token and app token are dead after sign-out.
    try { a1.hub.session(); fail("device still active") } catch (e: HubException.Unauthorized) { }
    try { a2.hub.session(); fail("device still active") } catch (e: HubException.Unauthorized) { }
    val probe = OkHttpHub(a1.server, deviceToken = { null }, appToken = { a1.id.appToken })
    try { probe.appSessions(); fail("app session still active") } catch (e: HubException.Unauthorized) { }
  }

  /** "Sign out" for a lost phone: device off, then its app session. User B's own two devices, in a chat nobody else is in. */
  @Test fun `a phone signed out from another phone can neither send nor receive`() = runBlocking {
    assumeTrue(System.getenv("LINKWELL_LIVE_HUB") == "1")
    val keys = FakeKeys()
    val mine = Phone(keys, "b1", "TEST_USER_B"); val lost = Phone(keys, "b2", "TEST_USER_B")
    suspend fun refused(what: String, block: suspend () -> Unit) =
      try { block(); fail("$what still works") } catch (e: HubException.Unauthorized) { }
    mine.signIn("LinkWell live check 3")
    try {
      val chatId = mine.hub.channels().firstOrNull { it.name == LOST }?.id ?: mine.flows.createChat(LOST, direct = false)
      keys.map[chatId] = Enc1Key.generate()
      lost.signIn("LinkWell live check 4")
      try {
        mine.engine.refreshChats(); lost.engine.refreshChats()
        mine.engine.sync(chatId); lost.engine.sync(chatId)
        lost.engine.send(chatId, "before") // it works until it is signed out
        val session = lost.flows.appSessions().single { it.current }.id
        val cursor = lost.engine.catchUp()
        val waiting = async { runCatching { lost.engine.awaitChanges(cursor, 25) } }
        delay(1_500)

        mine.flows.disableDevice(lost.id.deviceId)
        refused("sending") { lost.hub.publish(chatId, JsonPrimitive("after")) }
        assertTrue("waits on that phone for a new sign-in", lost.engine.send(chatId, "after").queued)
        refused("reading") { lost.hub.messages(chatId, 10, null, null, true) }
        // Half done: the account session can still turn the device on again.
        assertEquals("active", lost.hub.enableDevice(lost.id.deviceId).status)
        mine.flows.disableDevice(lost.id.deviceId)

        mine.flows.revokeAppSession(session)
        refused("managing the account") { lost.flows.devices() }
        refused("turning the device on") { lost.hub.enableDevice(lost.id.deviceId) }

        mine.engine.send(chatId, "secret after sign-out")
        val poll = waiting.await()
        println("open long-poll of the lost phone: " + (poll.exceptionOrNull()?.toString() ?: "answered, synced ${poll.getOrThrow().synced.size}"))
        refused("receiving") { lost.engine.catchUp() }
        refused("the device token") { lost.hub.session() }
        assertTrue(lost.store.messages.values.none { it.body == "secret after sign-out" })
        mine.engine.sync(chatId)
        assertTrue(mine.store.visible(chatId).any { it.body == "before" } && mine.store.visible(chatId).none { it.body == "after" })
        assertEquals("disabled", mine.flows.devices().single { it.id == lost.id.deviceId }.also { assertTrue(it.createdAt!!.startsWith("20")) }.status)
      } finally {
        lost.flows.signOut()
      }
    } finally {
      mine.flows.signOut()
    }
  }

  /** Feature `session-device`: a linked sign-in ends with its device, one that was never linked does not. */
  @Test fun `switching off a linked phone ends its sign-in too`() = runBlocking {
    assumeTrue(System.getenv("LINKWELL_LIVE_HUB") == "1")
    val mine = Phone(FakeKeys(), "b1", "TEST_USER_B"); val lost = Phone(FakeKeys(), "b2", "TEST_USER_B")
    mine.signIn("LinkWell live check 7")
    try {
      assumeTrue("hub without session-device", mine.caps.sessionDevice)
      lost.signIn("LinkWell live check 8")
      try {
        suspend fun linkedTo(p: Phone) = p.flows.appSessions().single { it.current }.deviceId
        assertNull(linkedTo(lost))
        lost.id = lost.flows.linkDevice()!!
        assertTrue(lost.id.linked); assertEquals(lost.id.deviceId, linkedTo(lost)); assertNull(linkedTo(mine))
        mine.flows.signOutPhone(lost.id.deviceId, emptyList())
        try { lost.hub.enableDevice(lost.id.deviceId); fail("the sign-in still works") } catch (e: HubException.Unauthorized) { }
        assertTrue(mine.flows.appSessions().none { it.deviceId == lost.id.deviceId })
      } finally {
        lost.flows.signOut()
      }
      // My own sign-out after linking: the logout answers 401, which nobody hears about.
      mine.id = mine.flows.linkDevice()!!
    } finally {
      mine.flows.signOut()
    }
    assertTrue(!mine.signedOut)
  }

  /** The live connection against the real hub: B listens over the socket, A acts over REST. Two people, for the call. */
  @Test fun `live connection brings messages, ticks, typing and calls, and says goodbye`() = runBlocking {
    assumeTrue(System.getenv("LINKWELL_LIVE_HUB") == "1")
    val a = Phone(FakeKeys(), "a"); val b = Phone(FakeKeys(), "b", "TEST_USER_B")
    a.signIn("LinkWell live check 5")
    try {
      b.signIn("LinkWell live check 6")
      try {
        assertTrue("hub without live events", b.caps.liveUpdates)
        val chatId = a.hub.channels().firstOrNull { it.name == LIVE }?.id ?: a.flows.createChat(LIVE, direct = false)
        a.keys.map[chatId] = Enc1Key.generate()
        a.engine.refreshChats(); a.engine.sync(chatId)
        b.flows.accept(QrLink.parse(a.flows.inviteQr(a.store.chats.getValue(chatId))) as QrLink.Join)
        b.engine.refreshChats(); b.engine.sync(chatId)
        suspend fun eventually(what: String, withinMs: Long = 5_000, ok: suspend () -> Boolean) =
          assertTrue("$what did not arrive", withTimeoutOrNull(withinMs) { while (!ok()) delay(50); true } ?: false)
        suspend fun CoroutineScope.connect(p: Phone, open: MutableStateFlow<String?>, checked: MutableStateFlow<Int>, asks: MutableStateFlow<Int> = MutableStateFlow(0)) =
          async { runCatching { LiveSync(p.engine, p.hub.live(), open, { 300_000 }).run(asks) { checked.value++ } }.exceptionOrNull() }

        val openB = MutableStateFlow<String?>(null); val openA = MutableStateFlow<String?>(null)
        val upB = MutableStateFlow(0); val upA = MutableStateFlow(0)
        val missed = "missed ${System.nanoTime()}"
        a.engine.send(chatId, missed)
        val liveB = connect(b, openB, upB); val liveA = connect(a, openA, upA)
        withTimeout(15_000) { upA.first { it > 0 }; upB.first { it > 0 } }
        eventually("a message from before") { b.store.visible(chatId).any { it.body == missed } }

        val texts = List(5) { "live $it ${System.nanoTime()}" }
        texts.forEach { a.engine.send(chatId, it) }
        eventually("every message") { b.store.visible(chatId).map { it.body }.containsAll(texts) }
        assertEquals("shown once, in order", texts, b.store.visible(chatId).sortedBy { it.cursor }.map { it.body }.filter { it in texts })
        assertEquals("no doubles of my own", texts, a.store.visible(chatId).sortedBy { it.cursor }.map { it.body }.filter { it in texts })
        a.engine.react(a.store.visible(chatId).last { it.body == texts.last() }, "\uD83D\uDC4D")
        eventually("a reaction") { b.store.reactions.keys.any { (m, _) -> m == b.store.visible(chatId).last { it.body == texts.last() }.serverId } }

        val newest = a.store.visible(chatId).last { it.body == texts.last() }.cursor!!
        assertTrue(a.store.chats.getValue(chatId).othersReadCursor < newest)
        openB.value = chatId; b.engine.markRead(chatId) // as AppContainer.enterChat does
        eventually("the read tick") { a.store.chats.getValue(chatId).othersReadCursor >= newest }

        a.engine.sendTyping(chatId, true)
        eventually("typing") { a.id.deviceId in b.engine.typing.chats.value[chatId].orEmpty() }
        a.engine.sendTyping(chatId, false)
        eventually("the end of typing") { b.engine.typing.chats.value.isEmpty() }

        val call = a.hub.startCall(chatId)
        eventually("the ring") { b.engine.incomingCall.value?.id == call.id }
        assertEquals(a.id.deviceId, b.engine.incomingCall.value!!.from.deviceId)
        a.hub.endCall(call.id)
        eventually("the end of the ring") { b.engine.incomingCall.value == null }

        eventually("online") { a.engine.peers.value.byDevice(b.id.deviceId)?.online == true }
        liveB.cancel(); liveB.join()
        // The hub shows a phone as online for 45 s after its last sign of life. With the socket still open it would stay online.
        eventually("offline after goodbye", 60_000) { a.engine.peers.value.byDevice(b.id.deviceId)?.online == false }

        // Back again: what came meanwhile is there; then the device is switched off.
        val away = "while away ${System.nanoTime()}"
        a.engine.send(chatId, away)
        upB.value = 0
        val again = connect(b, openB, upB)
        withTimeout(15_000) { upB.first { it > 0 } }
        eventually("a message from the pause") { b.store.visible(chatId).any { it.body == away } }
        b.flows.disableDevice(b.id.deviceId)
        val end = withTimeout(10_000) { again.await() }
        assertEquals(LiveEnd.SignedOut, (end as LiveEnded).why)
        b.hub.enableDevice(b.id.deviceId)
        liveA.cancel()
      } finally {
        runCatching { b.flows.signOut() }
      }
    } finally {
      a.flows.signOut()
    }
  }

  private companion object { const val CHAT = "LinkWell live check"; const val LOST = "LinkWell live check, lost phone"; const val LIVE = "LinkWell live check, socket" }
}
