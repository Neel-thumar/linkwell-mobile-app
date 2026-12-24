package com.linkwell.app.push

import com.linkwell.core.hub.PushApi
import com.linkwell.core.hub.PushStatusDto
import com.linkwell.core.hub.PushTestResponse
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PushTokensTest {
  private val log = mutableListOf<String>()

  /** Like Google: a deleted token is dead, the next one is new. */
  private inner class Google : PushSource {
    var number = 1
    var offline = false
    override suspend fun token(): String { if (offline) throw IOException(); return "token$number" }
    override suspend fun delete() { if (offline) throw IOException(); log += "delete token$number"; number++ }
  }

  private inner class Hub(val name: String = "") : PushApi {
    var token: String? = null
    var enabled = true
    var offline = false
    var onRegister: () -> Unit = {}
    override suspend fun pushStatus(): PushStatusDto { if (offline) throw IOException(); return PushStatusDto(enabled, token != null) }
    override suspend fun registerPush(token: String) { if (offline) throw IOException(); log += "put $name$token"; this.token = token; onRegister() }
    override suspend fun removePush() { log += "remove"; token = null }
    override suspend fun testPush() = PushTestResponse("sent")
    override suspend fun mute(channelId: String, until: String?) = Unit
    override suspend fun unmute(channelId: String) = Unit
  }

  private class Memory : PushMemory {
    override var registeredFor: String? = null
    override var fingerprint: String? = null
    override var hasToken = false
    override var dropPending = false
  }

  private val google = Google()
  private val hub = Hub()
  private val memory = Memory()
  /** A new object each time: the app may have been closed in between. */
  private val tokens get() = PushTokens(google, memory)
  private suspend fun settle(who: String = "me", at: Hub = hub, allowed: Boolean = true, still: () -> Boolean = { true }) = tokens.settle(who, at, allowed, still)

  @Test fun `registers after signing in and then only when something changed`() = runBlocking {
    assertTrue(settle().registered); settle(); settle()
    assertEquals(listOf("put token1"), log)
    google.number = 7; settle()
    assertEquals("Google gave a new one", listOf("put token1", "put token7"), log)
    hub.token = null; settle()
    assertEquals("the hub forgot it", listOf("put token1", "put token7", "put token7"), log)
  }

  @Test fun `nothing is kept that would show the token`() = runBlocking {
    settle()
    assertFalse("token1" in memory.fingerprint!!)
  }

  @Test fun `signing out kills the token, also offline and over a restart`() = runBlocking {
    settle(); log.clear()
    google.offline = true
    tokens.end(); assertFalse(tokens.finishDrop()); assertTrue(memory.dropPending)
    google.offline = false
    assertTrue(tokens.finishDrop()); assertEquals(listOf("delete token1"), log)
    tokens.end(); assertTrue(tokens.finishDrop()); assertEquals("once is enough", 1, log.size)
  }

  @Test fun `another account never gets the old token`() = runBlocking {
    settle("one"); log.clear()
    google.offline = true; tokens.end(); tokens.finishDrop()
    val other = Hub("other:")
    assertTrue(runCatching { settle("two", other) }.isFailure); assertNull("not before the old token is dead", other.token)
    google.offline = false; settle("two", other)
    assertEquals(listOf("delete token1", "put other:token2"), log)
  }

  @Test fun `a change of account that nobody announced is noticed`() = runBlocking {
    settle("one"); log.clear(); settle("two", Hub())
    assertEquals(listOf("delete token1", "put token2"), log)
  }

  @Test fun `signing out while the hub is being told leaves nothing behind`() = runBlocking {
    var signedIn = true
    hub.onRegister = { signedIn = false; tokens.end() }
    assertFalse(settle { signedIn }.registered)
    assertEquals(listOf("put token1", "delete token1"), log); assertFalse(memory.hasToken); assertNull(memory.registeredFor)
  }

  @Test fun `a sign-in that ended before the hub was told is not registered`() = runBlocking {
    settle { false }
    assertEquals(listOf("delete token1"), log); assertNull(hub.token)
  }

  @Test fun `a registration cut off halfway is remembered`() = runBlocking {
    hub.onRegister = { throw IOException() } // the hub has it, the answer got lost
    assertTrue(runCatching { settle() }.isFailure)
    hub.onRegister = {}; log.clear()
    settle(); assertEquals("said again, because nobody knows", listOf("put token1"), log)
    log.clear(); tokens.end(); tokens.finishDrop(); assertEquals(listOf("delete token1"), log)
  }

  @Test fun `with notifications off in Android the hub has no token`() = runBlocking {
    settle(); log.clear()
    assertFalse(settle(allowed = false).registered); assertEquals(listOf("remove"), log)
    settle(allowed = false); assertEquals("only once", listOf("remove"), log)
    settle(); assertEquals(listOf("remove", "put token1"), log)
  }

  @Test fun `a hub with push switched off gets nothing`() = runBlocking {
    hub.enabled = false; settle()
    assertEquals(emptyList<String>(), log); assertFalse(memory.hasToken)
  }

  @Test fun `a push for the account before is not for this one`() = runBlocking {
    assertFalse(tokens.belongsTo("me")); settle()
    assertTrue(tokens.belongsTo("me")); assertFalse(tokens.belongsTo("somebody else"))
    google.offline = true; tokens.end(); tokens.finishDrop()
    assertFalse("signed out, but Google does not know yet", tokens.belongsTo("me"))
  }
}
