package com.linkwell.app.voice

import com.linkwell.core.hub.OkHttpHub
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/** [message] is a sentence for the user. */
internal class FetchProblem(message: String) : Exception(message)

/** Downloads one big file and compares its SHA-256. */
internal object Fetch {
  private val http: OkHttpClient by lazy {
    OkHttpHub.defaultClient().newBuilder().callTimeout(0, TimeUnit.SECONDS).connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
  }

  /** [check] throws when the download was stopped; [onBytes]: how many are here. */
  fun file(url: String, sha256: String, to: File, check: () -> Unit, onBytes: (Long) -> Unit) {
    val digest = MessageDigest.getInstance("SHA-256")
    http.newCall(Request.Builder().url(url).header("User-Agent", "LinkWell-Android").build()).execute().use { r ->
      if (!r.isSuccessful) throw FetchProblem("This can't be downloaded right now. Please try again later.")
      r.body.byteStream().use { input ->
        to.outputStream().use { out ->
          val buf = ByteArray(64 * 1024); var done = 0L
          while (true) {
            check()
            val n = input.read(buf); if (n < 0) break
            out.write(buf, 0, n); digest.update(buf, 0, n); done += n
            onBytes(done)
          }
        }
      }
    }
    if (digest.digest().joinToString("") { "%02x".format(it) } != sha256) throw FetchProblem("The download was damaged. Try again.")
  }
}
