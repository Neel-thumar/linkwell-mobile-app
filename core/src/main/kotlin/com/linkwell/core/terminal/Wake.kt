package com.linkwell.core.terminal

import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The text that wakes a computer's hub connection (Go side: linkwell-terminal/internal/wake). It opens nothing by itself. */
fun wakeMessage(key: ByteArray, nowMs: Long): String {
  val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
  return "$nowMs." + Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal("linkwell-wake-1:$nowMs".toByteArray()))
}
