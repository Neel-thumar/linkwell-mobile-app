package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.linkwell.app.HelpTopic
import com.linkwell.app.data.LocalCounts
import com.linkwell.app.data.LockAfter
import com.linkwell.app.data.ThemeMode
import com.linkwell.app.data.db.ChatUsage
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.app.update.UpdateState
import com.linkwell.core.account.AccountFlows.ScriptSetup
import com.linkwell.core.update.AppRelease
import java.io.File
import java.time.Instant

// Drawn without a phone: android --no-metrics preview render :app --fqn=com.linkwell.app.ui.settings.SettingsPreviewsKt.YouBoth -o <folder>
// "Both" = light beside dark, 360 dp each. "Big" = 200% text. The low dpi keeps tall pages in one picture.

private const val PHONE = "spec:width=720dp,height=900dp,dpi=240"
private const val TALL = "spec:width=720dp,height=1500dp,dpi=240"
private const val LONG = "spec:width=720dp,height=2200dp,dpi=160"

@Composable
private fun Phones(content: @Composable () -> Unit) = Row {
  for (dark in listOf(false, true)) LinkWellTheme(darkTheme = dark, reducedMotion = true) { Box(Modifier.weight(1f)) { content() } }
}

@Composable private fun You(version: String?) = YouContent("Priya Shah", hasPhoto = false, photoBusy = false, newVersion = version, avatar = { Avatar("Priya Shah", Sizes.avatarHero) }, onPhoto = {}, open = {}, back = {})
@Preview(device = TALL) @Composable fun YouBoth() = Phones { You("1.5.0") }
@Preview(device = LONG, fontScale = 2f) @Composable fun YouBig() = Phones { You("1.5.0") }

@Preview(device = PHONE) @Composable fun AddPhoneBoth() = Phones { AddPhoneContent(onShow = {}, back = {}) }
@Preview(device = LONG, fontScale = 2f) @Composable fun AddPhoneBig() = Phones { AddPhoneContent(onShow = {}, back = {}) }

private val phones = PhonesState.Ready(
  listOf(
    MyPhone("a", "Samsung SM-A546B", PhoneKind.Phone, current = true, added = "2026-10-21T10:00:00Z"), MyPhone("b", "OPPO CPH2495", PhoneKind.Phone, sessionIds = listOf("s"), lastUsed = "2026-12-12T10:00:00Z", added = "2026-11-03T10:00:00Z"),
    MyPhone("c", "Added phone", PhoneKind.Phone), MyPhone("d", "My computer", PhoneKind.Computer),
  ),
  true,
)
@Composable private fun PhonesIn(state: PhonesState) = PhonesContent(state, { false }, false, onSignOut = {}, onRetry = {}, onPassword = {}, onAdd = {}, back = {})
@Preview(device = PHONE) @Composable fun PhonesBoth() = Phones { PhonesIn(phones) }
@Preview(device = LONG, fontScale = 2f) @Composable fun PhonesBig() = Phones { PhonesIn(phones) }
@Preview(device = PHONE) @Composable fun PhonesOffline() = Row {
  val states = listOf(PhonesState.Failed("Couldn't connect. Check your internet, or try again in a minute."), PhonesState.NeedsPassword)
  states.forEach { LinkWellTheme(darkTheme = false, reducedMotion = true) { Box(Modifier.weight(1f)) { PhonesIn(it) } } }
}
@Preview(device = PHONE) @Composable fun PhonesDialog() = Phones {
  Surface(color = LinkWellTheme.colors.line) {
    val p = phones.phones[1]
    Box(Modifier.padding(Space.m)) { DialogBody("Sign out ${p.name}?", { ConfirmButtons("Sign out", true, null, {}, {}, {}) }) { SignOutBody(signOutWords(p.copy(sameName = true), true)) } }
  }
}

@Composable private fun Look(scale: Float) = LookContent(ThemeMode.SYSTEM, scale, true, {}, {}, {}, {}, {})
@Preview(device = PHONE) @Composable fun LookBoth() = Phones { Look(1f) }
@Preview(device = TALL, fontScale = 2f) @Composable fun LookBig() = Phones { Look(1.3f) }

@Composable private fun Privacy() = PrivacyContent(true, LockAfter.ONE_MINUTE, false, onLock = {}, onAfter = {}, onHide = {}, back = {})
@Preview(device = PHONE) @Composable fun PrivacyBoth() = Phones { Privacy() }
@Preview(device = LONG, fontScale = 2f) @Composable fun PrivacyBig() = Phones { Privacy() }

private val counts = LocalCounts(412, 6, 3)
private val usage = listOf(ChatUsage("1", "Goa trip", false, 230, 48_000_000), ChatUsage("2", "Priya Shah", true, 160, 9_400_000), ChatUsage("3", "Aunt Meena", true, 22, 40_000))
@Composable private fun Storage(chats: List<ChatUsage>, saving: SaveState) = StorageContent(
  true, if (chats.isEmpty()) "212 kB" else "58 MB", chats.isEmpty(), chats, { if (it >= 1_000_000) "${it / 1_000_000} MB" else "${it / 1000} kB" }, saving, counts, { false }, onAuto = {}, onSave = {}, onChat = {}, onDelete = {}, back = {},
)
@Preview(device = PHONE) @Composable fun StorageBoth() = Phones { Storage(usage, SaveState.Idle) }
@Preview(device = PHONE) @Composable fun StorageEmpty() = Phones { Storage(emptyList(), SaveState.Idle) }
@Preview(device = LONG, fontScale = 2f) @Composable fun StorageBig() = Phones { Storage(usage, SaveState.Failed) }

@Preview(device = PHONE) @Composable fun AdvancedBoth() = Phones { AdvancedContent("communication-hub.onrender.com", {}, {}) }

@Preview(device = PHONE) @Composable fun HelpBoth() = Phones { HelpContent(HelpTopic.LostPhone, false) {} }
@Preview(device = LONG, fontScale = 2f) @Composable fun HelpBig() = Phones { HelpContent(HelpTopic.Alerts, true) {} }

@Composable private fun SignOut(saving: SaveState, offline: Boolean = false, ended: Boolean = false, busy: Boolean = false) =
  SignOutContent(Loss(counts, 2), true, saving, offline, if (ended) "Go back and enter your password. Then nothing is deleted." else null, busy, onAddPhone = {}, onSave = {}, onSignOut = {}, back = {})
@Preview(device = PHONE) @Composable fun SignOutBoth() = Phones { SignOut(SaveState.Idle) }
@Preview(device = LONG, fontScale = 2f) @Composable fun SignOutBig() = Phones { SignOut(SaveState.Idle, offline = true) }
@Preview(device = PHONE) @Composable fun SignOutSaved() = Phones { SignOut(SaveState.Saved(counts, Instant.parse("2026-12-23T14:05:00Z")), offline = true) }
@Preview(device = PHONE) @Composable fun SignOutFailed() = Phones { SignOut(SaveState.Failed, ended = true) }
@Preview(device = PHONE) @Composable fun SignOutSaving() = Phones { SignOut(SaveState.Saving(2, 6)) }

private val release = AppRelease("1.5.0", "## New look\n- **Bigger text** and calmer colours\n- Your messages wait and go out when you are connected\n\nThank you for testing.", "", 58_000_000, null, "2026-12-20T10:00:00Z", "")
@Composable private fun Update(state: UpdateState, allowed: Boolean = true) = UpdateContent("1.4.0", state, allowed, { "58 MB" }, onCheck = {}, onDownload = {}, onPage = {}, onAllow = {}, onInstall = {}, back = {})
@Preview(device = PHONE) @Composable fun UpdateAvailable() = Phones { Update(UpdateState.Available(release)) }
@Preview(device = PHONE) @Composable fun UpdateDownloading() = Phones { Update(UpdateState.Downloading(release, 0.4f)) }
@Preview(device = PHONE) @Composable fun UpdateReady() = Row {
  listOf(true, false).forEach { LinkWellTheme(darkTheme = false, reducedMotion = true) { Box(Modifier.weight(1f)) { Update(UpdateState.Ready(release, File("x")), it) } } }
}
@Preview(device = PHONE) @Composable fun UpdateFailed() = Phones { Update(UpdateState.Failed("The download didn't finish. Check your internet and try again.", release)) }
@Preview(device = PHONE) @Composable fun UpdateIdle() = Phones { Update(UpdateState.UpToDate("1.4.0")) }
@Preview(device = TALL, fontScale = 2f) @Composable fun UpdateBig() = Phones { Update(UpdateState.Ready(release, File("x")), false) }

private val setup = ScriptSetup("c", "My computer", "https://communication-hub.onrender.com", "K7QF-29XM", "not-a-real-key-0000000000000000000000000000", "dev_01J9ZK3W7Y")
@Composable private fun Steps(left: Long, connected: Boolean = false) = ComputerStepsContent(setup, left, connected, false, onCopy = { _, _ -> }, onOpen = {}, onNewCode = {}, back = {})
@Preview(device = PHONE) @Composable fun ComputerName() = Phones { ComputerNameContent("My computer", {}, false, null, onNext = {}, back = {}) }
@Preview(device = TALL) @Composable fun ComputerSteps() = Phones { Steps(581_000) }
@Preview(device = LONG, fontScale = 2f) @Composable fun ComputerStepsBig() = Phones { Steps(581_000) }
@Preview(device = TALL) @Composable fun ComputerStepsOther() = Row {
  listOf(false, true).forEach { LinkWellTheme(darkTheme = false, reducedMotion = true) { Box(Modifier.weight(1f)) { Steps(if (it) 5_000 else 0, it) } } }
}
@Preview(device = PHONE) @Composable fun ComputerAgain() = Phones { ComputerAgainContent(false, codeProblem(com.linkwell.core.hub.HubException.BadRequest("")), onNext = {}, back = {}) }

@Preview(device = PHONE) @Composable fun NotificationsOn() = Phones { NotificationsContent(available = true, allowed = true, calls = true, fullScreen = false) }
@Preview(device = PHONE) @Composable fun NotificationsOff() = Phones { NotificationsContent(available = true, allowed = false, calls = true, fullScreen = true) }
@Preview(device = PHONE) @Composable fun NotificationsNotYet() = Phones { NotificationsContent(available = false, allowed = false, calls = false, fullScreen = true) }
@Preview(device = LONG, fontScale = 2f) @Composable fun NotificationsBig() = Phones { NotificationsContent(available = true, allowed = true, calls = true, fullScreen = false) }
