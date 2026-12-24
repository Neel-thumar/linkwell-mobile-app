package com.linkwell.app.ui.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.ConnectionState
import com.linkwell.app.ui.components.MessageStatus
import com.linkwell.app.ui.components.SheetBody
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes

private val lines = listOf(
  ChatLine("1", "Aunt Meena", "Did you eat? Call me when you are free", "14:05", AvatarKind.Person, unread = 2, pinned = true, muted = true),
  ChatLine("2", "Priya Shah", "See you at the station", "13:40", AvatarKind.Person, status = MessageStatus.Read),
  ChatLine("3", "Goa trip", "Ravi: 📷 Photo", "12:18", AvatarKind.Group, unread = 14, muted = true),
  ChatLine("4", "Dev Patel", "Will send the file tonight", "11:02", AvatarKind.Person, status = MessageStatus.WaitingToSend),
  ChatLine("5", WAITING_TITLE, WAITING_TEXT, "", AvatarKind.Person, waiting = true),
  ChatLine("6", "Zoya", "No messages yet", "", AvatarKind.Person, draft = "Happy birthday! I wanted to"),
  ChatLine("7", "Family", LOCKED_TEXT, "Mon", AvatarKind.Group, locked = true),
  ChatLine("8", "My computer", "Backup finished", "Mon", AvatarKind.Computer),
  ChatLine("9", "Ibrahim", "🎤 Voice message", "12 Dec", AvatarKind.Person, status = MessageStatus.Failed),
  ChatLine("10", "Old team", "You're no longer in this chat", "3 Nov", AvatarKind.Group, gone = true),
  ChatLine("11", "Kabir", "ok", "1 Nov", AvatarKind.Person, archived = true),
)
private val full = HomeState(lines, aiChats = 1, aiActive = 1, aiUnread = 3, emptiness = Emptiness.Certain)

@Composable
private fun Home(state: HomeState = full, connection: ConnectionState = ConnectionState.Fine, query: String = "", hits: Hits? = null, note: HomeNote? = null) {
  val faces = remember { mutableStateOf(mapOf("1" to Face(true, null, null))) }
  HomeContent(state, faces, { connection }, query, hits, note, false, null, HomeEvents()) { Avatar("Neel", Sizes.avatarSmall) }
}

@Composable private fun Sheet(other: Boolean) = Box(Modifier.background(LinkWellTheme.colors.raised)) {
  SheetBody(if (other) "Connect something else" else "New chat") { NewChatRows(other, {}, NewChatActions({}, {}, {}, {}, {}, {}), {}) }
}
private val found = Hits("sta", listOf(
  HitLine("a", "2", "Priya Shah", AvatarKind.Person, "Priya: See you at the station", "13:40"),
  HitLine("b", "3", "Goa trip", AvatarKind.Group, "You: …the bus stand is behind the old market, start at six and bring water", "Mon"),
))

@Preview(widthDp = 360, heightDp = 860) @Composable fun ListLight() = LinkWellTheme(false, true) { Home(note = alertsNote {}) }
@Preview(widthDp = 360, heightDp = 860) @Composable fun ListDark() = LinkWellTheme(true, true) { Home(connection = ConnectionState.CannotConnect) }
@Preview(widthDp = 360, heightDp = 860, fontScale = 2f) @Composable fun ListBig() = LinkWellTheme(false, true) { Home(connection = ConnectionState.NoInternet) }
@Preview(widthDp = 360, heightDp = 860) @Composable fun BackLight() = LinkWellTheme(false, true) { Home(connection = ConnectionState.Checking, note = backupNote({}) {}) }
@Preview(widthDp = 360, heightDp = 860, fontScale = 2f) @Composable fun BackBigDark() = LinkWellTheme(true, true) { Home(connection = ConnectionState.UpToDate, note = backupNote({}) {}) }
@Preview(widthDp = 360, heightDp = 720) @Composable fun EmptyLight() = LinkWellTheme(false, true) { Home(HomeState(emptyList(), emptiness = Emptiness.Certain)) }
@Preview(widthDp = 360, heightDp = 720, fontScale = 2f) @Composable fun EmptyBigDark() = LinkWellTheme(true, true) { Home(HomeState(emptyList(), emptiness = Emptiness.Certain)) }
@Preview(widthDp = 360, heightDp = 720) @Composable fun FirstSync() = LinkWellTheme(false, true) { Home(HomeState(emptyList()), ConnectionState.WakingUp) }
@Preview(widthDp = 360, heightDp = 720) @Composable fun SearchLight() = LinkWellTheme(false, true) { Home(query = "sta", hits = found) }
@Preview(widthDp = 360, heightDp = 720) @Composable fun SearchHitsDark() = LinkWellTheme(true, true) { Home(query = "a", hits = found) }
@Preview(widthDp = 360, heightDp = 500) @Composable fun SearchNothing() = LinkWellTheme(false, true) { Home(query = "zebra", hits = Hits("zebra", emptyList())) }
@Preview(widthDp = 360, heightDp = 500) @Composable fun ArchivedLight() = LinkWellTheme(false, true) { ArchivedContent(full, remember { mutableStateOf(emptyMap()) }, null, {}, {}, {}) }
@Preview(widthDp = 360) @Composable fun NewSheetLight() = LinkWellTheme(false, true) { Sheet(false) }
@Preview(widthDp = 360) @Composable fun NewSheetOtherDark() = LinkWellTheme(true, true) { Sheet(true) }
@Preview(widthDp = 360, fontScale = 2f) @Composable fun NewSheetBig() = LinkWellTheme(false, true) { Sheet(false) }
@Preview(widthDp = 360) @Composable fun RowSheetLight() = LinkWellTheme(false, true) {
  Box(Modifier.background(LinkWellTheme.colors.raised)) { SheetBody("Old team") { ChatRowActions(lines[9], null, {}, {}, {}, {}, {}, {}, {}) } }
}
@Preview(widthDp = 360, heightDp = 640) @Composable fun GroupNameLight() = LinkWellTheme(false, true) { NewGroupContent("", {}, null, false, null, {}) {} }
@Preview(widthDp = 360, heightDp = 640, fontScale = 2f) @Composable fun GroupNameBigDark() = LinkWellTheme(true, true) { NewGroupContent("Goa trip", {}, "You already used this name for a group. Try another one.", false, null, {}) {} }
@Preview(widthDp = 360, heightDp = 860) @Composable fun AskLight() = LinkWellTheme(false, true) { Home(note = askNote({}) {}) }
@Preview(widthDp = 360, heightDp = 860, fontScale = 2f) @Composable fun AskBigDark() = LinkWellTheme(true, true) { Home(note = askNote({}) {}) }
@Preview(widthDp = 360) @Composable fun RowSheetMute() = LinkWellTheme(true, true) {
  Box(Modifier.background(LinkWellTheme.colors.raised)) { SheetBody("Goa trip") { ChatRowActions(lines[1], {}, {}, {}, {}, {}, {}, {}, {}) } }
}
