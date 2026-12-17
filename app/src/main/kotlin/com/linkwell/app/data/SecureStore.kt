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

  fun get(name: String): String? = prefs.getString(name, null)?.let { runCatching { decrypt(it) }.getOrNull() }

  fun keys(prefix: String): List<String> = prefs.all.keys.filter { it.startsWith(prefix) }

  fun clear() = prefs.edit().clear().apply()

  private fun encrypt(plain: String): String {
    val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
    val out = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    return Base64.encodeToString(out, Base64.NO_WRAP)
  }

  private fun decrypt(stored: String): String {
    val all = Base64.decode(stored, Base64.NO_WRAP)
    val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12)) }
    return String(cipher.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
  }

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
