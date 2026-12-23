package com.linkwell.app.ui.common

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// Every way the app writes a time or a length of time.

private val formatters = ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()

/** The formatter for [pattern] in the phone's language; building one is slow and times are drawn in every row, so each is made once. */
internal fun dateFormat(pattern: String): DateTimeFormatter =
  formatters.getOrPut(pattern to Locale.getDefault()) { DateTimeFormatter.ofPattern(pattern) }

private fun local(iso: String?): ZonedDateTime? = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }?.atZone(ZoneId.systemDefault())

/** "14:05" today, "Mon" this week, "12 Dec" this year, else "12 Dec 2025". */
fun shortTime(iso: String?): String {
  val z = local(iso) ?: return ""
  val today = LocalDate.now(z.zone)
  val days = ChronoUnit.DAYS.between(z.toLocalDate(), today)
  return z.format(dateFormat(when { days == 0L -> "HH:mm"; days in -6..6 -> "EEE"; z.year == today.year || days in 0..180 -> "d MMM"; else -> "d MMM yyyy" }))
}

/** "today", "yesterday", "12 Dec", "12 Dec 2025": a day inside a sentence. Empty when [iso] is no time. */
fun dayOf(iso: String, now: Instant = Instant.now()): String {
  val z = local(iso) ?: return ""
  val today = now.atZone(z.zone).toLocalDate()
  return when (ChronoUnit.DAYS.between(z.toLocalDate(), today)) { 0L -> "today"; 1L -> "yesterday"; else -> z.format(dateFormat(if (z.year == today.year) "d MMM" else "d MMM yyyy")) }
}

/** "14:05". */
fun clockTime(iso: String): String = local(iso)?.format(dateFormat("HH:mm")).orEmpty()

/** "today at 14:05", "tomorrow at 14:05", "25 Dec at 14:05"; empty when [iso] is no time. */
fun dayAndTime(iso: String, now: Instant = Instant.now()): String {
  val z = local(iso) ?: return ""
  val day = when (ChronoUnit.DAYS.between(now.atZone(z.zone).toLocalDate(), z.toLocalDate())) { 0L -> "today"; 1L -> "tomorrow"; -1L -> "yesterday"; else -> z.format(dateFormat("d MMM")) }
  return "$day at ${z.format(dateFormat("HH:mm"))}"
}

/** A length of time: "0:07", "12:40", "1:02:09". For voice messages, calls and codes that run out. */
fun clock(ms: Long): String {
  val s = (ms / 1000).coerceAtLeast(0)
  return if (s < 3600) "%d:%02d".format(Locale.ROOT, s / 60, s % 60) else "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
}
