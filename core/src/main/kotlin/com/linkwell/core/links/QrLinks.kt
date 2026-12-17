package com.linkwell.core.links

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * What a scanned QR code (or pasted link) asks the app to do.
 * Our own codes use the `linkwell://` scheme: the app reads them locally, so
 * secrets in them (invite token, chat key) never reach any server. The hub's
 * own web links (`/join#token`, `/linkwell-chat#pair=CODE`) are accepted too.
 * Spec and versioning: _context/qr-links.md.
 */
sealed interface QrLink {
  val server: String?

  /** Join a chat. [key] is the enc1 chat key; [direct] marks a one-to-one chat. */
  data class Join(override val server: String?, val inviteToken: String, val key: String?, val direct: Boolean) : QrLink

  /** Add this phone as a device of someone's account. [keys] = chat id to enc1 key; [username] = account shown as sender. */
  data class Pair(override val server: String?, val code: String, val keys: Map<String, String>, val username: String? = null) : QrLink

  companion object {
    private const val SCHEME = "linkwell"
    private const val VERSION = "1"

    fun join(server: String, inviteToken: String, key: String?, direct: Boolean): String =
      build("join", listOfNotNull("s" to server, "t" to inviteToken, key?.let { "k" to it }, if (direct) "d" to "1" else null))

    fun pair(server: String, code: String, keys: Map<String, String>, username: String? = null): String =
      build("pair", listOfNotNull("s" to server, "c" to code, username?.let { "u" to it },
        keys.takeIf { it.isNotEmpty() }?.let { m -> "keys" to m.entries.joinToString(",") { "${it.key}:${it.value}" } }))

    /** Returns null for anything that is not a LinkWell code. */
    fun parse(text: String): QrLink? = runCatching { parseOrThrow(text.trim()) }.getOrNull()

    private fun parseOrThrow(text: String): QrLink? {
      val uri = URI(text)
      if (uri.scheme == SCHEME) {
        val q = query(uri.rawQuery)
        return when (uri.host) {
          "join" -> Join(q["s"], q["t"] ?: return null, q["k"], q["d"] == "1")
          "pair" -> Pair(q["s"], q["c"] ?: return null, keys(q["keys"]), q["u"])
          else -> null
        }
      }
      if (uri.scheme != "https" && uri.scheme != "http") return null
      val origin = "${uri.scheme}://${uri.rawAuthority}"
      val fragment = uri.rawFragment ?: return null
      return when {
        uri.path == "/join" -> Join(origin, fragment, key = null, direct = false)
        uri.path.startsWith("/linkwell-chat") && fragment.startsWith("pair=") ->
          Pair(origin, fragment.removePrefix("pair="), emptyMap())
        else -> null
      }
    }

    private fun build(action: String, params: List<kotlin.Pair<String, String>>): String =
      "$SCHEME://$action?v=$VERSION&" + params.joinToString("&") { (k, v) -> "$k=${enc(v)}" }

    private fun keys(raw: String?): Map<String, String> =
      raw.orEmpty().split(',').mapNotNull { e -> e.split(':', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()

    private fun query(raw: String?): Map<String, String> =
      raw.orEmpty().split('&').filter { '=' in it }.associate { p ->
        val (k, v) = p.split('=', limit = 2)
        k to URLDecoder.decode(v, Charsets.UTF_8)
      }

    private fun enc(v: String) = URLEncoder.encode(v, Charsets.UTF_8)
  }
}
