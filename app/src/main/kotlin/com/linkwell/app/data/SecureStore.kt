package com.linkwell.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small key-value store whose values are encrypted with an AES key that lives
 * in the Android Keystore (it never leaves the secure hardware). Holds the
 * device token, the app session token (or, for older hubs, the password) and chat keys. Excluded from backups
 * (res/xml/backup_rules.xml), because the Keystore key cannot be restored.
 */
class SecureStore(context: Context) {
  private val prefs = context.getSharedPreferences("secure", Context.MODE_PRIVATE)

  fun put(name: String, value: String?) {
    val editor = prefs.edit()
    if (value == null) editor.remove(name) else editor.putString(name, encrypt(value))
    editor.apply()
  }

  /** Writes several values together: all of them or, when encrypting or saving fails, none (throws). */
  fun putAll(values: Map<String, String?>) {
    val ready = values.mapValues { (_, v) -> v?.let(::encrypt) }
    val editor = prefs.edit()
    for ((name, v) in ready) if (v == null) editor.remove(name) else editor.putString(name, v)
    check(editor.commit()) { "Couldn't save on this phone" }
  }

  fun get(name: String): String? = prefs.getString(name, null)?.let { runCatching { decrypt(it) }.getOrNull() }

  /** True when there is an entry, even one that cannot be decrypted right now. */
  fun has(name: String): Boolean = prefs.contains(name)

  fun keys(prefix: String): List<String> = prefs.all.keys.filter { it.startsWith(prefix) }

  fun clear() = prefs.edit().clear().apply()

  private fun encrypt(plain: String): String = withKey { key ->
    val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key) }
    val out = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    Base64.encodeToString(out, Base64.NO_WRAP)
  }

  private fun decrypt(stored: String): String = withKey { key ->
    val all = Base64.decode(stored, Base64.NO_WRAP)
    val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, all, 0, 12)) }
    String(cipher.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
  }

  /** The handle to the Keystore key (not the key itself). Opening the Keystore for every value cost more than the decryption. */
  @Volatile private var handle: SecretKey? = null

  private fun <T> withKey(block: (SecretKey) -> T): T {
    val held = handle
    if (held != null) runCatching { return block(held) } // a stale handle: open it again once
    return block(key().also { handle = it })
  }

  @Synchronized
  private fun key(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
    val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    gen.init(
      KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build(),
    )
    return gen.generateKey()
  }

  private companion object {
    const val ALIAS = "linkwell_secure_store"
    const val TRANSFORM = "AES/GCM/NoPadding"
  }
}
