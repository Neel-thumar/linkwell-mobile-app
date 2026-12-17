package com.linkwell.core.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The hub's optional client-side encryption "enc1" (see the hub's /llms.txt).
 * AES-256-GCM, fresh 12-byte IV, no AAD; output = base64url(iv + ciphertext + tag).
 * The server never sees keys; it only checks the envelope shape.
 */
class Enc1Key private constructor(private val bytes: ByteArray) {
  /** First 8 hex chars of SHA-256(key bytes). Tells which key encrypted a message. */
  val keyId: String = sha256(bytes).take(4).joinToString("") { "%02x".format(it) }

  /** The key as base64url without padding, the form that travels in QR codes. */
  val encoded: String get() = b64.encodeToString(bytes)

  fun encrypt(plain: String): String {
    val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(bytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
    return b64.encodeToString(iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
  }

  /** Returns null when the data is damaged or was made with another key. */
  fun decrypt(output: String): String? = runCatching {
    val all = b64d.decode(output)
    require(all.size > IV_BYTES)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(bytes, "AES"), GCMParameterSpec(TAG_BITS, all, 0, IV_BYTES))
    String(cipher.doFinal(all, IV_BYTES, all.size - IV_BYTES), Charsets.UTF_8)
  }.getOrNull()

  companion object {
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()
    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private val b64d = Base64.getUrlDecoder()

    fun generate(): Enc1Key = Enc1Key(ByteArray(32).also { random.nextBytes(it) })

    /** Parses a base64url key (padding optional). Null if it is not 32 bytes. */
    fun parse(encoded: String): Enc1Key? = runCatching {
      b64d.decode(encoded.trim().trimEnd('=')).takeIf { it.size == 32 }?.let(::Enc1Key)
    }.getOrNull()

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
  }
}
