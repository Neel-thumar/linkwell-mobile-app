package com.linkwell.app.push

import com.linkwell.core.hub.PushApi
import com.linkwell.core.hub.PushStatusDto
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Google's side of push. */
interface PushSource {
  suspend fun token(): String
  /** After this the old token rings nobody, whoever still has it. Needs the internet. */
  suspend fun delete()
}

/** Survives the end of the app and signing out. Holds no token, only a fingerprint of it. */
interface PushMemory {
  /** The sign-in the hub has a token for. Written before the hub is told, so a cut-off request is not forgotten. */
  var registeredFor: String?
  var fingerprint: String?
  /** Google has made a token for this phone that was not deleted. */
  var hasToken: Boolean
  /** The sign-in the token belongs to is over: delete it before anything else. */
  var dropPending: Boolean
}

/**
 * The life of this phone's push token. The rule: a token never rings the phone for an account that left it. So the end of a
 * sign-in deletes the token at Google, which also works when the hub cannot be reached or has thrown the phone out; a deletion that
 * fails is remembered and comes first next time. Never logs or stores the token.
 */
class PushTokens(private val source: PushSource, private val memory: PushMemory) {
  private val lock = Mutex()

  /**
   * Makes the hub's record right for the sign-in [who]. [allowed] false (Android shows nothing of this app): the hub gets no
   * token, so a caller learns that nobody can be reached instead of ringing a silent phone. [still]: is [who] still signed in?
   * Throws when Google or the hub cannot be reached; call it again later.
   */
  suspend fun settle(who: String, api: PushApi, allowed: Boolean, still: () -> Boolean): PushStatusDto = lock.withLock {
    if (memory.dropPending || (memory.registeredFor != null && memory.registeredFor != who)) forget()
    val status = api.pushStatus()
    if (!status.enabled) return@withLock status
    if (!allowed) {
      if (status.registered) api.removePush()
      memory.registeredFor = null; memory.fingerprint = null
      return@withLock status.copy(registered = false)
    }
    memory.hasToken = true
    val token = source.token()
    val print = fingerprint(token)
    if (!still()) memory.dropPending = true
    else if (!status.registered || memory.registeredFor != who || memory.fingerprint != print) {
      memory.registeredFor = who
      api.registerPush(token)
      memory.fingerprint = print
    }
    // Signed out while the request was on its way: the sign-out may have found nothing to delete yet.
    if (memory.dropPending || !still()) { memory.dropPending = true; forget(); return@withLock status.copy(registered = false) }
    status.copy(registered = true)
  }

  /** Is a push that arrives now meant for the sign-in [who]? The hub may not know yet that the one before it is over. */
  fun belongsTo(who: String) = !memory.dropPending && memory.registeredFor == who

  /** The sign-in is over. Remembered at once; [finishDrop] does it. */
  fun end() { if (memory.hasToken) memory.dropPending = true }

  /** Deletes a token whose sign-in is over. True when there is nothing left to do. */
  suspend fun finishDrop(): Boolean = lock.withLock {
    if (memory.dropPending) runCatching { forget() }
    !memory.dropPending
  }

  private suspend fun forget() {
    memory.dropPending = true
    if (memory.hasToken) source.delete()
    memory.hasToken = false; memory.registeredFor = null; memory.fingerprint = null
    memory.dropPending = false
  }

  private fun fingerprint(token: String) = MessageDigest.getInstance("SHA-256").digest(token.encodeToByteArray()).joinToString("") { "%02x".format(it) }
}
