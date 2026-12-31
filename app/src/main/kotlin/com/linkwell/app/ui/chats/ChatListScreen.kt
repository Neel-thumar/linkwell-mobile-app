package com.linkwell.app.ui.chats

import androidx.compose.foundation.layout.Spacer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ui.theme.VoiceLook
import com.linkwell.app.ui.voice.VoiceButton
import com.linkwell.app.VoiceKey
import com.linkwell.app.AddPhoneKey
import com.linkwell.app.AgentRoomsKey
import com.linkwell.app.ArchivedKey
import com.linkwell.app.ChatCodeKey
import com.linkwell.app.ChatInfoKey
import com.linkwell.app.ChatKey
import com.linkwell.app.ComputerSetupKey
import com.linkwell.app.ComputersKey
import com.linkwell.app.InviteKey
import com.linkwell.app.MyCodeKey
import com.linkwell.app.NewGroupKey
import com.linkwell.app.UpdateKey
import com.linkwell.app.YouKey
import com.linkwell.app.app
import com.linkwell.app.messageKey
import com.linkwell.app.push.AlertsNote
import com.linkwell.app.push.alertsNoteFor
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.common.line
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ButtonStack
import com.linkwell.app.ui.components.ChatListRow
import com.linkwell.app.ui.components.ConnectionLine
import com.linkwell.app.ui.components.ConnectionState
import com.linkwell.app.ui.components.CountBadge
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.FilterToggle
import com.linkwell.app.ui.components.FloatingAction
import com.linkwell.app.ui.components.HomeTopBar
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwRow
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.LwTopBar
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.PeerAvatar
import com.linkwell.app.ui.components.SearchField
import com.linkwell.app.ui.components.SectionTitle
import com.linkwell.app.ui.components.SkeletonRows
import com.linkwell.app.ui.components.listPadding
import com.linkwell.app.ui.qr.rememberCanInvite
import com.linkwell.app.ui.qr.rememberCodeScanner
import com.linkwell.app.ui.settings.rememberTurnOnNotifications
import com.linkwell.app.ui.share.ChatShortcuts
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.app.update.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Home: the chat list. [archived] shows only archived chats (from the "Archived" row). The list is worked out in [HomeModel]; the
 * connection and who is online are read only by the small parts that show them, so they never redraw the list.
 */
@Composable
fun ChatListScreen(open: (NavKey) -> Unit, archived: Boolean = false, back: () -> Unit = {}) {
  val context = LocalContext.current
  val container = context.app.container
  val sync = context.app.sync
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val model = viewModel(key = "home-${session.identity.deviceId}") { HomeModel(context.applicationContext) }
  val state by model.state.collectAsStateWithLifecycle()
  val faces = model.faces.collectAsStateWithLifecycle()
  val voiceButton by container.prefs.voiceButton.collectAsStateWithLifecycle()
  val look by container.prefs.voiceLook.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val runner = rememberRunner(snackbar)
  val withAccount = rememberAccountGate(snackbar)
  val scan = rememberCodeScanner(snackbar)
  // Kept as an id, so the open sheet shows the chat as it is now.
  var pressed by rememberSaveable { mutableStateOf<String?>(null) }
  val tap = { line: ChatLine -> if (line.waiting) withAccount { open(ChatCodeKey(line.id)) } else open(ChatKey(line.id)) }

  if (archived) {
    ArchivedContent(state, faces, snackbar, back, tap) { pressed = it.id }
  } else {
    var starting by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    val hits by produceState<Hits?>(null, query) {
      if (query.isBlank()) { value = null; return@produceState }
      delay(200)
      value = Hits(query, model.search(query))
    }
    val connection = sync.connection.collectAsStateWithLifecycle()
    val freshness = rememberFreshness(sync.lastChecked)
    LaunchedEffect(model) { withContext(Dispatchers.IO) { model.shortcuts.collect { ChatShortcuts.update(context, it) } } }
    BackHandler(query.isNotEmpty()) { query = "" }
    val showCode = { withAccount { open(MyCodeKey) } }

    HomeContent(
      state, faces, { homeLine(connection.value.line, freshness.value) }, query, hits, rememberHomeNote(state, model, open), checking, snackbar,
      HomeEvents(
        you = { open(YouKey) }, query = { query = it }, tryNow = sync::refreshNow, tap = tap, press = { pressed = it.id },
        hit = { open(messageKey(it.chatId, it.localId)) }, newChat = { starting = true }, voice = if (voiceButton && !archived) ({ open(VoiceKey()) }) else null, look = look, showCode = showCode, scan = scan, group = { withAccount { open(NewGroupKey) } },
        aiChats = { open(AgentRoomsKey) }, archive = { open(ArchivedKey) },
        check = {
          scope.launch {
            checking = true
            val ok = try { sync.refreshAndWait() } finally { checking = false }
            // When it failed for long, the line under the search field already says so.
            if (ok) snackbar.showSnackbar("Checked just now")
            else if (connection.value.line == ConnectionState.Fine) snackbar.showSnackbar("Couldn't connect. Check your internet, or try again in a minute.")
          }
        },
      ),
    ) {
      val version by container.prefs.myAvatarVersion.collectAsStateWithLifecycle()
      PeerAvatar(session.identity.deviceId, version, session.identity.username, Sizes.avatarSmall)
    }
    if (starting) NewChatSheet(
      NewChatActions(
        showCode = showCode, scan = scan, group = { withAccount { open(NewGroupKey) } }, aiAgent = { open(AgentRoomsKey) },
        computer = { withAccount { open(ComputerSetupKey()) } },
        terminal = if (session.caps.terminal) ({ withAccount { open(ComputersKey) } }) else null, invite = if (rememberCanInvite()) ({ withAccount { open(InviteKey) } }) else null,
      ),
    ) { starting = false }
  }

  pressed?.let { id ->
    val line = state.all?.firstOrNull { it.id == id }
    if (line != null) ChatRowSheet(line, snackbar, scope, runner, { pressed = null }, openInfo = { open(ChatInfoKey(id)) }, showCode = { withAccount { open(ChatCodeKey(id)) } })
  }
}

/** Messages found for [query]; the text in the field may be newer. */
internal class Hits(val query: String, val list: List<HitLine>)

/** The one note above the list. */
internal class HomeNote(val title: String?, val text: String, val icon: @Composable () -> Painter, val action: String?, val onAction: () -> Unit, val onClose: () -> Unit)

@Composable
private fun rememberHomeNote(state: HomeState, model: HomeModel, open: (NavKey) -> Unit): HomeNote? {
  val context = LocalContext.current
  val updates = context.app.updates
  val update by updates.state.collectAsStateWithLifecycle()
  val dismissed by updates.dismissed.collectAsStateWithLifecycle()
  val notes = remember { HomeNotes.get(context) }
  val alertsClosed by notes.alertsClosed.collectAsStateWithLifecycle()
  val askClosed by notes.askClosed.collectAsStateWithLifecycle()
  val available by context.app.push.available.collectAsStateWithLifecycle()
  val allowed by context.app.push.allowed.collectAsStateWithLifecycle()
  val alerts = alertsNoteFor(available, allowed) { if (it == AlertsNote.TurnOn) askClosed else alertsClosed }
  // Asked once: whatever the answer is, the way back is under You, Notifications.
  val turnOn = rememberTurnOnNotifications { notes.closeAsk() }
  val backupClosed by notes.backupClosed.collectAsStateWithLifecycle()
  val real = state.chats.count { !it.waiting && !it.gone }
  // Only once the other notes are out of the way, and only when it is true: asks the server for my other phones.
  val quiet = alerts == AlertsNote.None
  val onlyHere by produceState(false, quiet && !backupClosed && real >= BACKUP_NOTE_FROM) {
    value = quiet && !backupClosed && real >= BACKUP_NOTE_FROM && model.isMyOnlyPhone()
  }
  val release = (update as? UpdateState.Available)?.release?.takeIf { it.version != dismissed }
  return when {
    release != null -> HomeNote(null, "Version ${release.version} is available.", { LwIcons.Download }, "See what's new", { open(UpdateKey) }) { updates.dismiss(release.version) }
    alerts == AlertsNote.TurnOn && real > 0 -> askNote(turnOn) { notes.closeAsk() }
    alerts == AlertsNote.NotYet && real > 0 -> alertsNote { notes.closeAlerts() }
    onlyHere && !backupClosed -> backupNote({ open(AddPhoneKey) }) { notes.closeBackup() }
    else -> null
  }
}

internal fun alertsNote(close: () -> Unit) =
  HomeNote(null, "Open LinkWell to get messages. It can't alert you yet.", { LwIcons.AlertsOff }, null, {}, close)

/** Said before Android's own question, which gives no reason. */
internal fun askNote(turnOn: () -> Unit, close: () -> Unit) =
  HomeNote(null, "Turn on notifications, so you notice new messages and calls when LinkWell is closed.", { LwIcons.Alerts }, "Turn on", turnOn, close)

private const val BACKUP_NOTE_FROM = 3

internal fun backupNote(addPhone: () -> Unit, close: () -> Unit) = HomeNote(
  null, "Your chats are only on this phone. If you lose it, they are hard to get back.",
  { LwIcons.Devices }, "Add another phone", addPhone, close,
)

/** What the line under the search field says: trouble first, then whether the list is fresh. */
internal fun homeLine(link: ConnectionState, freshness: ConnectionState): ConnectionState = if (link != ConnectionState.Fine) link else freshness

private const val LONG_AWAY_MS = 5 * 60_000L
internal fun wasAwayLong(lastChecked: Long?, now: Long): Boolean = lastChecked == null || now - lastChecked > LONG_AWAY_MS

/** Coming back after a while: Checking at once, UpToDate for a moment when it is done, Fine otherwise. */
@Composable
private fun rememberFreshness(lastChecked: StateFlow<Long?>): State<ConnectionState> {
  val state = remember { mutableStateOf(ConnectionState.Fine) }
  val scope = rememberCoroutineScope()
  LifecycleStartEffect(lastChecked) {
    val now = System.currentTimeMillis()
    val job = if (!wasAwayLong(lastChecked.value, now)) null else {
      state.value = ConnectionState.Checking
      scope.launch {
        lastChecked.first { it != null && it >= now }
        state.value = ConnectionState.UpToDate
        delay(2_500)
        state.value = ConnectionState.Fine
      }
    }
    onStopOrDispose { job?.cancel(); state.value = ConnectionState.Fine }
  }
  return state
}

internal class HomeEvents(
  val you: () -> Unit = {}, val query: (String) -> Unit = {}, val tryNow: () -> Unit = {}, val tap: (ChatLine) -> Unit = {}, val press: (ChatLine) -> Unit = {},
  val hit: (HitLine) -> Unit = {}, val newChat: () -> Unit = {}, /** Null: hidden in the voice settings. */ val voice: (() -> Unit)? = null, val look: VoiceLook = VoiceLook.Galaxy, val showCode: () -> Unit = {}, val scan: () -> Unit = {}, val group: () -> Unit = {}, val aiChats: () -> Unit = {},
  val archive: () -> Unit = {}, val check: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeContent(
  state: HomeState, faces: State<Map<String, Face>>, connection: () -> ConnectionState, query: String, hits: Hits?, note: HomeNote?, checking: Boolean,
  snackbar: SnackbarHostState?, on: HomeEvents, myPhoto: @Composable () -> Unit,
) {
  val none = state.all?.isEmpty() == true
  val list = rememberLazyListState()
  // Only its icon while the person reads down the list, so it covers less of the rows.
  val wide by remember(list) { derivedStateOf { !list.canScrollBackward || list.lastScrolledBackward } }
  LwScreen(
    scroll = false, snackbar = snackbar, top = { HomeTopBar("Chats", on.you, myPhoto = myPhoto) },
    // While searching it would only cover what was found.
    floating = if (state.all == null || none || query.isNotBlank()) null else { {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        on.voice?.let { VoiceButton(on.look, it) }
        Spacer(Modifier.weight(1f))
        FloatingAction("New chat", LwIcons.Compose, on.newChat, Modifier.testTag("addNew"), wide)
      }
    } },
  ) {
    if (!none) SearchField(query, on.query, "Search", Modifier.padding(horizontal = Space.gutter, vertical = Space.s))
    ConnectionSlot(connection, on.tryNow)
    val pull = rememberPullToRefreshState()
    PullToRefreshBox(
      checking, on.check, Modifier.weight(1f).fillMaxWidth(), pull,
      indicator = {
        PullToRefreshDefaults.Indicator(pull, checking, Modifier.align(Alignment.TopCenter), containerColor = LinkWellTheme.colors.raised, color = LinkWellTheme.colors.accent)
      },
    ) {
      when {
        state.all == null -> Unit
        none -> NoChats(state, on)
        query.isNotBlank() -> Results(state.all.named(query), query, hits, faces, on)
        else -> Chats(state, faces, note, list, on)
      }
    }
  }
}

/** Reads the connection here, so a change redraws this line only. */
@Composable
private fun ConnectionSlot(connection: () -> ConnectionState, onTryNow: () -> Unit) = ConnectionLine(connection(), onTryNow)

@Composable
private fun NoChats(state: HomeState, on: HomeEvents) {
  if (state.emptiness == Emptiness.Unknown && state.aiChats == 0) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { SkeletonRows() }
    return
  }
  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    if (state.aiChats > 0) AiChatsRow(state.aiActive, state.aiUnread, on.aiChats)
    when (state.emptiness) {
      Emptiness.Unknown -> SkeletonRows()
      Emptiness.Unreachable -> EmptyState("Your chats aren't here yet", "They appear as soon as LinkWell can connect.")
      Emptiness.Certain -> EmptyState("No chats yet", "Sit next to a friend. One shows a code, the other scans it.") {
        ButtonStack {
          LwButton("Show my code", on.showCode, Modifier.fillMaxWidth(), icon = LwIcons.QrCode)
          LwButton("Scan a code", on.scan, Modifier.fillMaxWidth(), ButtonKind.Secondary, LwIcons.Scan)
          LwButton("New group", on.group, Modifier.fillMaxWidth(), ButtonKind.Text)
        }
      }
    }
  }
}

@Composable
private fun Chats(state: HomeState, faces: State<Map<String, Face>>, note: HomeNote?, list: LazyListState, on: HomeEvents) {
  var unread by rememberSaveable { mutableStateOf(false) }
  var groups by rememberSaveable { mutableStateOf(false) }
  val shown = remember(state.chats, unread, groups) { state.chats.filtered(unread, groups) }
  StayAtTop(list, shown)
  LazyColumn(Modifier.fillMaxSize(), list, contentPadding = listPadding(extra = Sizes.fabClearance)) {
    if (note != null) item(key = "note", contentType = "note") {
      Notice(note.text, title = note.title, icon = note.icon(), action = note.action, onAction = note.onAction, onClose = note.onClose)
    }
    if (state.chats.size >= FILTERS_FROM) item(key = "filters", contentType = "filters") {
      Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        FilterToggle("Unread", unread, { unread = it })
        FilterToggle("Groups", groups, { groups = it })
      }
    }
    // Chats come first: finished AI chats are found under You, Archived stands after the last chat.
    if (state.aiActive > 0 || state.aiUnread > 0) item(key = "ai", contentType = "folder") { AiChatsRow(state.aiActive, state.aiUnread, on.aiChats) }
    chatRows(shown, faces, on.tap, on.press)
    if (shown.isEmpty()) item(key = "none", contentType = "words") {
      Words(
        when {
          state.chats.isEmpty() -> "All your chats are in Archived."
          unread && groups -> "No groups with new messages."
          unread -> "No new messages. You have read everything."
          else -> "You have no groups yet."
        },
      )
    }
    if (state.archived.isNotEmpty()) item(key = "archived", contentType = "folder") { FolderRow("Archived", LwIcons.Archive, { Count(state.archived.size) }, on.archive) }
  }
}

@Composable
private fun Results(people: List<ChatLine>, query: String, hits: Hits?, faces: State<Map<String, Face>>, on: HomeEvents) {
  val found = hits?.list.orEmpty()
  LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding(extra = Sizes.fabClearance)) {
    if (people.isNotEmpty()) {
      item(key = "people", contentType = "title") { SectionTitle("People and groups") }
      chatRows(people, faces, on.tap, on.press)
    }
    if (found.isNotEmpty()) {
      item(key = "messages", contentType = "title") { SectionTitle("Messages") }
      items(found, key = { "hit-" + it.localId }, contentType = { "hit" }) { hit ->
        val c = LinkWellTheme.colors
        LwRow(
          hit.title, subtitle = remember(hit, c) { marked(hit.text, hits?.query.orEmpty(), SpanStyle(background = c.accentSoft, color = c.onAccentSoft, fontWeight = FontWeight.SemiBold)) },
          leading = { FaceAvatar(hit.chatId, hit.title, hit.kind, faces, Sizes.avatarSmall, online = false) }, meta = hit.time,
        ) { on.hit(hit) }
      }
    }
    // Only when this very text was looked for, so the sentence does not flash while typing.
    if (people.isEmpty() && found.isEmpty() && hits?.query == query) item(key = "none", contentType = "words") {
      Words("Nothing found. LinkWell looked through the names, messages and file names on this phone. Messages that are not on it can't be searched.")
    }
  }
}

@Composable
internal fun ArchivedContent(state: HomeState, faces: State<Map<String, Face>>, snackbar: SnackbarHostState?, back: () -> Unit, tap: (ChatLine) -> Unit, press: (ChatLine) -> Unit) =
  LwScreen(scroll = false, snackbar = snackbar, top = { LwTopBar("Archived", back) }) {
    if (state.all != null && state.archived.isEmpty()) {
      EmptyState("No archived chats", "To tidy your list, press and hold a chat, then tap Archive.")
    } else {
      LazyColumn(Modifier.weight(1f), contentPadding = listPadding()) {
        item(key = "words", contentType = "words") {
          Text(
            "New messages don't move a chat out of here.", style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.inkSoft,
            modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.s),
          )
        }
        chatRows(state.archived, faces, tap, press)
      }
    }
  }

// ---- rows ----

private fun LazyListScope.chatRows(lines: List<ChatLine>, faces: State<Map<String, Face>>, tap: (ChatLine) -> Unit, press: (ChatLine) -> Unit) =
  items(lines, key = { it.id }, contentType = { "chat" }) { line -> Line(line, faces, tap, press) }

@Composable
private fun LazyItemScope.Line(line: ChatLine, faces: State<Map<String, Face>>, tap: (ChatLine) -> Unit, press: (ChatLine) -> Unit) {
  val writing by remember(line.id, faces) { derivedStateOf { faces.value[line.id]?.typing } }
  val typing = writing.takeIf { !line.waiting && !line.locked && line.draft.isNullOrBlank() }
  ChatListRow(
    line.title, typing ?: line.preview, line.time, if (Motion.reduced) Modifier else Modifier.animateItem(), line.draft, line.status.takeIf { typing == null }, line.unread, line.markedUnread, line.pinned, line.muted, line.waiting,
    avatar = {
      when {
        line.waiting -> Avatar(line.title, icon = LwIcons.QrCode)
        line.locked -> Box { FaceAvatar(line.id, line.title, line.kind, faces, online = false); LockMark(Modifier.align(Alignment.BottomEnd)) }
        else -> FaceAvatar(line.id, line.title, line.kind, faces)
      }
    },
    onLongClick = { press(line) },
  ) { tap(line) }
}

@Composable
private fun LockMark(modifier: Modifier) {
  val c = LinkWellTheme.colors
  Box(modifier.size(22.dp).background(c.paper, Corners.round).padding(2.dp).background(c.sunken, Corners.round), contentAlignment = Alignment.Center) {
    Icon(LwIcons.Lock, "Locked", Modifier.size(12.dp), tint = c.ink)
  }
}

/** Avatar with photo and online dot. Only the avatars whose [Face] changed are drawn again. */
@Composable
internal fun FaceAvatar(chatId: String, title: String, kind: com.linkwell.app.ui.components.AvatarKind, faces: State<Map<String, Face>>, size: Dp = Sizes.avatarRow, online: Boolean = true) {
  val face by remember(chatId, faces) { derivedStateOf { faces.value[chatId] } }
  val dot = online && face?.online == true
  PeerAvatar(face?.deviceId, face?.photoVersion, title, size, kind = kind, online = dot)
}

@Composable
private fun AiChatsRow(active: Int, unread: Int, onClick: () -> Unit) =
  FolderRow(if (active > 0) "AI chats · $active active" else "AI chats", LwIcons.Agent, if (unread > 0) { { CountBadge(unread) } } else null, onClick)

/** A row that opens another list. The icon stands where the avatars are. */
@Composable
private fun FolderRow(title: String, icon: Painter, trailing: (@Composable () -> Unit)?, onClick: () -> Unit) {
  val c = LinkWellTheme.colors
  LwRow(
    title, leading = { Box(Modifier.size(width = Sizes.avatarRow, height = Sizes.avatarSmall), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(Sizes.icon), tint = c.inkSoft) } },
    trailing = trailing, onClick = onClick,
  )
}

@Composable
private fun Count(n: Int) = Text("$n", style = MaterialTheme.typography.labelMedium, color = LinkWellTheme.colors.inkSoft)

@Composable
private fun Words(text: String) = Text(
  text, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft, textAlign = TextAlign.Center,
  modifier = Modifier.fillMaxWidth().padding(Space.xxl),
)

/** [text] with every place of [query] marked. */
internal fun marked(text: String, query: String, style: SpanStyle): AnnotatedString = buildAnnotatedString {
  append(text)
  val q = query.trim()
  if (q.isEmpty()) return@buildAnnotatedString
  var i = text.indexOf(q, ignoreCase = true)
  while (i >= 0) { addStyle(style, i, i + q.length); i = text.indexOf(q, i + q.length, ignoreCase = true) }
}

/** A list holds on to its first visible row; at the top it must rather stay at the top, or a chat with a new message moves up out of sight. */
@Composable
private fun StayAtTop(list: LazyListState, lines: List<ChatLine>) {
  val before = remember { arrayOf(lines) }
  SideEffect {
    if (before[0] !== lines) {
      before[0] = lines
      Snapshot.withoutReadObservation { if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 40) list.requestScrollToItem(0) }
    }
  }
}
