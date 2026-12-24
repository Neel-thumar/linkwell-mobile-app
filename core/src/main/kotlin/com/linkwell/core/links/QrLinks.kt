package com.linkwell.core.links

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/**
 * What a scanned QR code (or pasted link) asks the app to do.
 * Our own codes use the `linkwell://` scheme: the app reads them locally, so
 * secrets in them (invite token, chat key) never reach any server. The hub's
 * own web links (`/join#token`, `/linkwell-chat#pair=CODE`) are accepted too,
 * and the code a computer shows for its terminal (`/terminal/pair#...`).
 * Spec and versioning: _context/qr-links.md.
 */
sealed interface QrLink {
  val server: String?

  /** Join a chat. [key] is the enc1 chat key; [direct] marks a one-to-one chat. */
  data class Join(override val server: String?, val inviteToken: String, val key: String?, val direct: Boolean) : QrLink

  /** Add this phone as a device of someone's account. [keys] = chat id to enc1 key; [username] = account shown as sender. */
  data class Pair(override val server: String?, val code: String, val keys: Map<String, String>, val username: String? = null) : QrLink

  /**
   * Open terminals on the computer that shows this code (linkwell-terminal/PROTOCOL.md). [linkId]: where it waits for
   * the answer; [secret]: 32 bytes that only the code carries; [fingerprint]: "SHA256:…" of its host key;
   * [deviceId]: its device on the hub, when it already has one.
   */
  class Computer(
    override val server: String, val linkId: String, val secret: ByteArray, val fingerprint: String, val name: String, val deviceId: String?,
  ) : QrLink {
    override fun toString() = "Computer(server=$server, name=$name)"
  }

  companion object {
    private val ID = Regex("[A-Za-z0-9_-]{1,64}")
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
        uri.path == "/terminal/pair" -> computer(origin, query(fragment))
        else -> null
      }
    }

    /** Strict: a code that is only half right must not end in a terminal on something else. */
    private fun computer(origin: String, q: Map<String, String>): Computer? {
      if (q["v"] != VERSION) return null
      val link = q["l"]?.takeIf(ID::matches) ?: return null
      val secret = bytes32(q["s"]) ?: return null
      val hostKey = bytes32(q["h"]) ?: return null
      val device = q["d"]?.also { if (!ID.matches(it)) return null }
      val name = q["n"].orEmpty().filterNot { it.isISOControl() }.trim().take(60).trim().ifEmpty { "My computer" }
      return Computer(origin, link, secret, "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hostKey), name, device)
    }

    private fun bytes32(b64: String?): ByteArray? = b64?.let { Base64.getUrlDecoder().decode(it) }?.takeIf { it.size == 32 }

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
