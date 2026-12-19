package com.linkwell.core.agent

import java.net.URI
import java.net.URLDecoder

/** A phone-seat join link for an agent room: which hub, and the one-time `lwl_` secret. */
data class AgentLink(val hub: String, val secret: String)

/**
 * Reads agent-room links from QR codes, App Links and the custom scheme:
 *  - `https://<hub>/agent-connect/phone#lwl_...` (the phone seat's link; secret in the fragment)
 *  - `https://<hub>/agent-connect/watch#lww_...&p=lwl_...` (watch page carrying the phone link)
 *  - `linkwell://agent-connect?hub=<origin>&link=lwl_...` (the browser page's "Open in the app")
 * `/agent-connect/c/lwl_...` links are for AI agents; phones must not claim them ([isAgentSeatLink]).
 * The secret is a credential: never log it.
 */
object AgentLinks {
  private val SECRET = Regex("^lwl_[A-Za-z0-9_-]{16,128}$")

  fun parse(text: String): AgentLink? {
    val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
    return when (uri.scheme?.lowercase()) {
      "linkwell" -> {
        if (uri.host != "agent-connect" && uri.rawSchemeSpecificPart?.startsWith("//agent-connect") != true) return null
        val q = params(uri.rawQuery)
        val hub = q["hub"]?.let(::origin) ?: return null
        val secret = q["link"]?.takeIf { SECRET.matches(it) } ?: return null
        AgentLink(hub, secret)
      }
      "http", "https" -> {
        val path = uri.rawPath?.trimEnd('/') ?: return null
        val fragment = uri.rawFragment ?: return null
        val secret = when {
          path.endsWith("/agent-connect/phone") -> fragment.substringBefore('&')
          path.endsWith("/agent-connect/watch") -> params(fragment)["p"]
          else -> null
        }?.takeIf { SECRET.matches(it) } ?: return null
        // The hub may live under a sub-path; keep everything before /agent-connect.
        val base = path.substringBeforeLast("/agent-connect/")
        AgentLink(origin("${uri.scheme}://${uri.rawAuthority}") + base, secret)
      }
      else -> null
    }
  }

  /** True for an AI agent's join link (`/agent-connect/c/lwl_...`), which a phone must not use. */
  fun isAgentSeatLink(text: String): Boolean = Regex("""/agent-connect/c/lwl_""").containsMatchIn(text)

  private fun origin(raw: String): String? {
    val u = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
    if (u.scheme !in setOf("http", "https") || u.host.isNullOrBlank()) return null
    return "${u.scheme}://${u.rawAuthority}"
  }

  private fun params(raw: String?): Map<String, String> =
    raw.orEmpty().split('&').filter { '=' in it }.associate {
      val (k, v) = it.split('=', limit = 2)
      URLDecoder.decode(k, Charsets.UTF_8) to URLDecoder.decode(v, Charsets.UTF_8)
    }
}
