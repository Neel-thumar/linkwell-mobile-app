package com.linkwell.app.data

import android.content.SharedPreferences
import com.linkwell.core.account.Identity
import com.linkwell.core.account.Leftover
import com.linkwell.core.account.LeftoverStore

/** Whose chats this phone holds. No secrets: the hub proves the rest when the person signs in. */
data class Owner(val server: String?, val deviceId: String, val deviceName: String, val username: String?)

/**
 * This phone holds chats, but its sign-in cannot be read right now (a bad moment of Android's key store, or
 * it is gone for good). Not "signed out". [username] and [server] are null when this phone does not know them.
 * [canSignIn] false: nobody can prove whose chats these are, so all that is left is waiting or erasing.
 */
data class UnreadableSignIn(val username: String?, val server: String?, val canSignIn: Boolean)

/** Creating an account or using another phone's code is refused while this phone still holds somebody's chats ([UnreadableSignIn]). */
class PhoneHasChatsException : Exception("This phone still has chats. Sign in with their account, or erase this phone first.")

/**
 * A note in plain preferences of who the local data belongs to, next to the encrypted identity. Also
 * remembers a sign-out that was cut off, so that half-erased data is never mistaken for an unreadable sign-in.
 */
class PhoneOwner(private val prefs: SharedPreferences) {
  fun note(id: Identity) {
    if (read() == Owner(id.server, id.deviceId, id.deviceName, id.username)) return
    prefs.edit().putString("server", id.server).putString("deviceId", id.deviceId).putString("deviceName", id.deviceName).putString("username", id.username).apply()
  }

  fun read(): Owner? = prefs.getString("deviceId", null)?.let {
    Owner(prefs.getString("server", null), it, prefs.getString("deviceName", null).orEmpty(), prefs.getString("username", null)?.ifBlank { null })
  }

  /** Saved before the first thing is erased, and gone with the last one ([clear]). */
  fun startErasing() { check(prefs.edit().putString(ERASING, "1").commit()) { "Couldn't save on this phone" } }
  val erasing: Boolean get() = prefs.contains(ERASING)
  fun clear() { prefs.edit().clear().commit() }

  /**
   * Whose data is here when no identity could be read. Null: nobody's, the phone is signed out.
   * [hasSignIn]: an encrypted identity is there, only not readable. [myDeviceId]: from my own stored messages,
   * for data older than this note.
   */
  fun unreadable(hasSignIn: Boolean, hasChats: Boolean, myDeviceId: String?): Owner? {
    if (!hasSignIn && !hasChats) return null
    return read() ?: Owner(null, myDeviceId.orEmpty(), "", null)
  }

  private companion object { const val ERASING = "erasing" }
}

val Owner.known: Boolean get() = deviceId.isNotEmpty()

/** Things made on the hub for a set-up that was not finished; see AccountFlows.tidy. */
class SavedLeftovers(private val prefs: SharedPreferences) : LeftoverStore {
  override suspend fun all(): List<Leftover> = prefs.all.mapNotNull { (id, v) ->
    val (kind, until) = (v as? String)?.split('|')?.takeIf { it.size == 2 } ?: return@mapNotNull null
    Leftover(id, Leftover.Kind.entries.firstOrNull { it.name == kind } ?: return@mapNotNull null, until.toLongOrNull() ?: 0)
  }

  override suspend fun put(leftover: Leftover) { prefs.edit().putString(leftover.id, "${leftover.kind.name}|${leftover.until}").apply() }
  override suspend fun remove(id: String) { prefs.edit().remove(id).apply() }
  fun clear() { prefs.edit().clear().apply() }
}
