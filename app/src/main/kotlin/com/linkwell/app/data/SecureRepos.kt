package com.linkwell.app.data

import com.linkwell.core.account.Identity
import com.linkwell.core.account.InviteStore
import com.linkwell.core.account.SavedInvite
import com.linkwell.core.account.SignUpTokens
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.crypto.Enc1Key
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Saves and loads this phone's [Identity] in the [SecureStore]. */
class IdentityRepository(private val secure: SecureStore) {
  /** True when an identity is stored, even one that [load] cannot read. */
  val exists: Boolean get() = secure.has("token")

  /** Call off the main thread: when an identity is there but cannot be read, this waits a moment and looks again. */
  fun load(): Identity? {
    if (!secure.has("token")) return null
    for (pause in listOf(100L, 300L, 600L, 1_000L)) {
      // All of it: an identity without its app token would look like a phone added by QR.
      if (NAMES.none { secure.has(it) && secure.get(it) == null }) return read()
      Thread.sleep(pause)
    }
    return read()
  }

  private fun read(): Identity? {
    val token = secure.get("token") ?: return null
    return Identity(
      server = secure.get("server") ?: return null,
      deviceId = secure.get("deviceId") ?: return null,
      deviceName = secure.get("deviceName").orEmpty(),
      token = token,
      username = secure.get("username").orEmpty(),
      password = secure.get("password"),
      appToken = secure.get("appToken"),
      linked = secure.get("linked") != null,
      viaGoogle = secure.get("viaGoogle") != null,
    )
  }

  /** All values or none, so a kill or a Keystore failure never leaves half of an old and half of a new identity. */
  fun save(id: Identity) = secure.putAll(mapOf(
    "server" to id.server,
    "deviceId" to id.deviceId,
    "deviceName" to id.deviceName,
    "token" to id.token,
    "username" to id.username,
    // With an app token the password is never kept (null removes an old one).
    "password" to id.password,
    "appToken" to id.appToken,
    "linked" to if (id.linked) "1" else null,
    "viaGoogle" to if (id.viaGoogle) "1" else null,
  ))

  private companion object { val NAMES = listOf("server", "deviceId", "deviceName", "token", "username", "password", "appToken") }
}

/** Chat encryption keys, one secure entry per chat. Read ones stay in memory: every send, sync and page needs them. */
class SecureChatKeys(private val secure: SecureStore) : ChatKeys {
  /** [unread]: something is stored for this chat that cannot be decrypted right now. */
  private class Entry(val current: Enc1Key?, val all: List<Enc1Key>, val unread: Boolean)
  private val cache = ConcurrentHashMap<String, Entry>()
  private val writing = Mutex()

  private val _version = MutableStateFlow(0)
  /** Goes up when any chat got a key, so a screen can react (see AppContainer.hasKey). */
  val version: StateFlow<Int> = _version.asStateFlow()

  private suspend fun entry(chatId: String): Entry = cache[chatId] ?: withContext(Dispatchers.IO) {
    val stored = secure.get(PREFIX + chatId)
    val older = secure.get(OLD + chatId)
    val current = stored?.let(Enc1Key::parse)
    // Entries that were moved aside unread, and can be read (again).
    val kept = secure.kept(PREFIX + chatId) + secure.kept(OLD + chatId)
    val all = (listOfNotNull(current) + (listOfNotNull(older) + kept).flatMap { it.split(',') }.mapNotNull { Enc1Key.parse(it) }).distinctBy { it.keyId }
    val unread = (stored == null && secure.has(PREFIX + chatId)) || (older == null && secure.has(OLD + chatId))
    // Never remember a missing key or a failed decryption: the next look may find it.
    Entry(current, all, unread).also { if (current != null && !unread) cache[chatId] = it }
  }

  override suspend fun key(chatId: String): Enc1Key? = entry(chatId).current
  override suspend fun history(chatId: String): List<Enc1Key> = entry(chatId).all

  /** The new key becomes current; every earlier key moves to the history so old messages stay readable. */
  override suspend fun save(chatId: String, key: Enc1Key) = change(chatId) { now ->
    if (now.current?.keyId == key.keyId) return@change
    write(chatId, key, now.all.filter { it.keyId != key.keyId })
  }

  override suspend fun saveOlder(chatId: String, key: Enc1Key) = change(chatId) { now ->
    when {
      now.all.any { it.keyId == key.keyId } && now.current != null -> Unit
      now.current != null -> write(chatId, now.current, now.all.drop(1) + key)
      // There is a current key, only not readable right now: it must stay the current one.
      secure.has(PREFIX + chatId) -> write(chatId, null, now.all.filter { it.keyId != key.keyId } + key)
      else -> write(chatId, key, now.all.filter { it.keyId != key.keyId })
    }
  }

  private suspend fun change(chatId: String, block: (Entry) -> Unit) = withContext(Dispatchers.IO) {
    writing.withLock {
      var now = entry(chatId)
      for (pause in listOf(100L, 300L, 600L)) { if (!now.unread) break; delay(pause); now = entry(chatId) }
      block(now)
    }
  }

  /** [current] null: leaves that entry alone. What cannot be read is moved aside, never overwritten: these keys are the only copy. */
  private fun write(chatId: String, current: Enc1Key?, older: List<Enc1Key>) {
    val values = mutableMapOf(OLD + chatId to older.joinToString(",") { it.encoded }.ifEmpty { null })
    if (current != null) values[PREFIX + chatId] = current.encoded
    secure.putAll(values, keepUnreadable = true)
    cache.remove(chatId)
    _version.update { it + 1 }
  }

  override suspend fun all(): Map<String, Enc1Key> = withContext(Dispatchers.IO) {
    secure.keys(PREFIX).mapNotNull { k -> k.removePrefix(PREFIX).let { id -> key(id)?.let { id to it } } }.toMap()
  }

  override suspend fun remove(chatId: String) = withContext(Dispatchers.IO) {
    writing.withLock {
      secure.putAll(listOf(PREFIX, OLD, PENDING).associate { it + chatId to null })
      cache.remove(chatId)
      _version.update { it + 1 }
    }
  }

  // Only the id: the key itself is in the history, so losing this costs nothing but the settling.
  override suspend fun pendingKeyId(chatId: String): String? = if (secure.has(PENDING + chatId)) withContext(Dispatchers.IO) { secure.get(PENDING + chatId) } else null
  override suspend fun setPendingKeyId(chatId: String, keyId: String?) {
    if (keyId == null && !secure.has(PENDING + chatId)) return
    withContext(Dispatchers.IO) { secure.putAll(mapOf(PENDING + chatId to keyId)) }
  }

  /** Drops the keys held in memory (sign-out; the stored ones go with [SecureStore.clear]). */
  fun forget() { cache.clear(); _version.update { it + 1 } }

  private companion object { const val PREFIX = "chatkey:"; const val OLD = "chatkeyold:"; const val PENDING = "chatkeynew:" }
}

/** Invites this phone made, to show the same code again. The token lets people in, so it is stored like a key. */
class SecureInvites(private val secure: SecureStore) : InviteStore {
  override suspend fun get(chatId: String): SavedInvite? = withContext(Dispatchers.IO) {
    val p = secure.get(PREFIX + chatId)?.split('|') ?: return@withContext null
    if (p.size != 3) null else SavedInvite(p[0], p[1].toLongOrNull() ?: 0, p[2] == "1")
  }

  override suspend fun put(chatId: String, invite: SavedInvite?) = withContext(Dispatchers.IO) {
    secure.put(PREFIX + chatId, invite?.let { "${it.token}|${it.expiresAt}|${if (it.solo) 1 else 0}" })
  }

  private companion object { const val PREFIX = "invite:" }
}

/** Tokens of open sign-up invites, one secure entry per invite: each lets one new person in. */
class SecureSignUpTokens(private val secure: SecureStore) : SignUpTokens {
  override suspend fun ids(): Set<String> = secure.keys(PREFIX).mapTo(HashSet()) { it.removePrefix(PREFIX) }
  override suspend fun get(inviteId: String): String? = withContext(Dispatchers.IO) { secure.get(PREFIX + inviteId) }
  override suspend fun put(inviteId: String, token: String?) = withContext(Dispatchers.IO) { secure.put(PREFIX + inviteId, token) }

  private companion object { const val PREFIX = "signup:" }
}

/** Agent room tokens (`lwa_`), one secure entry per room. */
class SecureAgentTokens(private val secure: SecureStore) : com.linkwell.core.agent.AgentTokens {
  override suspend fun token(roomKey: String): String? = secure.get(PREFIX + roomKey)
  override suspend fun save(roomKey: String, token: String) = secure.put(PREFIX + roomKey, token)
  override suspend fun remove(roomKey: String) = secure.put(PREFIX + roomKey, null)

  private companion object { const val PREFIX = "agenttoken:" }
}
