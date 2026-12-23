package com.linkwell.app.ui.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*

// Drawn without a phone: android --no-metrics preview render :app --fqn=com.linkwell.app.ui.preview.ComponentPreviewsKt.ButtonsBoth -o <folder>
// "Both" = light beside dark, 360 dp each. "Big" = 200% text.

/** Light and dark side by side, each a 360 dp phone. */
@Composable
internal fun Both(content: @Composable ColumnScope.() -> Unit) = Row {
  for (dark in listOf(false, true)) LinkWellTheme(darkTheme = dark, reducedMotion = true) {
    Surface(color = LinkWellTheme.colors.paper, contentColor = LinkWellTheme.colors.ink, modifier = Modifier.weight(1f)) { Column(Modifier.padding(vertical = 16.dp), content = content) }
  }
}

@Composable private fun ColumnScope.Buttons() = Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.m)) {
  LwButton("Show my code", {}, Modifier.fillMaxWidth(), icon = LwIcons.QrCode)
  LwButton("Scan a code", {}, Modifier.fillMaxWidth(), ButtonKind.Secondary, LwIcons.Scan)
  LwButton("Creating group", {}, Modifier.fillMaxWidth(), busy = true)
  LwButton("Create account", {}, Modifier.fillMaxWidth(), enabled = false)
  LwButton("Sign out and delete", {}, Modifier.fillMaxWidth(), ButtonKind.Danger)
  LwButton("Talk to an AI agent without an account", {}, Modifier.fillMaxWidth(), ButtonKind.Text)
  Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) { FilterToggle("Unread 3", true, {}); FilterToggle("Groups", false, {}) }
  FloatingAction("New chat", LwIcons.Compose, {})
}
@Preview(widthDp = 720) @Composable fun ButtonsBoth() = Both { Buttons() }
@Preview(widthDp = 720, fontScale = 2f) @Composable fun ButtonsBig() = Both { Buttons() }

@Composable private fun Fields() = Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.l)) {
  SearchField("", {}, "Search chats and messages")
  SearchField("holiday", {}, "Search")
  LwField("priya", {}, "Username", help = "Friends see this name.")
  LwField("", {}, "Sign-up link", placeholder = "https://…", trailing = { LwButton("Paste", {}, kind = ButtonKind.Text) })
  LwField("secret12", {}, "Password", password = true, error = "That username or password isn't right.")
  LwField("Il1O0-8B5S-rn m", {}, "Chat key", mono = true)
}
@Preview(widthDp = 720) @Composable fun FieldsBoth() = Both { Fields() }
@Preview(widthDp = 720, fontScale = 2f) @Composable fun FieldsBig() = Both { Fields() }

@Composable private fun Settings() = Column {
  LwTopBar("Look and text size", {})
  SettingSection("Look") {
    SettingItem("Theme", LwIcons.Contrast, value = "Same as the phone") {}
    SettingItem("Chat wallpaper", LwIcons.Palette, opens = true) {}
    SettingSwitch("Enter key sends", LwIcons.EnterKey, true, {}, detail = "The Enter key sends instead of starting a new line")
    SettingSwitch("Ask for my fingerprint, face or PIN", LwIcons.Fingerprint, false, {})
  }
  SettingSection("This phone") {
    SettingItem("My phones", LwIcons.Phone, busy = true, detail = "2 phones") {}
    SettingItem("Sign out", LwIcons.Logout, danger = true, opens = true) {}
  }
  LwRow("Priya Shah", "You: see you at the **station**".replace("**", ""), leading = { Avatar("Priya Shah", online = true) }, meta = "12 Dec") {}
}
@Preview(widthDp = 720) @Composable fun SettingsBoth() = Both { Settings() }
@Preview(widthDp = 720, fontScale = 2f) @Composable fun SettingsBig() = Both { Settings() }

@Composable private fun Feedback() = Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
  ConnectionState.entries.forEach { ConnectionLine(it, {}) }
  Notice("It can't alert you yet when a message arrives.", title = "Open LinkWell to get messages", icon = LwIcons.AlertsOff, onClose = {})
  Notice("Not private: LinkWell can read AI chats.", kind = NoticeKind.Danger, icon = LwIcons.LockOpen, action = "Keep longer")
  NumberedSteps(listOf(Step("Open LinkWell on your new phone."), Step("Tap “I already use LinkWell”.", "Then tap “Scan from my other phone”."), Step("Point it at the code on this phone.")), done = 1, modifier = Modifier.padding(vertical = Space.m))
  SkeletonRows(2)
}
@Preview(widthDp = 720) @Composable fun FeedbackBoth() = Both { Feedback() }
@Preview(widthDp = 720, fontScale = 2f) @Composable fun FeedbackBig() = Both { Feedback() }

@Preview(widthDp = 720) @Composable fun EmptyBoth() = Both {
  EmptyState("No chats yet", "Sit next to a friend. One shows a code, the other scans it.") { ButtonStack { LwButton("Show my code", {}, Modifier.fillMaxWidth(), icon = LwIcons.QrCode); LwButton("Scan a code", {}, Modifier.fillMaxWidth(), ButtonKind.Secondary, LwIcons.Scan) } }
}

@Composable private fun Popups() = Column(Modifier.background(if (LinkWellTheme.colors.isDark) LinkWellTheme.colors.chatBackground else LinkWellTheme.colors.line).padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.m)) {
  DialogBody("Leave Goa trip?", { ConfirmButtons("Leave", true, null, {}, {}, {}) }) { DialogText("You won't get new messages. Old ones stay on this phone.") }
  DialogBody("Theme", { LwButton("Cancel", {}, Modifier.fillMaxWidth(), ButtonKind.Text) }) { listOf("Same as the phone", "Light", "Dark").forEachIndexed { i, s -> ChoiceRow(s, i == 0, {}, Modifier.padding(horizontal = Space.xs)) } }
  Surface(shape = Corners.sheet, color = LinkWellTheme.colors.raised, contentColor = LinkWellTheme.colors.ink) {
    Box(Modifier.padding(top = Space.xl)) {
      SheetBody("New chat") {
        SheetRow("Show my code", LwIcons.QrCode, detail = "A friend scans it to chat with you") {}
        SheetRow("Scan a code", LwIcons.Scan, detail = "A friend is showing you one") {}
        SheetRow("New group", LwIcons.GroupAdd, detail = "One code for everyone") {}
        HorizontalDivider(Modifier.padding(horizontal = Space.gutter, vertical = Space.s), color = LinkWellTheme.colors.line)
        SheetRow("Connect something else", LwIcons.Computer) {}
        SheetRow("Delete", LwIcons.Delete, danger = true) {}
      }
    }
  }
}
@Preview(widthDp = 720) @Composable fun PopupsBoth() = Both { Popups() }
@Preview(widthDp = 720, fontScale = 2f) @Composable fun PopupsBig() = Both { Popups() }

@Preview(widthDp = 720) @Composable fun PeopleBoth() = Both {
  Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.l)) {
    listOf(listOf("Priya Shah", "neel", "Aunt Meena", "Ravi"), listOf("Dev Patel", "Zoya", "Tom", "Ibrahim")).forEach { l ->
      Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) { l.forEach { Avatar(it, online = it.length > 5) } }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) { Avatar("Goa trip", kind = AvatarKind.Group); Avatar("My computer", kind = AvatarKind.Computer); Avatar("Recipe ideas", kind = AvatarKind.Agent); Avatar("Priya Shah", Sizes.avatarTiny) }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.m), verticalAlignment = Alignment.CenterVertically) { CountBadge(3); CountBadge(28); CountBadge(120); CountBadge(0); LinkWellMark(72.dp); LinkWellMark(40.dp) }
    LinkWellMark(160.dp)
    listOf("Priya Shah", "neel", "Aunt Meena", "Ravi", "Zoya").forEach { SenderName(it, it) }
    Text("Il1 O0 rn m · 0123456789 · नमस्ते · કેમ છો", style = MaterialTheme.typography.bodyLarge)
  }
}

@Composable private fun Call() = Column(Modifier.background(CallColors.background).padding(vertical = Space.xxl), verticalArrangement = Arrangement.spacedBy(Space.xxl)) {
  CallHeader("Aunt Meena", "2:41") { Avatar("Aunt Meena", Sizes.avatarHero) }
  CallControls { CallButton(LwIcons.MicOff, "Muted", {}, on = true); CallButton(LwIcons.Videocam, "Camera", {}, on = false); CallButton(LwIcons.VolumeUp, "Speaker", {}, on = false) }
  CallControls { CallButton(LwIcons.CallEnd, "End", {}, kind = CallButtonKind.End) }
  CallControls { CallButton(LwIcons.CallEnd, "Decline", {}, kind = CallButtonKind.End); CallButton(LwIcons.Call, "Answer", {}, kind = CallButtonKind.Answer) }
}
@Preview(widthDp = 360) @Composable fun CallParts() = LinkWellTheme(darkTheme = false) { Call() }
@Preview(widthDp = 360, fontScale = 2f) @Composable fun CallPartsBig() = LinkWellTheme(darkTheme = false) { Call() }
