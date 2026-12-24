package com.linkwell.core.terminal

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.interfaces.ECPublicKey
import java.util.Base64

/** The key a computer knows this phone by: ECDSA on P-256, because Android keeps those in its secure hardware. */
interface PhoneKey {
  val public: ECPublicKey
  /** SHA256withECDSA, as Java gives it (DER). */
  fun sign(data: ByteArray): ByteArray
}

internal const val KEY_TYPE = "ecdsa-sha2-nistp256"

/** The public key as SSH writes it. */
fun PhoneKey.sshBlob(): ByteArray {
  fun part(n: java.math.BigInteger) = n.toByteArray().let { b -> ByteArray(32).also { out -> val len = minOf(32, b.size); b.copyInto(out, 32 - len, b.size - len) } }
  val point = byteArrayOf(4) + part(public.w.affineX) + part(public.w.affineY)
  val out = ByteArrayOutputStream()
  DataOutputStream(out).run { for (b in listOf(KEY_TYPE.toByteArray(), "nistp256".toByteArray(), point)) { writeInt(b.size); write(b) } }
  return out.toByteArray()
}

/** One line for the computer's list of phones. */
fun PhoneKey.sshLine(): String = "$KEY_TYPE ${Base64.getEncoder().encodeToString(sshBlob())}"
