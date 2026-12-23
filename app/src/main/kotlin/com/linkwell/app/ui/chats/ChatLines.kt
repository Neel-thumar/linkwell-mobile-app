package com.linkwell.app.ui.chats

import com.linkwell.app.data.db.ChatRow
import com.linkwell.app.data.db.SearchHit
import com.linkwell.app.ui.chat.DELETED_WORDS
import com.linkwell.app.ui.chat.LOCKED_WORDS
import com.linkwell.app.ui.chat.TOO_NEW_WORDS
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.MessageStatus
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState

// What the home list shows, worked out from database rows away from the main thread and from Compose, so it can be tested.

/** One chat, ready to draw. Equal lines are not drawn again, so nothing that changes often (online, photo) belongs here. */
data class ChatLine(
  val id: String,
  val title: String,
  val preview: String,
  val time: String,
  val kind: AvatarKind,
  val draft: String? = null,
  val status: MessageStatus? = null,
  val unread: Int = 0,
  val markedUnread: Boolean = false,
  val pinned: Boolean = false,
  /** No notifications for its messages. */
  val muted: Boolean = false,
  /** Nobody has scanned the code yet: tapping shows the code. */
  val waiting: Boolean = false,
  /** This phone has no key for the chat. */
  val locked: Boolean = false,
  val gone: Boolean = false,
  val archived: Boolean = false,
  val readOnly: Boolean = false,
  val customName: String? = null,
  /** The name without "Rename for me"; null for a waiting chat, where it would be my own. */
  val originalName: String? = null,
) {
  val fresh: Boolean get() = unread > 0 || markedUnread
  val group: Boolean get() = kind != AvatarKind.Person
}

internal const val WAITING_TITLE = "New chat"
internal const val WAITING_TEXT = "Waiting. Tap to show the code"
internal const val LOCKED_TEXT = "Locked. Tap to open"
private const val PREVIEW_CHARS = 200

/** [me]: my username; a two-person chat still called that has nobody else in it. */
internal fun chatLine(row: ChatRow, me: String, locked: Boolean, computer: Boolean, muted: Boolean = false, time: (String?) -> String = ::shortTime): ChatLine {
  val alone = row.direct && row.hubTitle == me && !row.gone
  val empty = row.lastBody == null && row.lastContent == null
  val draft = row.draft?.takeIf { it.isNotBlank() && !row.gone && !locked }?.let(::oneLine)
  // With something written in it, the chat itself must stay in reach.
  val waiting = alone && empty && draft == null
  val kind = if (row.direct) AvatarKind.Person else if (computer) AvatarKind.Computer else AvatarKind.Group
  val shutOut = locked && !row.gone && !waiting
  return ChatLine(
    id = row.id,
    title = row.customName ?: if (alone) WAITING_TITLE else row.title,
    preview = when {
      row.gone -> "You're no longer in this chat"
      waiting -> WAITING_TEXT
      shutOut -> LOCKED_TEXT
      empty -> "No messages yet"
      else -> lastWords(row, named = kind == AvatarKind.Group)
    },
    time = if (waiting) "" else time(row.lastAt),
    kind = kind,
    draft = draft,
    status = if (row.gone || shutOut) null else status(row),
    unread = row.unread, markedUnread = row.markedUnread, pinned = row.pinnedAt != null, muted = muted && !row.gone,
    waiting = waiting, locked = shutOut, gone = row.gone, archived = row.archived, readOnly = row.readOnly,
    customName = row.customName, originalName = row.hubTitle.takeIf { !alone },
  )
}

private fun lastWords(row: ChatRow, named: Boolean): String {
  if (row.lastDeleted == true) return DELETED_WORDS
  val text = when (row.lastContent) {
    Content.SYSTEM.name -> return oneLine(row.lastBody.orEmpty())
    Content.LOCKED.name -> LOCKED_WORDS
    Content.TOO_NEW.name -> TOO_NEW_WORDS
    Content.MEDIA.name -> mediaPreview(row)
    else -> row.lastBody.orEmpty().ifBlank { "Message" }
  }
  return oneLine(if (named && row.lastMine != true && !row.lastSender.isNullOrBlank()) "${row.lastSender}: $text" else text)
}

/** Only for my own message at the end of the chat. */
private fun status(row: ChatRow): MessageStatus? = when {
  row.lastMine != true || row.lastDeleted == true || row.lastContent == Content.SYSTEM.name -> null
  row.lastQueued -> MessageStatus.WaitingToSend
  row.lastState == SendState.SENDING.name -> MessageStatus.Sending
  row.lastState == SendState.FAILED.name -> MessageStatus.Failed
  row.lastCursor != null && row.lastCursor <= row.othersReadCursor -> MessageStatus.Read
  else -> MessageStatus.Sent
}

/** A long message is cut and its line breaks become spaces, so a row never lays out more than it shows. */
internal fun oneLine(text: String): String = buildString {
  for (ch in text) {
    if (length >= PREVIEW_CHARS) break
    if (!ch.isWhitespace()) append(ch) else if (isNotEmpty() && last() != ' ') append(' ')
  }
}.trimEnd()

/** "📷 Photo", "🎤 Voice message", "📎 report.pdf", followed by the caption if there is one. */
internal fun mediaPreview(row: ChatRow): String {
  val mime = row.lastMime.orEmpty()
  val label = when {
    mime.startsWith("image/") -> "📷 Photo"
    mime.startsWith("audio/") -> "🎤 Voice message"
    mime.startsWith("video/") -> "🎬 Video"
    else -> "📎 " + (row.lastFileName?.ifBlank { null } ?: "File")
  }
  return row.lastBody?.takeIf { it.isNotBlank() }?.let { "$label · $it" } ?: label
}

/** The part of [body] around the first match, so the match is visible in two lines. */
internal fun snippet(body: String, query: String): String {
  val i = body.indexOf(query.trim(), ignoreCase = true)
  if (i < 40) return body
  return "…" + body.substring(i - 30).trimStart()
}

/** A message found by search. */
data class HitLine(val localId: String, val chatId: String, val title: String, val kind: AvatarKind, val text: String, val time: String)

internal fun hitLine(hit: SearchHit, chat: ChatLine?, query: String, time: (String?) -> String = ::shortTime) = HitLine(
  hit.localId, hit.chatId, chat?.title ?: hit.chatTitle, chat?.kind ?: AvatarKind.Person,
  // Cut around the match before shortening, or a late match would be lost.
  // In a chat of two the title already says who, maybe with my own name for them.
  (if (hit.mine) "You: " else if (chat?.kind == AvatarKind.Person) "" else "${hit.senderName}: ") + listOfNotNull(hit.media, oneLine(snippet(hit.body, query)).ifEmpty { null }).joinToString(" · "), time(hit.createdAt),
)

/** Chats whose name contains [query]; waiting chats have no name to find. */
internal fun List<ChatLine>.named(query: String): List<ChatLine> {
  val q = query.trim()
  return if (q.isEmpty()) this else filter { !it.waiting && (it.title.contains(q, ignoreCase = true) || it.originalName?.contains(q, ignoreCase = true) == true) }
}

/** The Unread and Groups filters help only in a long list. */
internal const val FILTERS_FROM = 10

internal fun List<ChatLine>.filtered(unread: Boolean, groups: Boolean): List<ChatLine> =
  if (size < FILTERS_FROM || (!unread && !groups)) this else filter { (!unread || it.fresh) && (!groups || it.group) }
