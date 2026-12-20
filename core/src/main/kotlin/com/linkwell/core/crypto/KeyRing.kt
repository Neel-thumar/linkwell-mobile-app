package com.linkwell.core.crypto

/**
 * All enc1 keys one chat has had, newest first. Sending uses [current]; reading
 * picks the key by the message's `kid`, so messages from before a key change
 * stay readable. Keys are only ever added, never dropped.
 */
class KeyRing(val keys: List<Enc1Key>) {
  val current: Enc1Key? get() = keys.firstOrNull()
  fun forId(keyId: String?): Enc1Key? = keyId?.let { id -> keys.firstOrNull { it.keyId == id } }

  companion object {
    val EMPTY = KeyRing(emptyList())
    fun of(key: Enc1Key?) = if (key == null) EMPTY else KeyRing(listOf(key))
  }
}
