package com.linkwell.app.ui.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*

// Two whole screens put together from the components with made-up content: the reference for how home and a chat should look.

private class Row1(val name: String, val text: String, val time: String, val kind: AvatarKind = AvatarKind.Person, val unread: Int = 0, val status: MessageStatus? = null, val online: Boolean = false, val pinned: Boolean = false, val draft: String? = null, val waiting: Boolean = false)

private val rows = listOf(
  Row1("Aunt Meena", "Did you eat? Call me when you are free", "14:05", unread = 2, online = true, pinned = true),
  Row1("Priya Shah", "See you at the station", "13:40", status = MessageStatus.Read),
  Row1("Goa trip", "Ravi: 📷 Photo", "12:18", AvatarKind.Group, unread = 14),
  Row1("Dev Patel", "Will send the file tonight", "11:02", status = MessageStatus.WaitingToSend),
  Row1("New chat", "Waiting for your friend. Tap to show the code.", "", waiting = true),
  Row1("Zoya", "", "Mon", draft = "Happy birthday! I wanted to"),
  Row1("My computer", "Backup finished", "Mon", AvatarKind.Computer),
  Row1("Ibrahim", "🎤 Voice message", "12 Dec", status = MessageStatus.Sent),
)

@Composable
private fun Home(connection: ConnectionState) = LwScreen(
  scroll = false, floating = { FloatingAction("New chat", LwIcons.Compose, {}) },
  top = { HomeTopBar("Chats", {}) { Avatar("Neel", Sizes.avatarSmall) } },
) {
  SearchField("", {}, "Search", Modifier.padding(horizontal = Space.gutter, vertical = Space.s))
  ConnectionLine(connection, {})
  LazyColumn(Modifier.weight(1f), contentPadding = listPadding(extra = Sizes.fabClearance)) {
    items(rows) { r ->
      ChatListRow(
        r.name, r.text, r.time, draft = r.draft, status = r.status, unread = r.unread, pinned = r.pinned, waiting = r.waiting,
        avatar = { if (r.waiting) Avatar(r.name, icon = LwIcons.QrCode) else Avatar(r.name, kind = r.kind, online = r.online) }, onLongClick = {},
      ) {}
    }
  }
}

@Composable
private fun Said(mine: Boolean, first: Boolean, last: Boolean, content: @Composable () -> Unit) =
  Row(Modifier.fillMaxWidth().padding(top = bubbleGap(first)), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) { content() }

@Composable
private fun Line(text: String, time: String, mine: Boolean, first: Boolean = true, last: Boolean = true, status: MessageStatus? = null, starred: Boolean = false, quote: @Composable () -> Unit = {}) =
  Said(mine, first, last) {
    Bubble(mine, first = first, last = last, onClick = {}, onLongClick = {}) { BubbleText(AnnotatedString(text), mine, above = quote) { BubbleMeta(time, mine, status = status, starred = starred) } }
  }

@Composable
private fun Chat(bottom: @Composable () -> Unit) = Column(Modifier.fillMaxSize().background(LinkWellTheme.colors.chatBackground)) {
  ChatTopBar("Priya Shah", "Online", {}, {}, online = true, avatar = { Avatar("Priya Shah", Sizes.avatarSmall) }) {
    LwIconButton(LwIcons.Videocam, "Video call", {}); LwIconButton(LwIcons.Call, "Voice call", {}); LwIconButton(LwIcons.More, "More", {})
  }
  Column(Modifier.weight(1f).padding(horizontal = Space.m), verticalArrangement = Arrangement.Bottom) {
    DayDivider("Today")
    Line("Morning! Are we still going on Saturday?", "09:12", false, last = false)
    Line("Ravi says the train is at 7", "09:12", false, first = false)
    Line("Yes!", "09:20", true, last = false, status = MessageStatus.Read)
    Line("I booked two seats by the window, so please don't be late this time", "09:21", true, first = false, status = MessageStatus.Read, starred = true)
    Said(true, true, true) { ReactionStrip(listOf(ReactionCount("😂", 1, false), ReactionCount("👍", 2, true))) {} }
    ChatNote("You called · No answer", icon = LwIcons.Call)
    UnreadDivider(2)
    Line("Sorry, was driving. 7 is fine", "13:38", false, last = false) { BubbleQuote("You", "I booked two seats by the window, so please don't be late this time", "me", false) }
    Said(false, false, true) { Bubble(false, first = false) { VoiceBar(false, Transfer.Ready, playing = false, progress = 0.35f, time = "0:14", onTap = {}) } }
    Line("See you at the station", "13:40", true, status = MessageStatus.WaitingToSend)
    Said(true, false, true) { BubbleNote("Will send when connected") }
  }
  bottom()
}

@Composable private fun Compose() = ComposerArea(above = { ComposerContext("Reply to Priya", "Sorry, was driving. 7 is fine", LwIcons.Reply, "Priya Shah", {}) }) {
  ComposerButton(LwIcons.Add, "Photo or file", {})
  ComposerField("", {}, end = { LwIconButton(LwIcons.Camera, "Take a photo", {}, tint = LinkWellTheme.colors.inkSoft) })
  ComposerButton(LwIcons.Mic, "Record a voice message", {}, primary = true)
}

@Preview(widthDp = 360, heightDp = 760) @Composable fun HomeLight() = LinkWellTheme(false, true) { Home(ConnectionState.Fine) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun HomeDark() = LinkWellTheme(true, true) { Home(ConnectionState.CannotConnect) }
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable fun HomeBig() = LinkWellTheme(false, true) { Home(ConnectionState.WakingUp) }
@Preview(widthDp = 360, heightDp = 860) @Composable fun ChatLight() = LinkWellTheme(false, true) { Chat { Compose() } }
@Preview(widthDp = 360, heightDp = 860) @Composable fun ChatDark() = LinkWellTheme(true, true) { Chat { Compose() } }
@Preview(widthDp = 360, heightDp = 860, fontScale = 2f) @Composable fun ChatBig() = LinkWellTheme(false, true) { Chat { Compose() } }
@Preview(widthDp = 360, heightDp = 760) @Composable fun ChatLocked() = LinkWellTheme(false, true) { Chat { ComposerPanel("This phone can't open this chat yet.", icon = LwIcons.LockOutline, action = "Unlock") } }

@Composable private fun MediaSample() = Column(Modifier.background(LinkWellTheme.colors.chatBackground).padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.m)) {
  val pic = Brush.linearGradient(listOf(Color(0xFF6F9FC4), Color(0xFFD9B48A), Color(0xFF4F6B4A)))
  Said(false, true, true) { Bubble(false, flush = true) { MediaFrame("Photo from Priya", 1.4f, Transfer.Ready, onClick = {}) { Box(Modifier.matchParentSize().background(pic)) }; Box(Modifier.padding(start = 9.dp, end = 9.dp, top = 6.dp, bottom = 3.dp)) { BubbleText(AnnotatedString("The beach!"), false) { BubbleMeta("12:18", false) } } } }
  Said(true, true, true) { Bubble(true, flush = true) { MediaFrame("My photo", 1.6f, Transfer.Moving(0.6f, true), onCancel = {}, onClick = {}) { Box(Modifier.matchParentSize().background(pic)) } } }
  Said(false, true, true) { Bubble(false, flush = true) { MediaFrame("Photo", 1.8f, Transfer.ToDownload("2.4 MB"), onClick = {}) {} } }
  Said(true, true, true) { Bubble(true, flush = true) { FileTile("Tickets Saturday.pdf", "PDF · 340 KB", true, Transfer.Ready, {}) } }
  Said(false, true, true) { Bubble(false, flush = true) { FileTile("A very long file name about the train times.docx", "2.4 MB · tap to download", false, Transfer.ToDownload("2.4 MB"), {}) } }
  Said(true, true, true) { Bubble(true) { VoiceBar(true, Transfer.Ready, true, 0.5f, "0:07 / 0:14", {}) } }
  RecordingBar("0:07", {}, {})
}
@Preview(widthDp = 720) @Composable fun MediaBoth() = Row { for (d in listOf(false, true)) LinkWellTheme(d, true) { Box(Modifier.weight(1f)) { MediaSample() } } }
