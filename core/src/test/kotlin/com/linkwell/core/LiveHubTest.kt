package com.linkwell.core

import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.Identity
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.Me
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.HubCapabilities
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.OkHttpHub
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
        refused("sending") { lost.engine.send(chatId, "after") }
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
        assertEquals("disabled", mine.flows.devices().single { it.id == lost.id.deviceId }.also { assertTrue(it.createdAt!!.startsWith("20")) }.status)
      } finally {
        lost.flows.signOut()
      }
    } finally {
      mine.flows.signOut()
    }
  }

  private companion object { const val CHAT = "LinkWell live check"; const val LOST = "LinkWell live check, lost phone" }
}
