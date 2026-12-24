package com.linkwell.app.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ChatCodeKey
import com.linkwell.app.ChatExit
import com.linkwell.app.ChatPrivacyKey
import com.linkwell.app.ComputerSetupKey
import com.linkwell.app.MediaFilesKey
import com.linkwell.app.StarredKey
import com.linkwell.app.WallpaperKey
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.sync.Connection
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.KnownFaces
import com.linkwell.app.ui.common.plural
import com.linkwell.app.ui.common.presenceText
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.push.FOREVER
import com.linkwell.app.ui.common.dayAndTime
import com.linkwell.app.ui.settings.MuteDialog
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ConfirmButtons
import com.linkwell.app.ui.components.ConfirmDialog
import com.linkwell.app.ui.components.DialogText
import com.linkwell.app.ui.components.InputDialog
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwDialog
import com.linkwell.app.ui.components.LwIconButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwMenu
import com.linkwell.app.ui.components.LwMenuDivider
import com.linkwell.app.ui.components.LwMenuItem
import com.linkwell.app.ui.components.LwRow
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.LwSheet
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.PeerAvatar
import com.linkwell.app.ui.components.SettingItem
import com.linkwell.app.ui.components.SettingSection
import com.linkwell.app.ui.components.SettingSwitch
import com.linkwell.app.ui.components.SheetRow
import com.linkwell.app.ui.components.SkeletonRows
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.components.Spinner
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.account.NeedsAccountException
import com.linkwell.core.chat.Peer
import com.linkwell.core.chat.format
import com.linkwell.core.hub.MemberDto
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Who can read a chat, in one sentence. The technical side is in [ChatPrivacyScreen]. */
internal enum class ChatPrivacy(val sentence: String) {
  Private("Private: only people in this chat can read it"),
  Locked("This phone can't open this chat yet"),
  CodeChanged("The code of this chat changed. Scan the new one to read new messages."),
  Open("Not private: LinkWell can read this chat"),
}

internal data class InfoPerson(
  val accountId: String, val name: String, val me: Boolean = false, val owner: Boolean = false, val readOnly: Boolean = false,
  val online: Boolean = false, val deviceId: String? = null, val photo: String? = null,
)

/** [people] null = loading, or could not be loaded ([peopleFailed]). */
internal data class ChatInfoState(
  val title: String,
  /** What it is called without the name I gave it. */
  val realName: String? = null,
  val kind: AvatarKind = AvatarKind.Person,
  val group: Boolean = false,
  val presence: String? = null,
  val online: Boolean = false,
  val deviceId: String? = null,
  val photo: String? = null,
  val waiting: Boolean = false,
  val gone: Boolean = false,
  val canRenameGroup: Boolean = false,
  val canShowCode: Boolean = false,
  val hasComputer: Boolean = false,
  val starred: Int = 0,
  val ownWallpaper: Boolean = false,
  val people: List<InfoPerson>? = null,
  val peopleFailed: Boolean = false,
  val iAmOwner: Boolean = false,
  val privacy: ChatPrivacy = ChatPrivacy.Private,
  val pinned: Boolean = false,
  /** Null: this server or this version has no notifications to mute. Else "On", or how long it is muted. */
  val alerts: String? = null,
  val muted: Boolean = false,
  val archived: Boolean = false,
  val messages: Int = 0,
  /** Null = not known (yet): none of the three ways out is shown then. */
  val exit: ChatExit? = null,
  val exitUnknown: Boolean = false,
  /** The [Runner][com.linkwell.app.ui.common.Runner] tag at work: "exit", "clear", "name" or a person's account id. */
  val busy: Any? = null,
)

internal class ChatInfoEvents(
  val back: () -> Unit = {}, val rename: () -> Unit = {}, val showCode: () -> Unit = {}, val media: () -> Unit = {}, val starred: () -> Unit = {},
  val wallpaper: () -> Unit = {}, val privacy: () -> Unit = {}, val reloadPeople: () -> Unit = {}, val setReadOnly: (InfoPerson, Boolean) -> Unit = { _, _ -> },
  val remove: (InfoPerson) -> Unit = {}, val pin: (Boolean) -> Unit = {}, val archive: (Boolean) -> Unit = {}, val save: () -> Unit = {},
  val mute: () -> Unit = {}, val computer: () -> Unit = {}, val clear: () -> Unit = {}, val exit: () -> Unit = {},
)

private sealed interface Ask {
  data object WhichName : Ask
  data object Mute : Ask
  data object MyName : Ask
  data object GroupName : Ask
  data object Clear : Ask
  data class Exit(val exit: ChatExit) : Ask
  data class Remove(val person: InfoPerson) : Ask
}

/** Everything about one chat: its name, its code, what was shared, who is in it, what this phone keeps, and the one way out. */
@Composable
fun ChatInfoScreen(chatId: String, open: (NavKey) -> Unit, back: () -> Unit, closeChat: () -> Unit) {
  val app = LocalContext.current.app
  val container = app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val dao = container.db.chats()
  val chat by remember(chatId) { dao.chatFlow(chatId).map { it?.toModel() } }.collectAsStateWithLifecycle(null)
  val prefs by remember(chatId) { dao.prefsFlow(chatId) }.collectAsStateWithLifecycle(null)
  val count by remember(chatId) { dao.messageCount(chatId) }.collectAsStateWithLifecycle(0)
  val starred by remember(chatId) { dao.starredIds(chatId) }.collectAsStateWithLifecycle(emptyList())
  val hello by remember(chatId) { dao.latestHello(chatId) }.collectAsStateWithLifecycle(null)
  val hasKey by remember(chatId) { container.hasKey(chatId) }.collectAsStateWithLifecycle(true)
  val keyVersion by container.keys.version.collectAsStateWithLifecycle()
  val peers by session.engine.peers.collectAsStateWithLifecycle()
  val connection by app.sync.connection.collectAsStateWithLifecycle()
  val connected = connection == Connection.CONNECTED

  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  val withAccount = rememberAccountGate(snackbar)
  val save = rememberChatExporter(snackbar)
  var ask by remember { mutableStateOf<Ask?>(null) }
  // Leaving happens here and not in the runner, which also finishes after the person went elsewhere.
  val push = app.push
  val canMute by push.available.collectAsStateWithLifecycle()
  val mutes by push.mutes.collectAsStateWithLifecycle()
  var finished by remember { mutableStateOf(false) }
  LaunchedEffect(finished) { if (finished) closeChat() }

  // From the hub; asked again when the connection comes back.
  var members by remember(chatId) { mutableStateOf<List<MemberDto>?>(null) }
  var membersFailed by remember(chatId) { mutableStateOf(false) }
  var membersVersion by remember { mutableIntStateOf(0) }
  val group = chat?.direct == false
  val gone = chat?.gone
  LaunchedEffect(chatId, group, gone, connected, membersVersion) {
    if (!group || gone != false) return@LaunchedEffect
    membersFailed = false
    val list = runCatching { withContext(Dispatchers.IO) { session.hub.members(chatId) } }.getOrNull()
    if (list != null) members = list else membersFailed = true
  }
  var exit by remember(chatId) { mutableStateOf<ChatExit?>(null) }
  var exitAsked by remember(chatId) { mutableStateOf(false) }
  LaunchedEffect(chatId, gone, connected) {
    if (gone == null) return@LaunchedEffect
    exit = withContext(Dispatchers.IO) { runCatching { container.chatExit(chatId) }.getOrNull() }
    exitAsked = true
  }
  var hasComputer by remember(chatId) { mutableStateOf(false) }
  LaunchedEffect(chatId, group, gone, connected) {
    if (group && gone == false && connected) chat?.let { c -> withContext(Dispatchers.IO) { runCatching { session.flows.computerOf(c) } }.onSuccess { hasComputer = it != null } }
  }
  var codeChanged by remember(chatId) { mutableStateOf(false) }
  LaunchedEffect(chatId, chat?.encrypted, keyVersion, connected) {
    if (chat?.encrypted == true && session.caps.keyId) codeChanged = withContext(Dispatchers.IO) {
      keyMatch(container.keys.history(chatId).map { it.keyId }, runCatching { hubKeyId(session, chatId) }.getOrNull()) == KeyMatch.NewerElsewhere
    }
  }

  /** Works with the account or, on servers that allow it, with this phone alone; asks for the password when neither does. */
  fun manage(tag: Any, onDone: suspend () -> Unit, block: suspend () -> Unit) {
    fun go() = runner.run(onDone, tag, onError = { e -> (e is NeedsAccountException).also { if (it) withAccount { manage(tag, onDone, block) } } }, block = block)
    if (session.flows.canTryManage()) go() else withAccount { go() }
  }

  fun setArchived(on: Boolean) { AppScope.launch { dao.updatePrefs(chatId) { it.copy(archived = on, pinnedAt = if (on) null else it.pinnedAt) } } }
  fun say(text: String) { scope.launch { snackbar.showSnackbar(text) } }

  val c = chat
  if (c == null) { LwScreen(title = "Chat info", back = back) {}; return }
  val here = peers.inChat(chatId)
  val known = if (c.direct && here.isEmpty()) KnownFaces.peek(chatId) else null
  val face = if (c.direct) here.firstOrNull { it.avatarVersion != null } ?: here.firstOrNull() else null
  val people = remember(members, here) { members?.let { peopleOf(it, session.identity.username, here) } }
  val waiting = session.engine.waitingForOther(c)
  val locked = c.encrypted && !hasKey
  val state = ChatInfoState(
    title = prefs?.customName ?: if (waiting) "New chat" else c.title, realName = c.title.takeIf { prefs?.customName != null && !waiting },
    kind = when { c.direct -> AvatarKind.Person; hello != null -> AvatarKind.Computer; else -> AvatarKind.Group },
    group = !c.direct, presence = if (c.gone) null else presenceText(here, !c.direct && !(hello != null && here.size <= 1))?.replaceFirstChar { it.uppercase() }, online = c.direct && here.any { it.online },
    deviceId = face?.deviceId ?: known?.deviceId, photo = if (face != null) face.avatarVersion else known?.version, waiting = waiting, gone = c.gone,
    canRenameGroup = !c.direct && c.format.supportsProtocol && !c.gone && !c.readOnly && !locked,
    // A read-only member may not invite, and a code without the chat's key would open nothing.
    hasComputer = hasComputer && !c.gone && !locked,
    canShowCode = !c.gone && !c.readOnly && !locked,
    starred = starred.size, ownWallpaper = prefs?.wallpaper != null, people = people, peopleFailed = membersFailed, iAmOwner = people?.any { it.me && it.owner } == true,
    privacy = when { !c.encrypted -> ChatPrivacy.Open; !hasKey -> ChatPrivacy.Locked; codeChanged -> ChatPrivacy.CodeChanged; else -> ChatPrivacy.Private },
    alerts = if (canMute && !c.gone && !waiting) alertsWords(mutes[chatId]) else null, muted = chatId in mutes,
    pinned = prefs?.pinnedAt != null, archived = prefs?.archived == true, messages = count, exit = exit, exitUnknown = exitAsked && exit == null,
    busy = listOf("exit", "clear", "name", "mute").firstOrNull { runner.isBusy(it) } ?: people?.firstOrNull { runner.isBusy(it.accountId) }?.accountId,
  )
  ChatInfoContent(state, snackbar, ChatInfoEvents(
    back = back, rename = { ask = if (state.canRenameGroup) Ask.WhichName else Ask.MyName }, showCode = { withAccount { open(ChatCodeKey(chatId)) } }, computer = { open(ComputerSetupKey(chatId)) },
    media = { open(MediaFilesKey(chatId)) }, starred = { open(StarredKey(chatId)) }, wallpaper = { open(WallpaperKey(chatId)) }, privacy = { open(ChatPrivacyKey(chatId)) },
    reloadPeople = { membersVersion++ },
    setReadOnly = { p, on -> manage(p.accountId, { membersVersion++ }) { session.flows.setReadOnly(chatId, p.accountId, on) } },
    remove = { ask = Ask.Remove(it) },
    pin = { on -> AppScope.launch { dao.updatePrefs(chatId) { it.copy(pinnedAt = if (on) System.currentTimeMillis() else null) } } },
    archive = ::setArchived, mute = { if (state.muted) runner.run(tag = "mute") { push.unmute(chatId) } else ask = Ask.Mute },
    save = { save(chatId) }, clear = { ask = Ask.Clear }, exit = { exit?.let { ask = Ask.Exit(it) } },
  ))

  val close = { ask = null }
  when (val a = ask) {
    null -> Unit
    Ask.WhichName -> LwSheet(close, "Rename") {
      SheetRow("For everyone", LwIcons.Group, detail = "Everyone in the group sees the new name") { ask = Ask.GroupName }
      SheetRow("Only for me", LwIcons.Person, detail = "Only you see it, on this phone") { ask = Ask.MyName }
    }
    Ask.Mute -> MuteDialog(close) { how -> runner.run(tag = "mute") { push.mute(chatId, how) } }
    Ask.MyName -> RenameForMeDialog(chatId, prefs?.customName, c.title.takeIf { !waiting }, close)
    Ask.GroupName -> InputDialog("Rename the group", "Group name", "Save", close, body = "Everyone in the group sees the new name.", initial = c.sharedName ?: c.title) { name ->
      runner.run(tag = "name") { session.engine.renameGroup(chatId, name) }
    }
    Ask.Clear -> clearWords(count).let { w ->
      ConfirmDialog(w.title, w.body, w.confirm, close, saferText = "Save a copy first", onSafer = { save(chatId) }) {
        runner.run(onDone = { snackbar.showSnackbar("Messages deleted from this phone") }, tag = "clear") { container.clearHistory(chatId) }
      }
    }
    is Ask.Remove -> ConfirmDialog("Remove ${a.person.name}?", "They get no new messages. They keep what they already have.", "Remove", close) {
      manage(a.person.accountId, { membersVersion++; snackbar.showSnackbar("${a.person.name} was removed") }) { session.flows.removeMember(chatId, a.person.accountId) }
    }
    is Ask.Exit -> exitWords(a.exit, state.title, state.group && state.kind != AvatarKind.Computer, count).let { w ->
      val losesCopy = a.exit != ChatExit.LEAVE && count > 0
      val archive = a.exit == ChatExit.DELETE_FOR_EVERYONE && prefs?.archived != true
      LwDialog(w.title, close, buttons = {
        if (archive) LwButton("Archive it instead", { close(); setArchived(true); say("Moved to Archived") }, Modifier.fillMaxWidth(), ButtonKind.Secondary)
        ConfirmButtons(w.confirm, true, if (losesCopy) "Save a copy first" else null, { save(chatId) }, close, onConfirm = {
        when (a.exit) {
          // The list learns of it with the next check too, so a failure there must not look like a failure to leave.
          ChatExit.LEAVE -> manage("exit", { finished = true }) { session.flows.leave(chatId); runCatching { session.engine.refreshChats() } }
          ChatExit.DELETE_FOR_EVERYONE -> manage("exit", { finished = true }) {
            session.flows.deleteForEveryone(chatId)
            runCatching { session.engine.refreshChats() }
            container.deleteChatLocally(chatId)
          }
          ChatExit.REMOVE_FROM_PHONE -> runner.run(onDone = { finished = true }, tag = "exit") { container.deleteChatLocally(chatId) }
        }
        })
      }) { DialogText(w.body) }
    }
  }
}

/** My own name for a chat, from the chat list and from Chat info. [original]: what it is called without mine, null while that is only my own name. */
@Composable
internal fun RenameForMeDialog(chatId: String, mine: String?, original: String?, onDismiss: () -> Unit) {
  val dao = LocalContext.current.app.container.db.chats()
  InputDialog(
    "Rename for me", "Name", "Save", onDismiss, allowEmpty = true, initial = mine.orEmpty(),
    body = "Only you see this name, on this phone." + original?.let { " Leave it empty to use “$it” again." }.orEmpty(),
  ) { name -> AppScope.launch { dao.updatePrefs(chatId) { it.copy(customName = name.ifEmpty { null }) } } }
}

/** The people of a group, me first. Photos and presence come from the phones they use. */
internal fun peopleOf(members: List<MemberDto>, myName: String, peers: List<Peer>): List<InfoPerson> = members.map { m ->
  val theirs = peers.filter { it.name == m.username }
  val face = theirs.firstOrNull { it.avatarVersion != null } ?: theirs.firstOrNull()
  InfoPerson(m.accountId, m.username, m.username == myName, m.role == "owner", m.role == "readonly", theirs.any { it.online }, face?.deviceId, face?.avatarVersion)
}.sortedByDescending { it.me }

/** [until]: when the mute ends (epoch ms), null = not muted. */
internal fun alertsWords(until: Long?): String = when (until) {
  null -> "No notifications for new messages. Calls still ring."
  FOREVER -> "Muted until you turn them on."
  else -> "Muted until ${dayAndTime(Instant.ofEpochMilli(until).toString())}."
}

internal data class Question(val title: String, val body: String, val confirm: String)

/** What [com.linkwell.app.AppContainer.clearHistory] does, in words. */
internal fun clearWords(messages: Int, title: String? = null) = Question(
  "Delete all messages in ${title ?: "this chat"}?",
  (if (messages == 1) "The message is" else "All $messages messages are") + " deleted from this phone, with photos and files. Others keep theirs. You can't undo this.",
  "Delete messages",
)

/** The words of a way out. They must say exactly what the code above does: only leaving keeps the messages on this phone. [messages] null: not counted. */
internal fun exitWords(exit: ChatExit, title: String, group: Boolean, messages: Int?): Question = when (exit) {
  ChatExit.LEAVE -> Question(if (group) "Leave $title?" else "Leave the chat with $title?", "You won't get new messages. Old ones stay on this phone.", "Leave")
  ChatExit.DELETE_FOR_EVERYONE -> (if (group) "group" else "chat").let { Question("End this $it?", "Nobody can write here again. It disappears from your phone. Others keep their messages.", "End $it") }
  ChatExit.REMOVE_FROM_PHONE -> Question(
    "Remove $title from this phone?",
    when (messages) {
      null -> "Its messages and photos are deleted from this phone. Others keep theirs. You can't undo this."
      0 -> "The chat disappears from your list."
      1 -> "Its message is deleted from this phone, with photos and files. You can't undo this."
      else -> "Its $messages messages are deleted from this phone, with photos and files. You can't undo this."
    },
    "Remove",
  )
}

@Composable
internal fun ChatInfoContent(s: ChatInfoState, snackbar: SnackbarHostState, on: ChatInfoEvents) = LwScreen(title = if (s.kind == AvatarKind.Computer) "Computer info" else if (s.group) "Group info" else "Chat info", back = on.back, snackbar = snackbar) {
  val c = LinkWellTheme.colors
  Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter).padding(top = Space.s), horizontalAlignment = Alignment.CenterHorizontally) {
    if (s.waiting) Avatar(s.title, Sizes.avatarHero, icon = LwIcons.QrCode)
    else PeerAvatar(s.deviceId, s.photo, s.title, Sizes.avatarHero, kind = s.kind, online = s.online)
    Text(s.title, style = MaterialTheme.typography.headlineSmall, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Space.m).semantics { heading() })
    val lines = listOfNotNull(
      s.realName?.let { if (s.group) "The group's own name: $it" else "Their own name: $it" },
      when { s.gone -> "You're no longer in this chat"; s.waiting -> "Waiting for your friend to scan the code"; else -> listOfNotNull(s.people?.takeIf { s.kind != AvatarKind.Computer || it.size > 1 }?.let { if (it.size == 1) "1 person" else "${it.size} people" }, s.presence).joinToString(" · ").ifEmpty { null } },
    )
    lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.inkSoft, textAlign = TextAlign.Center) }
    LwButton("Rename", on.rename, kind = ButtonKind.Text, busy = s.busy == "name")
  }

  if (s.canShowCode) SettingItem(
    if (s.group && s.kind != AvatarKind.Computer) "Add people" else "Show code", if (s.group && s.kind != AvatarKind.Computer) LwIcons.PersonAdd else LwIcons.QrCode, opens = true, onClick = on.showCode,
    detail = when { s.kind == AvatarKind.Computer -> "To open this chat on another phone. Anyone who scans it can join, for 7 days"; s.group -> "Shows the group's code. Anyone who scans it can join, for 7 days"; s.waiting -> "Your friend scans it to start this chat"; else -> "If ${s.title} can't open this chat, they scan this. Show it to nobody else." },
  )
  if (s.hasComputer) SettingItem("Set up the computer again", LwIcons.Computer, detail = "Makes a new code for its script", opens = true, onClick = on.computer)
  SettingItem("Photos and files", LwIcons.Photos, opens = true, onClick = on.media)
  SettingItem("Starred messages", LwIcons.Star, value = if (s.starred > 0) "${s.starred}" else "None yet", opens = true, onClick = on.starred)
  SettingItem("Wallpaper", LwIcons.Palette, value = if (s.ownWallpaper) "Only for this chat" else "Same as your other chats", opens = true, onClick = on.wallpaper)

  if (s.group && !s.gone && (s.people == null || s.kind != AvatarKind.Computer || s.people.size > 1)) SettingSection("People") {
    when {
      s.people != null -> s.people.forEach { PersonRow(it, s, on) }
      s.peopleFailed -> Notice("Couldn't load the people in this group.", icon = LwIcons.CloudOff, action = "Try again", onAction = on.reloadPeople)
      else -> SkeletonRows(2)
    }
  }

  s.alerts?.let { words ->
    SettingSection("Notifications") {
      if (s.muted) SettingItem("Turn notifications on", LwIcons.Alerts, detail = "$words Calls still ring.", busy = s.busy == "mute", onClick = on.mute)
      else SettingItem("Mute this chat", LwIcons.AlertsOff, detail = words, busy = s.busy == "mute", onClick = on.mute)
    }
  }

  SettingSection("Privacy") {
    SettingItem(
      s.privacy.sentence, when (s.privacy) { ChatPrivacy.Private -> LwIcons.LockOutline; ChatPrivacy.Open -> LwIcons.LockOpen; else -> LwIcons.Warning }, opens = true, onClick = on.privacy,
    )
  }

  SettingSection("On this phone") {
    SettingSwitch("Pin to top", LwIcons.Pin, s.pinned, on.pin)
    SettingSwitch("Archive", LwIcons.Archive, s.archived, on.archive, detail = "Keeps it out of your chat list")
    if (s.messages > 0) {
      SettingItem("Save a copy", LwIcons.Save, detail = "${plural(s.messages, "message")} as a text file. Anyone who gets the file can read it.", onClick = on.save)
      SettingItem("Delete messages from this phone", LwIcons.Clean, detail = "Others keep theirs", danger = true, busy = s.busy == "clear", onClick = on.clear)
    }
  }

  Column(Modifier.padding(top = Space.l)) {
    when (s.exit) {
      ChatExit.LEAVE -> SettingItem(if (s.group && s.kind != AvatarKind.Computer) "Leave group" else "Leave chat", LwIcons.Logout, detail = "You stop getting messages", danger = true, busy = s.busy == "exit", onClick = on.exit)
      ChatExit.DELETE_FOR_EVERYONE -> SettingItem(if (s.group && s.kind != AvatarKind.Computer) "End this group" else "End this chat", LwIcons.Delete, detail = "Nobody can write here again. Others keep their messages.", danger = true, busy = s.busy == "exit", onClick = on.exit)
      ChatExit.REMOVE_FROM_PHONE -> SettingItem("Remove from this phone", LwIcons.Delete, detail = "Deletes the chat and its messages here", danger = true, busy = s.busy == "exit", onClick = on.exit)
      null -> if (s.exitUnknown) Text(
        "To leave or end this chat, connect to the internet first.", style = MaterialTheme.typography.bodySmall, color = c.inkSoft, modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.s),
      )
    }
    SlowNote(s.busy == "exit", Modifier.padding(horizontal = Space.gutter))
  }
}

@Composable
private fun PersonRow(p: InfoPerson, s: ChatInfoState, on: ChatInfoEvents) {
  val words = listOfNotNull(if (p.owner) "Made this group" else null, if (p.readOnly) "Can read, can't write" else null, if (p.online) "Online" else null).joinToString(" · ")
  var menu by remember { mutableStateOf(false) }
  LwRow(
    if (p.me) "You" else p.name, subtitle = words.ifEmpty { null }?.let(::AnnotatedString),
    leading = { PeerAvatar(p.deviceId, p.photo, p.name, Sizes.avatarSmall, online = p.online) },
    trailing = if (!s.iAmOwner || p.me || p.owner) null else ({
      if (s.busy == p.accountId) Spinner(Sizes.iconSmall) else Box {
        LwIconButton(LwIcons.More, "Options for ${p.name}", { menu = true }, tint = LinkWellTheme.colors.inkSoft)
        LwMenu(menu, { menu = false }) {
          if (p.readOnly) LwMenuItem("Let them write", LwIcons.Edit) { menu = false; on.setReadOnly(p, false) }
          else LwMenuItem("Only let them read", LwIcons.Visibility) { menu = false; on.setReadOnly(p, true) }
          LwMenuDivider()
          LwMenuItem("Remove from group", LwIcons.PersonRemove, danger = true) { menu = false; on.remove(p) }
        }
      }
    }),
  )
}
