package com.linkwell.app.ui.chat

import androidx.compose.runtime.Immutable
import com.linkwell.app.ui.common.dateFormat
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** One row of the message list: a day header, the "new messages" line, a message with its place in a run, or a line for locked ones. */
@Immutable
sealed interface ChatItem {
  val key: String

  data class Day(val label: String, override val key: String) : ChatItem

  /** Where reading stopped; stands above the first unread message. */
  data class Unread(val count: Int) : ChatItem { override val key = "unread" }

  /**
   * Messages in a row that this phone cannot open, of one day and from anyone: one quiet line. [ids], oldest first, are never empty.
   * The key is the newest one: older pages lengthen the line without renaming it, and after unlocking that message takes its place.
   */
  data class Locked(val ids: List<String>, val theirs: Int, val newest: ChatMessage) : ChatItem {
    override val key get() = newest.localId
    val words: String get() = if (ids.size == 1) "1 locked message" else "${ids.size} locked messages"
  }

  /**
   * [first]/[last]: first and last bubble of a run of messages from the same sender
   * within a few minutes. Runs sit closer together. [waitsHere]: more unsent ones follow, and the last of them says so for all. [time] ("14:05") and [control] are worked out
   * with the list, so drawing a row does neither.
   */
  data class Msg(val m: ChatMessage, val first: Boolean, val last: Boolean, val time: String = "", val control: Control? = null, val waitsHere: Boolean = false) : ChatItem { override val key = m.localId }
}

private const val RUN_GAP_SECONDS = 5 * 60

private fun folds(m: ChatMessage) = m.content == Content.LOCKED && !m.deleted

/**
 * Builds list rows in time order (oldest first). Pure, so it can be unit tested.
 * [unreadFrom]: local id of the message the "new messages" line goes above.
 */
fun buildChatItems(
  messages: List<ChatMessage>, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone),
  unreadFrom: String? = null, unreadCount: Int = 0,
): List<ChatItem> {
  val out = ArrayList<ChatItem>(messages.size + 8)
  val clock = dateFormat("HH:mm")
  val times = messages.map { m -> (runCatching { Instant.parse(m.createdAt) }.getOrDefault(Instant.EPOCH)).atZone(zone) }
  fun sameRun(i: Int, j: Int): Boolean {
    val a = messages.getOrNull(i) ?: return false
    val b = messages.getOrNull(j) ?: return false
    if (a.senderDeviceId != b.senderDeviceId || a.content == Content.SYSTEM || b.content == Content.SYSTEM || folds(a) || folds(b) || b.localId == unreadFrom) return false
    return times[i].toLocalDate() == times[j].toLocalDate() && abs(times[j].toEpochSecond() - times[i].toEpochSecond()) <= RUN_GAP_SECONDS
  }
  var lastDay: LocalDate? = null
  val locked = ArrayList<ChatMessage>()
  fun closeLocked() {
    if (locked.isEmpty()) return
    out += ChatItem.Locked(locked.map { it.localId }, locked.count { !it.mine }, locked.last())
    locked.clear()
  }
  for ((i, m) in messages.withIndex()) {
    val day = times[i].toLocalDate()
    if (!folds(m) || day != lastDay || m.localId == unreadFrom) closeLocked()
    // The key gets its number below: with clocks that differ a day can come twice, and equal keys crash the list.
    if (day != lastDay) { out += ChatItem.Day(dayLabel(day, today), "day-$day"); lastDay = day }
    if (m.localId == unreadFrom) out += ChatItem.Unread(unreadCount)
    if (folds(m)) { locked += m; continue }
    val control = if (m.content == Content.CONTROL) ControlCodec.parseRaw(m.raw, m.mine) else null
    out += ChatItem.Msg(m, first = !sameRun(i - 1, i), last = !sameRun(i, i + 1), time = times[i].format(clock), control = control, waitsHere = m.queued && messages.getOrNull(i + 1)?.queued == true)
  }
  closeLocked()
  // Counted from the newest, so loading older messages does not rename the headers on screen.
  val seen = HashMap<String, Int>()
  for (i in out.indices.reversed()) (out[i] as? ChatItem.Day)?.let { d ->
    val n = seen.merge(d.key, 1, Int::plus)!!
    if (n > 1) out[i] = d.copy(key = "${d.key}#$n")
  }
  return out
}

/** The message the "new messages" line stands above: [unreadId], or the next one that is [shown] when that one is folded into a card. */
internal fun unreadAnchor(messages: List<ChatMessage>, shown: List<ChatMessage>, unreadId: String?): String? {
  if (unreadId == null) return null
  val ids = shown.mapTo(HashSet()) { it.localId }
  val from = messages.indexOfFirst { it.localId == unreadId }
  if (from < 0) return null
  return (from until messages.size).firstOrNull { messages[it].localId in ids }?.let { messages[it].localId }
}

fun dayLabel(day: LocalDate, today: LocalDate): String = when {
  day == today -> "Today"
  day == today.minusDays(1) -> "Yesterday"
  day.isAfter(today.minusDays(7)) && day.isBefore(today) -> day.format(dateFormat("EEEE"))
  day.year == today.year -> day.format(dateFormat("EEE, d MMM"))
  else -> day.format(dateFormat("d MMM yyyy"))
}

// The same three sentences in bubbles, quotes and the chat list.
internal const val DELETED_WORDS = "This message was deleted"
internal const val LOCKED_WORDS = "Locked message"
internal const val TOO_NEW_WORDS = "Update LinkWell to see this message"

/** A message in a few words, for quotes, the reply strip and the actions sheet. */
fun messageWords(m: ChatMessage, a: Attachment? = null): String = when {
  m.deleted -> DELETED_WORDS
  m.content == Content.LOCKED -> LOCKED_WORDS
  m.content == Content.TOO_NEW -> TOO_NEW_WORDS
  !m.body.isNullOrBlank() -> m.body!!
  a != null -> a.preview
  m.content == Content.MEDIA -> "Photo or file"
  else -> "Message"
}

/** The message another one answers, as drawn inside its bubble. */
@Immutable
data class Quote(val localId: String?, val name: String?, val text: String, val colorKey: String?)

internal fun quoteOf(m: ChatMessage, replied: Map<String, ChatMessage>, files: Map<String, Attachment>): Quote? {
  val id = m.replyTo?.takeIf { !m.deleted } ?: return null
  val q = replied[id]?.takeIf { !it.hidden } ?: return Quote(null, null, "This message is no longer here", null)
  return Quote(q.localId, if (q.mine) "You" else q.senderName.removePrefix("LinkWell · "), messageWords(q, files[q.localId]), q.senderName)
}
