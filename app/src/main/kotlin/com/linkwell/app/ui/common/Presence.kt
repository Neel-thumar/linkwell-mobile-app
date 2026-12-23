package com.linkwell.app.ui.common

import com.linkwell.core.chat.Peer
import java.time.Instant
import java.time.ZoneId

/** "Last seen today at 14:05", "Last seen yesterday at 09:30", "Last seen 12 Dec". Null when never seen. */
fun lastSeenText(iso: String?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String? {
  val t = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }?.atZone(zone) ?: return null
  val day = t.toLocalDate()
  val today = now.atZone(zone).toLocalDate()
  return "Last seen " + when {
    day == today -> "today at " + t.format(dateFormat("HH:mm"))
    day == today.minusDays(1) -> "yesterday at " + t.format(dateFormat("HH:mm"))
    day.year == today.year -> t.format(dateFormat("d MMM"))
    else -> t.format(dateFormat("d MMM yyyy"))
  }
}

/** The same for the narrow top bar of a chat: "Seen 14:05", "Seen yesterday", "Seen 12 Dec". The long form is in Chat info. */
internal fun lastSeenShort(iso: String?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String? =
  lastSeenText(iso, now, zone)?.removePrefix("Last seen ")?.let { "Seen " + if (it.startsWith("today at ")) it.removePrefix("today at ") else it.substringBefore(" at ") }

/**
 * Presence line for a chat header from the chat's [peers]: "Online" / "Last seen …" for a
 * direct chat, "2 online" for a group. Null when the hub knows nothing (no presence feature,
 * nobody seen yet), so the caller shows its usual subtitle.
 */
fun presenceText(peers: List<Peer>, group: Boolean, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), short: Boolean = false): String? {
  if (peers.isEmpty()) return null
  val online = peers.count { it.online }
  if (group) return if (online > 0) "$online online" else null
  if (online > 0) return "Online"
  val latest = peers.mapNotNull { it.lastSeenAt }.maxOrNull() ?: return null
  return if (short) lastSeenShort(latest, now, zone) else lastSeenText(latest, now, zone)
}
