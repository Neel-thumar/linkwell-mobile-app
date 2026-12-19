package com.linkwell.app.ui.common

import com.linkwell.core.chat.Peer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** "last seen today at 14:05", "last seen yesterday at 09:30", "last seen 12 Dec". Null when never seen. */
fun lastSeenText(iso: String?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String? {
  val t = iso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
  val day = t.atZone(zone).toLocalDate()
  val today = now.atZone(zone).toLocalDate()
  val clock = t.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
  return when {
    day == today -> "last seen today at $clock"
    day == today.minusDays(1) -> "last seen yesterday at $clock"
    day.year == today.year -> "last seen " + t.atZone(zone).format(DateTimeFormatter.ofPattern("d MMM"))
    else -> "last seen " + t.atZone(zone).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
  }
}

/**
 * Presence line for a chat header from the chat's [peers]: "online" / "last seen …" for a
 * direct chat, "2 online" for a group. Null when the hub knows nothing (no presence feature,
 * nobody seen yet), so the caller shows its usual subtitle.
 */
fun presenceText(peers: List<Peer>, group: Boolean, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String? {
  if (peers.isEmpty()) return null
  val online = peers.count { it.online }
  if (group) return if (online > 0) "$online online" else null
  if (online > 0) return "online"
  val latest = peers.mapNotNull { it.lastSeenAt }.maxOrNull() ?: return null
  return lastSeenText(latest, now, zone)
}
