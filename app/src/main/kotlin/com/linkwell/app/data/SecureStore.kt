package com.linkwell.app.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where the AES keys that protect [SecureStore] live. A seam for tests: the real one is the Android Keystore. */
internal interface MasterKeys {
  /** Null when there is no such key, or when the Keystore says so in a bad moment: the two look the same. */
  fun find(alias: String): SecretKey?
  fun create(alias: String): SecretKey
}

/**
 * Small key-value store whose values are encrypted with an AES key that lives
 * in the Android Keystore (it never leaves the secure hardware). Holds the
 * device token, the app session token (or, for older hubs, the password) and chat keys. Excluded from backups
 * (res/xml/backup_rules.xml), because the Keystore key cannot be restored.
 *
 * Chat keys here are the only copy, so nothing that cannot be read right now is ever destroyed: a master key
 * that seems missing is never made again under its name while values need it (new values then use the next
 * name, and carry its number), and [putAll] can move an unreadable value aside instead of replacing it.
 */
class SecureStore internal constructor(private val prefs: SharedPreferences, private val masters: MasterKeys) {
  constructor(context: Context) : this(context.getSharedPreferences("secure", Context.MODE_PRIVATE), AndroidMasterKeys)

  fun put(name: String, value: String?) {
    val editor = prefs.edit()
    if (value == null) editor.remove(name) else editor.putString(name, encrypt(value))
    editor.apply()
  }

  /**
   * Writes several values together: all of them or, when encrypting or saving fails, none (throws).
   * [keepUnreadable]: a value to be replaced that cannot be decrypted now is moved aside, see [kept].
   */
  fun putAll(values: Map<String, String?>, keepUnreadable: Boolean = false) {
    val ready = values.mapValues { (_, v) -> v?.let(::encrypt) }
    val editor = prefs.edit()
    for ((name, v) in ready) {
      val before = prefs.getString(name, null)
      if (keepUnreadable && before != null && get(name) == null) editor.putString(KEPT + name + ":" + before.hashCode().toUInt(), before)
      if (v == null) editor.remove(name) else editor.putString(name, v)
    }
    check(editor.commit()) { "Couldn't save on this phone" }
  }

  /** Values of [name] that were moved aside unread and can be read now. */
  fun kept(name: String): List<String> = keys(KEPT + name + ":").mapNotNull(::get)

  fun get(name: String): String? = prefs.getString(name, null)?.let { runCatching { decrypt(it) }.getOrNull() }

  /** True when there is an entry, even one that cannot be decrypted right now. */
  fun has(name: String): Boolean = prefs.contains(name)

  fun keys(prefix: String): List<String> = prefs.all.keys.filter { it.startsWith(prefix) }

  fun clear() { prefs.edit().clear().commit() }

  // A stored value is base64(iv + ciphertext); one made with a later master key starts with its number and ":".

  private fun encrypt(plain: String): String {
    val n = writer()
    val out = withKey(n) { key ->
      val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key) }
      cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    }
    return (if (n == 1) "" else "$n:") + Base64.getEncoder().encodeToString(out)
  }

  private fun decrypt(stored: String): String {
    val all = Base64.getDecoder().decode(stored.substringAfter(':'))
    return withKey(numberOf(stored)) { key ->
      val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, all, 0, 12)) }
      String(cipher.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
    }
  }

  private fun numberOf(stored: String): Int = if (':' in stored) stored.substringBefore(':').toInt() else 1
  private fun alias(n: Int) = if (n == 1) ALIAS else "${ALIAS}_$n"

  /** Handles to the Keystore keys (not the keys themselves). Opening the Keystore for every value cost more than the decryption. */
  private val handles = ConcurrentHashMap<Int, SecretKey>()
  /** Master keys that stayed missing after several looks: not waited for again in this run. */
  private val missing = ConcurrentHashMap.newKeySet<Int>()

  private fun <T> withKey(n: Int, block: (SecretKey) -> T): T {
    handles[n]?.let { held -> runCatching { return block(held) } } // a stale handle: open it again once
    val key = checkNotNull(masters.find(alias(n))) { "The phone's key store is not available" }
    return block(key).also { handles[n] = key }
  }

  /** The number of the master key for new values. Creates one only under a name no stored value depends on. */
  @Synchronized
  private fun writer(): Int {
    var n = 1
    while (true) {
      if (handles.containsKey(n) || look(n)) return n
      if (prefs.all.values.none { it is String && numberOf(it) == n }) {
        handles[n] = masters.create(alias(n))
        return n
      }
      n++
    }
  }

  private fun look(n: Int): Boolean {
    val needed = n !in missing && prefs.all.values.any { it is String && numberOf(it) == n }
    repeat(if (needed) 4 else 1) { turn ->
      if (turn > 0) Thread.sleep(100L * turn)
      masters.find(alias(n))?.let { handles[n] = it; missing -= n; return true }
    }
    missing += n
    return false
  }

  private companion object {
    const val ALIAS = "linkwell_secure_store"
    const val TRANSFORM = "AES/GCM/NoPadding"
    const val KEPT = "kept:"
  }
}

private object AndroidMasterKeys : MasterKeys {
  override fun find(alias: String): SecretKey? {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    return (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
  }

  override fun create(alias: String): SecretKey {
    val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    gen.init(
      KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build(),
    )
    return gen.generateKey()
  }
}
