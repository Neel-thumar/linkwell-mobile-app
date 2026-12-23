package com.linkwell.core.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts one shared file with its own fresh key, before it leaves the phone.
 * AES-256-GCM like [Enc1Key], but over bytes: output = iv(12) + ciphertext + tag(16).
 * The key travels only inside the (encrypted) chat message, never to the hub.
 */
object FileCrypto {
  /** Bytes added to a file by [encrypt] (IV and tag): the hub is told the encrypted size. */
  const val OVERHEAD = 12 + 16
  private const val TAG_BITS = 128
  private val random = SecureRandom()
  private val b64 = Base64.getUrlEncoder().withoutPadding()
  private val b64d = Base64.getUrlDecoder()

  class Encrypted(val bytes: ByteArray, /** base64url key, goes in the message. */ val key: String, /** hex SHA-256 of [bytes]. */ val sha256: String)

  fun newKey(): String = b64.encodeToString(ByteArray(32).also { random.nextBytes(it) })

  /** Encrypts [plain] with [key] (a fresh one if null). */
  fun encrypt(plain: ByteArray, key: String = newKey()): Encrypted {
    val iv = ByteArray(12).also { random.nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(b64d.decode(key), "AES"), GCMParameterSpec(TAG_BITS, iv))
    // Written in place: a 25 MB file must not exist three times in memory.
    val out = ByteArray(iv.size + cipher.getOutputSize(plain.size))
    iv.copyInto(out)
    val n = cipher.doFinal(plain, 0, plain.size, out, iv.size)
    check(iv.size + n == out.size)
    return Encrypted(out, key, sha256Hex(out))
  }

  /** The plain bytes, or null if [data] is damaged, truncated or [key] is wrong. */
  fun decrypt(data: ByteArray, key: String): ByteArray? = runCatching {
    require(data.size > OVERHEAD - 1)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(b64d.decode(key), "AES"), GCMParameterSpec(TAG_BITS, data, 0, 12))
    cipher.doFinal(data, 12, data.size - 12)
  }.getOrNull()

  fun sha256Hex(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
