package com.linkwell.core.terminal

import com.linkwell.core.links.QrLink
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** A computer this phone may open terminals on. [wakeUrl] and [wakeKey] are secrets: keep it encrypted, never log it. */
@Serializable
data class PairedComputer(
  /** Its device on the hub. */ val id: String,
  val name: String,
  val server: String,
  /** "SHA256:…" of its host key, from its QR code. */ val fingerprint: String,
  val wakeUrl: String,
  /** base64url. */ val wakeKey: String,
) {
  /** Where to connect. [token]: this phone's device token. */
  fun at(token: String) = Computer("${server.trimEnd('/')}/api/v1/terminal/connect/$id", token, fingerprint)
  override fun toString() = "PairedComputer($id)"
}

/** Pairing as in linkwell-terminal/PROTOCOL.md; the Go side is internal/pair there. */
internal object Pairing {
  private const val WAKE_SERVICE = "https://ntfy.sh"
  private const val IV = 12

  /** What the computer gets, readable only with the secret of its QR code. [code] and [device] (the one just made for it) are null when it already has one. */
  @Serializable
  data class Payload(val code: String? = null, val device: String? = null, val key: String, val phone: String)

  fun seal(secret: ByteArray, payload: Payload): String {
    val iv = ByteArray(IV).also { SecureRandom().nextBytes(it) }
    return b64(iv + gcm(Cipher.ENCRYPT_MODE, secret, iv).doFinal(Json.encodeToString(payload).toByteArray()))
  }

  fun open(secret: ByteArray, sealed: String): Payload {
    val b = Base64.getUrlDecoder().decode(sealed)
    return Json.decodeFromString(String(gcm(Cipher.DECRYPT_MODE, secret, b.copyOf(IV)).doFinal(b, IV, b.size - IV)))
  }

  private fun gcm(mode: Int, secret: ByteArray, iv: ByteArray) =
    Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(secret, "AES"), GCMParameterSpec(128, iv)) }

  /** The computer as this phone keeps it. The wake line comes from the secret, so nobody has to send it. */
  fun computer(link: QrLink.Computer, deviceId: String, server: String): PairedComputer {
    val topic = hmac(link.secret, "linkwell-wake-topic").joinToString("") { "%02x".format(it) }.take(40)
    return PairedComputer(deviceId, link.name, server, link.fingerprint, "$WAKE_SERVICE/lw-$topic", b64(hmac(link.secret, "linkwell-wake-key")))
  }

  private fun hmac(key: ByteArray, text: String): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(text.toByteArray()) }
  private fun b64(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
}

/** Asks [computer] to join the hub. False when the wake service did not take it: the computer may still be there, so connect anyway. */
suspend fun wake(http: OkHttpClient, computer: PairedComputer, nowMs: Long = System.currentTimeMillis()): Boolean {
  val call = runCatching {
    http.newCall(Request.Builder().url(computer.wakeUrl).post(wakeMessage(Base64.getUrlDecoder().decode(computer.wakeKey), nowMs).toRequestBody()).build())
  }.getOrElse { return false }
  return suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
      override fun onFailure(call: Call, e: java.io.IOException) { if (cont.isActive) cont.resume(false) }
      override fun onResponse(call: Call, response: Response) { val ok = response.use { it.isSuccessful }; if (cont.isActive) cont.resume(ok) }
    })
  }
}
