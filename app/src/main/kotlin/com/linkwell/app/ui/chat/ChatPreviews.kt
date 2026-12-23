package com.linkwell.app.ui.chat

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.linkwell.app.data.db.ChatPage
import com.linkwell.app.data.db.UnreadStart
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.FindBar
import com.linkwell.app.ui.components.LwIconButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ReactionCount
import com.linkwell.app.ui.components.RecordingBar
import com.linkwell.app.ui.components.SheetBody
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow

// The real conversation pieces with made-up messages.

private val day: LocalDate = LocalDate.of(2026, 12, 23)
private fun at(time: String) = day.atTime(LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toInstant().toString()
private fun theirs(id: String, time: String, body: String?, content: Content = Content.TEXT, name: String = "Priya Shah", reply: String? = null, deleted: Boolean = false) =
  ChatMessage(id, id, "c", id.hashCode().toLong().and(0xff), name, name, false, body, content, reply, at(time), deleted = deleted)
private fun mine(id: String, time: String, body: String?, content: Content = Content.TEXT, state: SendState = SendState.SENT, queued: Boolean = false, edited: Boolean = false, reply: String? = null) =
  ChatMessage(id, id.takeIf { state == SendState.SENT }, "c", 1, "me", "Neel", true, body, content, reply, at(time), edited = edited, state = state, queued = queued)
private fun file(id: String, mime: String, name: String, state: AttState, size: Long = 340_000, w: Int = 0, h: Int = 0, ms: Long = 0) =
  Attachment(id, "c", "b", "", "", mime, size, name, w, h, durationMs = ms, state = state, path = if (state == AttState.READY) "/none" else null)

private val talk = listOf(
  theirs("1", "09:12", "Morning! Are we still going on Saturday?"),
  theirs("2", "09:12", "Ravi says the train is at 7: https://trains.example/7"),
  mine("3", "09:20", "Yes!"),
  mine("4", "09:21", "I booked two seats by the window, so please don't be late this time", edited = true),
  ChatMessage("5", "5", "c", 5, "me", "Neel", true, "You called · No answer", Content.SYSTEM, createdAt = at("10:02")),
  theirs("6", "13:38", "Sorry, was driving. 7 is fine", reply = "4"),
  theirs("7", "13:38", null, Content.MEDIA),
  mine("8", "13:40", "See you at the station", state = SendState.SENDING, queued = true),
  mine("9", "13:52", "Bring the tickets", state = SendState.FAILED),
)
private val media = listOf(
  theirs("m1", "09:12", "The view from our room", Content.MEDIA), theirs("m2", "09:13", null, Content.MEDIA), theirs("m3", "09:14", null, Content.MEDIA),
  mine("m4", "09:20", "Tickets for Saturday", Content.MEDIA), mine("m5", "09:21", null, Content.MEDIA, SendState.SENDING), mine("m6", "09:30", null, Content.MEDIA, SendState.FAILED),
  mine("m7", "09:31", null, Content.MEDIA, SendState.SENDING), mine("m8", "09:31", null, Content.MEDIA, SendState.SENDING), mine("m9", "09:32", null, Content.MEDIA, SendState.SENDING, queued = true),
)
private val files = listOf(
  file("7", "audio/mp4", "Voice message.m4a", AttState.READY, ms = 14_000),
  file("m1", "image/jpeg", "a.jpg", AttState.READY, w = 1600, h = 1200), file("m2", "image/jpeg", "b.jpg", AttState.REMOTE, 2_400_000, 900, 1600),
  file("m3", "application/vnd.openxmlformats", "A very long file name about the train times.docx", AttState.EXPIRED), file("m4", "application/pdf", "Tickets Saturday.pdf", AttState.READY),
  file("m5", "audio/mp4", "Voice message.m4a", AttState.UPLOADING, ms = 7_000), file("m6", "image/jpeg", "c.jpg", AttState.FAILED, w = 1200, h = 1200),
  file("m7", "image/jpeg", "d.jpg", AttState.UPLOADING, w = 1600, h = 1000), file("m8", "application/pdf", "Map.pdf", AttState.UPLOADING), file("m9", "application/pdf", "Later.pdf", AttState.UPLOADING),
).associateBy { it.messageLocalId }
private val others = listOf(
  theirs("g1", "09:10", "Who brings the food?", name = "Ravi"), theirs("g2", "09:11", "Me and Zoya", name = "Aunt Meena"), theirs("g3", "09:11", "I make the rice", name = "Aunt Meena", reply = "g1"),
  theirs("g4", "09:15", null, name = "Zoya", deleted = true), theirs("g5", "09:16", null, Content.LOCKED, name = "Zoya"), theirs("g6", "09:20", null, Content.TOO_NEW, name = "Ravi"),
  mine("g7", "09:30", "I bring the drinks 🥤"),
)

/** Locked ones across people, around the unread line, and one alone. */
private val someLocked = listOf(theirs("k0", "08:50", "Here is the plan for Saturday", name = "Ravi")) +
  (1..8).map { theirs("k$it", "09:0$it", null, Content.LOCKED, name = if (it % 2 == 0) "Ravi" else "Zoya") } +
  listOf(theirs("k9", "09:20", "Can you all read this?", name = "Zoya"), mine("k10", "09:21", "Now I can"), theirs("k11", "09:30", null, Content.LOCKED, name = "Zoya"), theirs("k12", "09:31", "Good", name = "Zoya")) +
  (13..15).map { theirs("k$it", "09:4${it - 10}", null, Content.LOCKED, name = "Ravi") } + (16..17).map { theirs("k$it", "09:5${it - 10}", null, Content.LOCKED, name = "Zoya") }

private val priya = ChatHead("Priya Shah", "Online", online = true)

@Composable
private fun Screen(
  messages: List<ChatMessage>, head: ChatHead = priya, look: ListLook = ListLook(), unread: UnreadStart? = null, empty: EmptyChat? = null, find: Boolean = false, calls: Boolean = !look.group, bottom: @Composable () -> Unit = { Write() },
) = ChatFrame(
  null, remember { SnackbarHostState() },
  top = {
    if (find) FindBar("saturday", {}, "2 of 7", {}, {}, {})
    else ChatHeader(head, {}, {}) {
      if (calls) { LwIconButton(LwIcons.Videocam, "Video call", {}); LwIconButton(LwIcons.Call, "Voice call", {}) }
      LwIconButton(LwIcons.More, "More", {})
    }
  },
  bottom = bottom,
) { MessageList(rowsOf(ChatPage(messages, files, messages.associateBy { it.localId }), unread, day), look, MessageEvents(uploads = MutableStateFlow(mapOf("m7" to 0.6f, "m8" to 0.4f))), rememberLazyListState(), empty = empty) }

@Composable
private fun Write(text: String = "", reply: ReplyTo? = null, edit: EditOf? = null) = Composer(text, {}, reply, edit, files = true, enterSends = false, focus = null, {}, {}, {}, {}, {}, {})

private val full = ListLook(canReply = true, readUpTo = 3, starred = setOf("4"), reactions = mapOf("4" to Reactions(listOf(ReactionCount("😂", 1, false), ReactionCount("👍", 2, true)))))
private val answer = ReplyTo("6", "6", "Priya Shah", "Sorry, was driving. 7 is fine")

@Composable private fun Talk() = Screen(talk, look = full, unread = UnreadStart("6", 2)) { Write(reply = answer) }
@Composable private fun Media() = Screen(media)
@Composable private fun Group() = Screen(others, ChatHead("Goa trip", "2 online · Aunt Meena, Ravi, Zoya, You", kind = AvatarKind.Group), ListLook(group = true, canReply = true, flash = "g2")) { Write("On my way, should I pick someone up on the") }

@Preview(widthDp = 360, heightDp = 860) @Composable fun ConversationLight() = LinkWellTheme(false, true) { Talk() }
@Preview(widthDp = 360, heightDp = 860) @Composable fun ConversationDark() = LinkWellTheme(true, true) { Talk() }
@Preview(widthDp = 360, heightDp = 860, fontScale = 2f) @Composable fun ConversationBig() = LinkWellTheme(false, true) { Talk() }
@Preview(widthDp = 360, heightDp = 1500) @Composable fun MediaLight() = LinkWellTheme(false, true) { Media() }
@Preview(widthDp = 360, heightDp = 1500) @Composable fun MediaDark() = LinkWellTheme(true, true) { Media() }
@Preview(widthDp = 360, heightDp = 1500, fontScale = 2f) @Composable fun MediaBig() = LinkWellTheme(false, true) { Media() }
@Preview(widthDp = 360, heightDp = 760) @Composable fun GroupLight() = LinkWellTheme(false, true) { Group() }
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable fun GroupBig() = LinkWellTheme(true, true) { Group() }

@Composable private fun LockedOnes() = Screen(someLocked, ChatHead("Goa trip", "2 online · Ravi, Zoya, You", kind = AvatarKind.Group), ListLook(group = true, canReply = true, flash = "k11"), unread = UnreadStart("k16", 2))
@Preview(widthDp = 360, heightDp = 760) @Composable fun LockedLight() = LinkWellTheme(false, true) { LockedOnes() }
@Preview(widthDp = 360, heightDp = 760) @Composable fun LockedDark() = LinkWellTheme(true, true) { LockedOnes() }
@Preview(widthDp = 360, heightDp = 1100, fontScale = 2f) @Composable fun LockedBig() = LinkWellTheme(false, true) { LockedOnes() }

@Preview(widthDp = 720, heightDp = 640) @Composable
fun EmptyAndLocked() = Row {
  LinkWellTheme(false, true) { Box(Modifier.weight(1f)) { Screen(emptyList(), empty = EmptyChat("Private: only people in this chat can read it.", "Say hi 👋", private = true)) } }
  LinkWellTheme(true, true) { Box(Modifier.weight(1f)) { Screen(others.filter { it.content == Content.LOCKED }, ChatHead("Goa trip", "Locked on this phone", kind = AvatarKind.Group), ListLook(group = true)) { NoComposer(NoWriting.Locked, false) {} } } }
}

@Preview(widthDp = 720, heightDp = 640) @Composable
fun WaitingAndHint() = Row {
  LinkWellTheme(false, true) { Box(Modifier.weight(1f)) { Screen(emptyList(), ChatHead("New chat", "Waiting for your friend", waiting = true), calls = false, empty = EmptyChat("Nobody is here yet. Your friend has to scan the code.", "Show the code")) } }
  LinkWellTheme(true, true) { Box(Modifier.weight(1f)) { Screen(listOf(mine("h", "09:00", "Hi 👋")), look = ListLook(otherName = "Priya"), calls = false) { NoComposer(NoWriting.ReadOnly, false) {} } } }
}

@Composable private fun Composers() = Column {
  Write(); Write("See you there"); Write(edit = EditOf("4", "I booked two seats", "I booked three seats")); Write(edit = EditOf("4", "I booked two seats", "I booked three seats", saving = true))
  VoiceComposer(false, false, { 7_000 }, {}, {}, {})
  RecordingBar("0:03", running = true, holding = true, onDelete = {}, onSend = {}); RecordingBar("0:07", running = true, onDelete = {}, onSend = {}); RecordingBar("0:07", running = false, onDelete = {}, onSend = {}, onHear = {})
  NoComposer(NoWriting.Locked, true) {}; NoComposer(NoWriting.Gone, false) {}
}
@Preview(widthDp = 720) @Composable fun ComposersBoth() = Row { for (d in listOf(false, true)) LinkWellTheme(d, true) { Box(Modifier.weight(1f)) { Composers() } } }
@Preview(widthDp = 360, fontScale = 2f) @Composable fun ComposersBig() = LinkWellTheme(false, true) { Composers() }

private val can = messageCan(talk[3], null, canWrite = true, protocol = true, starred = false)
@Composable private fun Sheets() = Column(Modifier.background(LinkWellTheme.colors.raised)) {
  SheetBody(null) { MessageActionRows(messageWords(talk[3]), "Read", can, "👍", {}, {}) }
  SheetBody("Unlock this chat") { UnlockRows("Priya Shah", {}, {}, {}) }
  SheetBody(null) { AttachRows({}, {}) }
}
@Preview(widthDp = 720) @Composable fun ChatSheetsBoth() = Row { for (d in listOf(false, true)) LinkWellTheme(d, true) { Box(Modifier.weight(1f)) { Sheets() } } }
@Preview(widthDp = 360, fontScale = 2f) @Composable fun ChatSheetsBig() = LinkWellTheme(false, true) { Sheets() }

@Composable private fun Sending(photos: Int, file: PickedFile? = null, error: String? = null, busy: Boolean = false) =
  SendPreviewContent(List(photos) { Uri.EMPTY }, file, if (photos > 1) "From this morning" else "", {}, error, busy, error == null, {}, {}, {})
@Preview(widthDp = 720, heightDp = 760) @Composable fun SendPreviewBoth() = Row {
  LinkWellTheme(false, true) { Box(Modifier.weight(1f)) { Sending(3) } }
  LinkWellTheme(true, true) { Box(Modifier.weight(1f)) { Sending(0, PickedFile("Holiday film.mp4", "MP4 · 480 MB"), "This file is too big. The limit is 25 MB.") } }
}
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable fun SendPreviewBig() = LinkWellTheme(false, true) { Sending(1) }
@Preview(widthDp = 360, heightDp = 640) @Composable fun FindInChat() = LinkWellTheme(false, true) { Screen(talk.take(4), look = full.copy(highlight = "saturday", flash = "1"), find = true) }
