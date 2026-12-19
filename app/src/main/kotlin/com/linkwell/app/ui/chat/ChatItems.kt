package com.linkwell.app.ui.chat

import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One row of the message list: a day header or a message with its place in a run. */
sealed interface ChatItem {
  val key: String

  data class Day(val label: String) : ChatItem { override val key = "day-$label" }

  /**
   * [first]/[last]: first and last bubble of a run of messages from the same sender
   * within a few minutes. Runs sit closer together and only the last bubble gets a "tail".
   */
  data class Msg(val m: ChatMessage, val first: Boolean, val last: Boolean) : ChatItem { override val key = m.localId }
}

private const val RUN_GAP_SECONDS = 5 * 60

/** Builds list rows in time order (oldest first). Pure, so it can be unit tested. */
fun buildChatItems(messages: List<ChatMessage>, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): List<ChatItem> {
  val out = ArrayList<ChatItem>(messages.size + 8)
  var lastDay: LocalDate? = null
  for ((i, m) in messages.withIndex()) {
    val t = instant(m)
    val day = t.atZone(zone).toLocalDate()
    if (day != lastDay) {
      out += ChatItem.Day(dayLabel(day, today))
      lastDay = day
    }
    val prev = messages.getOrNull(i - 1)
    val next = messages.getOrNull(i + 1)
    out += ChatItem.Msg(m, first = !sameRun(prev, m, zone), last = !sameRun(m, next, zone))
  }
  return out
}

private fun sameRun(a: ChatMessage?, b: ChatMessage?, zone: ZoneId): Boolean {
  if (a == null || b == null || a.senderDeviceId != b.senderDeviceId) return false
  if (a.content == Content.SYSTEM || b.content == Content.SYSTEM) return false
  val ta = instant(a); val tb = instant(b)
  return ta.atZone(zone).toLocalDate() == tb.atZone(zone).toLocalDate() && kotlin.math.abs(tb.epochSecond - ta.epochSecond) <= RUN_GAP_SECONDS
}

private fun instant(m: ChatMessage): Instant = runCatching { Instant.parse(m.createdAt) }.getOrDefault(Instant.EPOCH)

fun dayLabel(day: LocalDate, today: LocalDate): String = when {
  day == today -> "Today"
  day == today.minusDays(1) -> "Yesterday"
  day.isAfter(today.minusDays(7)) -> day.format(DateTimeFormatter.ofPattern("EEEE"))
  day.year == today.year -> day.format(DateTimeFormatter.ofPattern("EEE, d MMM"))
  else -> day.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
}
