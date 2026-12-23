package com.linkwell.app.data

import com.linkwell.core.account.Identity
import com.linkwell.core.account.InviteStore
import com.linkwell.core.account.SavedInvite
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.crypto.Enc1Key
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Saves and loads this phone's [Identity] in the [SecureStore]. */
class IdentityRepository(private val secure: SecureStore) {
  fun load(): Identity? {
    val token = secure.get("token") ?: return null
    return Identity(
      server = secure.get("server") ?: return null,
      deviceId = secure.get("deviceId") ?: return null,
      deviceName = secure.get("deviceName").orEmpty(),
      token = token,
      username = secure.get("username").orEmpty(),
      password = secure.get("password"),
      appToken = secure.get("appToken"),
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
  ))
}

/** Chat encryption keys, one secure entry per chat. Read ones stay in memory: every send, sync and page needs them. */
class SecureChatKeys(private val secure: SecureStore) : ChatKeys {
  private class Entry(val current: Enc1Key?, val all: List<Enc1Key>)
  private val cache = ConcurrentHashMap<String, Entry>()
  private val writing = Mutex()

  private val _version = MutableStateFlow(0)
  /** Goes up when any chat got a key, so a screen can react (see AppContainer.hasKey). */
  val version: StateFlow<Int> = _version.asStateFlow()

  private suspend fun entry(chatId: String): Entry = cache[chatId] ?: withContext(Dispatchers.IO) {
    val stored = secure.get(PREFIX + chatId)
    val older = secure.get(OLD + chatId)
    val current = stored?.let(Enc1Key::parse)
    val all = (listOfNotNull(current) + older?.split(',')?.mapNotNull { Enc1Key.parse(it) }.orEmpty()).distinctBy { it.keyId }
    val readAll = (stored != null) == secure.has(PREFIX + chatId) && (older != null) == secure.has(OLD + chatId)
    // Never remember a missing key or a failed decryption: the next look may find it.
    Entry(current, all).also { if (current != null && readAll) cache[chatId] = it }
  }

  override suspend fun key(chatId: String): Enc1Key? = entry(chatId).current
  override suspend fun history(chatId: String): List<Enc1Key> = entry(chatId).all

  /** The new key becomes current; every earlier key moves to the history so old messages stay readable. */
  override suspend fun save(chatId: String, key: Enc1Key) = change(chatId) { now ->
    if (now.current?.keyId == key.keyId) null else listOf(key) + now.all.filter { it.keyId != key.keyId }
  }

  override suspend fun saveOlder(chatId: String, key: Enc1Key) = change(chatId) { now ->
    if (now.current == null) listOf(key) + now.all else if (now.all.any { it.keyId == key.keyId }) null else now.all + key
  }

  /** [next]: all keys, current first; null = nothing to do. */
  private suspend fun change(chatId: String, next: (Entry) -> List<Enc1Key>?) = withContext(Dispatchers.IO) {
    writing.withLock {
      val keys = next(entry(chatId)) ?: return@withLock
      secure.putAll(mapOf(PREFIX + chatId to keys.first().encoded, OLD + chatId to keys.drop(1).joinToString(",") { it.encoded }.ifEmpty { null }))
      cache[chatId] = Entry(keys.first(), keys)
      _version.update { it + 1 }
    }
  }

  override suspend fun all(): Map<String, Enc1Key> = withContext(Dispatchers.IO) {
    secure.keys(PREFIX).mapNotNull { k -> k.removePrefix(PREFIX).let { id -> key(id)?.let { id to it } } }.toMap()
  }

  /** Drops the keys held in memory (sign-out; the stored ones go with [SecureStore.clear]). */
  fun forget() { cache.clear(); _version.update { it + 1 } }

  private companion object { const val PREFIX = "chatkey:"; const val OLD = "chatkeyold:" }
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

/** Agent room tokens (`lwa_`), one secure entry per room. */
class SecureAgentTokens(private val secure: SecureStore) : com.linkwell.core.agent.AgentTokens {
  override suspend fun token(roomKey: String): String? = secure.get(PREFIX + roomKey)
  override suspend fun save(roomKey: String, token: String) = secure.put(PREFIX + roomKey, token)
  override suspend fun remove(roomKey: String) = secure.put(PREFIX + roomKey, null)

  private companion object { const val PREFIX = "agenttoken:" }
}
