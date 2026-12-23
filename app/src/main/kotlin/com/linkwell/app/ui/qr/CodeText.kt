package com.linkwell.app.ui.qr

import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.plural
import com.linkwell.core.account.OtherServerException
import com.linkwell.core.hub.HubException
import com.linkwell.core.links.QrLink

// Words and small decisions of the code screens, apart from drawing so they can be tested.

internal const val USED_CODE = "This code was already used or is too old. Ask for a new one."
private const val DAY = 24 * 60 * 60_000L
private const val HOUR = 60 * 60_000L

/** "for 7 days", "for 5 hours": how long a code still works. A code is shown again while it is valid, so it may be less than a week. */
internal fun lasting(expiresAt: Long?, now: Long): String {
  val left = (expiresAt ?: return "for 7 days") - now
  return when {
    left > DAY -> "for ${((left + DAY / 2) / DAY).coerceAtLeast(1).let { plural(it.toInt(), "day") }}"
    left > HOUR -> "for ${plural((left / HOUR).toInt(), "hour")}"
    else -> "for less than an hour"
  }
}

/** The live line under a group's code. [newest]: who came in while the code was on screen. */
internal fun joinedLine(count: Int, newest: String?): String = when {
  count == 0 -> "Nobody has joined yet"
  newest != null -> "$newest joined. ${people(count)} so far."
  else -> "${people(count)} joined"
}

private fun people(n: Int) = if (n == 1) "1 person" else "$n people"

/** "9:41" */
internal fun countdown(seconds: Long): String = "%d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)

/** The hub answers 400 to an invite that is used up, expired or wrong. */
internal fun isUsed(e: Throwable) = e is HubException.BadRequest || e is HubException.NotFound || e is HubException.Gone

internal fun sameServer(a: String?, b: String): Boolean {
  fun norm(s: String) = s.trim().trimEnd('/').lowercase()
  return a == null || norm(a) == norm(b)
}

/** For making a code. */
internal fun makeError(e: Throwable): String = when (e) {
  is CodeProblem -> e.words
  is HubException.Forbidden -> "You can't show a code for this. Ask the person who made the chat to show it."
  is HubException.NotFound -> "This chat isn't available anymore."
  is OtherServerException -> OTHER_LINKWELL
  else -> friendlyError(e)
}

internal const val OTHER_LINKWELL = "This code is from a different LinkWell than yours, so it can't be used on this phone."

/** Something the person can understand and act on; [words] go on the page. */
internal class CodeProblem(val words: String) : Exception()

/** Most bytes a code may hold: about 157 squares a side, which a phone still reads from a screen. The format itself ends at 2953. */
internal const val MAX_CODE_BYTES = 2300

/**
 * The phone code carries every chat key and gets too dense to scan, or impossible to draw, with many chats. Keeps the keys of the
 * first chats in [order] that fit. Returns the code and how many chats were left out (they can be unlocked by scanning).
 */
internal fun fitPhoneCode(qr: String, order: List<String>, maxBytes: Int = MAX_CODE_BYTES): Pair<String, Int> {
  if (qr.length <= maxBytes) return qr to 0
  val link = QrLink.parse(qr) as? QrLink.Pair ?: return qr to 0
  val place = order.withIndex().associate { it.value to it.index }
  val keys = link.keys.entries.sortedBy { place[it.key] ?: Int.MAX_VALUE }.toMutableList()
  val all = keys.size
  while (true) {
    val text = QrLink.pair(link.server.orEmpty(), link.code, keys.associate { it.key to it.value }, link.username)
    if (text.length <= maxBytes || keys.isEmpty()) return text to all - keys.size
    keys.removeAt(keys.lastIndex)
  }
}
