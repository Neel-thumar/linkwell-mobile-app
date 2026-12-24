package com.linkwell.core.account

/**
 * An invitation for one new person to make an account: works once, until [expiresAt] (ISO time).
 * [link] opens an account, so it is made to be sent to that person, but never logged, saved unencrypted or put into a navigation
 * key; not a data class for that reason. Null: this phone does not have it (the hub gives the token only to the phone that made it).
 */
class SignUpInvite(val id: String, val createdAt: String, val expiresAt: String, val server: String, val link: String?)

/** [open]: the ones that still work. [limit]: people this account may invite in total, 0 = inviting is off; [remaining]: how many more now. */
class SignUpInvites(val open: List<SignUpInvite>, val limit: Int, val remaining: Int)

/** Keeps the tokens of open sign-up invites, by invite id, so a link can be shown again. They are secrets: store them encrypted. */
interface SignUpTokens {
  suspend fun ids(): Set<String>
  suspend fun get(inviteId: String): String?
  suspend fun put(inviteId: String, token: String?)
}

internal class MemorySignUpTokens : SignUpTokens {
  private val map = java.util.concurrent.ConcurrentHashMap<String, String>()
  override suspend fun ids() = map.keys.toSet()
  override suspend fun get(inviteId: String) = map[inviteId]
  override suspend fun put(inviteId: String, token: String?) { if (token == null) map.remove(inviteId) else map[inviteId] = token }
}
