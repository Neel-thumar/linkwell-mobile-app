package com.linkwell.app.data

import com.linkwell.core.account.Identity
import com.linkwell.core.chat.ChatKeys
import com.linkwell.core.crypto.Enc1Key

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

  fun save(id: Identity) {
    secure.put("server", id.server)
    secure.put("deviceId", id.deviceId)
    secure.put("deviceName", id.deviceName)
    secure.put("token", id.token)
    secure.put("username", id.username)
    // With an app token the password is never kept (null removes an old one).
    secure.put("password", id.password)
    secure.put("appToken", id.appToken)
  }
}

/** Chat encryption keys, one secure entry per chat. */
class SecureChatKeys(private val secure: SecureStore) : ChatKeys {
  override suspend fun key(chatId: String): Enc1Key? = secure.get(PREFIX + chatId)?.let(Enc1Key::parse)
  override suspend fun history(chatId: String): List<Enc1Key> {
    val old = secure.get(OLD + chatId)?.split(',')?.mapNotNull { Enc1Key.parse(it) }.orEmpty()
    return (listOfNotNull(key(chatId)) + old).distinctBy { it.keyId }
  }
  override suspend fun save(chatId: String, key: Enc1Key) {
    val before = history(chatId)
    if (before.firstOrNull()?.keyId == key.keyId) return
    // The new key becomes current; every earlier key moves to the history so old messages stay readable.
    secure.put(OLD + chatId, before.filter { it.keyId != key.keyId }.joinToString(",") { it.encoded }.ifEmpty { null })
    secure.put(PREFIX + chatId, key.encoded)
  }
  override suspend fun all(): Map<String, Enc1Key> =
    secure.keys(PREFIX).mapNotNull { k -> secure.get(k)?.let(Enc1Key::parse)?.let { k.removePrefix(PREFIX) to it } }.toMap()

  private companion object { const val PREFIX = "chatkey:"; const val OLD = "chatkeyold:" }
}

/** Agent room tokens (`lwa_`), one secure entry per room. */
class SecureAgentTokens(private val secure: SecureStore) : com.linkwell.core.agent.AgentTokens {
  override suspend fun token(roomKey: String): String? = secure.get(PREFIX + roomKey)
  override suspend fun save(roomKey: String, token: String) = secure.put(PREFIX + roomKey, token)
  override suspend fun remove(roomKey: String) = secure.put(PREFIX + roomKey, null)

  private companion object { const val PREFIX = "agenttoken:" }
}
