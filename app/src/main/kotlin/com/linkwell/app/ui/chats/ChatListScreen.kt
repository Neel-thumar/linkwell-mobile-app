package com.linkwell.app.ui.chats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ArchivedKey
import com.linkwell.app.ChatInfoKey
import com.linkwell.app.ChatKey
import com.linkwell.app.QrKey
import com.linkwell.app.SettingsKey
import com.linkwell.app.app
import com.linkwell.app.data.db.ChatRow
import com.linkwell.app.data.db.SearchHit
import com.linkwell.app.data.db.searchText
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.sync.SyncStatus
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwTextField
import com.linkwell.app.ui.components.TextInputDialog
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.app.ui.share.ChatShortcuts
import com.linkwell.app.ui.components.StatusPill
import com.linkwell.app.ui.components.TonalButton
import com.linkwell.app.ui.qr.scanQr
import com.linkwell.app.ui.theme.BrandGradient
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import com.linkwell.core.hub.InvitePreview
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Filter(val label: String) { ALL("All"), UNREAD("Unread"), GROUPS("Groups"), DIRECT("Direct") }

/**
 * The chat list. [archived] shows only archived chats (reached from the "Archived" row);
 * the main list hides them. Long-press a row for pin, rename, archive, mark read, info.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(open: (NavKey) -> Unit, archived: Boolean = false, back: () -> Unit = {}) {
  val context = LocalContext.current
  val container = context.app.container
  val sync = context.app.sync
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val dao = container.db.chats()
  val allRows by remember { dao.chatRows() }.collectAsStateWithLifecycle(emptyList())
  val rows = remember(allRows, archived) { allRows.filter { it.archived == archived } }
  val archivedCount = remember(allRows) { allRows.count { it.archived } }
  val peers by session.engine.peers.collectAsStateWithLifecycle()
  val status by sync.status.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  val listState = rememberLazyListState()

  var query by remember { mutableStateOf("") }
  var sheet by remember { mutableStateOf(false) }
  var askScriptName by remember { mutableStateOf(false) }
  var askGroupName by remember { mutableStateOf(false) }
  var joinPreview by remember { mutableStateOf<Pair<QrLink.Join, InvitePreview>?>(null) }
  var filter by remember { mutableStateOf(Filter.ALL) }
  var rowActions by remember { mutableStateOf<ChatRow?>(null) }
  var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
  val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
  val shown = remember(rows, query, filter) {
    rows.filter { r ->
      when (filter) {
        Filter.ALL -> true
        Filter.UNREAD -> r.unread > 0 || r.markedUnread
        Filter.GROUPS -> !r.direct
        Filter.DIRECT -> r.direct
      } && (query.isBlank() || r.title.contains(query.trim(), ignoreCase = true) || r.hubTitle.contains(query.trim(), ignoreCase = true))
    }
  }
  // Message search, debounced, over the whole local history.
  LaunchedEffect(query) {
    if (query.isBlank()) { hits = emptyList(); return@LaunchedEffect }
    delay(250)
    hits = withContext(Dispatchers.IO) { dao.searchText(query) }
  }
  // Recent chats as launcher shortcuts and direct-share targets.
  // Keyed on the top chats only, so a new message does not republish them.
  val shortcutKey = remember(allRows) { allRows.filter { !it.gone && !it.archived && !it.readOnly }.take(4).map { it.id to it.title } }
  LaunchedEffect(shortcutKey) { if (!archived) withContext(Dispatchers.IO) { ChatShortcuts.update(context, allRows) } }

  // Called inside runner.run (a nested run would be dropped by the busy guard).
  suspend fun showInvite(chatId: String, direct: Boolean) {
    session.engine.refreshChats()
    val chat = requireNotNull(container.store.chat(chatId))
    val qr = session.flows.inviteQr(chat)
    withContext(Dispatchers.Main) {
      open(QrKey(
        title = if (direct) "Scan to chat" else chat.title,
        hint = if (direct) "Ask them to open LinkWell, tap New › Scan QR. Works once, valid for 7 days."
        else "Anyone who scans this joins the group. Valid for 7 days, so only show it to people you trust.",
        qr = qr, openChatId = chatId, avatarName = if (direct) session.identity.username else chat.title, group = !direct,
      ))
    }
  }

  fun newChat() = runner.run { showInvite(session.flows.createChat("", direct = true), direct = true) }

  fun scan() = scope.launch {
    val text = runCatching { scanQr(context) }.getOrElse { snackbar.showSnackbar(friendlyError(it)); null } ?: return@launch
    com.linkwell.core.agent.AgentLinks.parse(text)?.let { open(com.linkwell.app.AgentJoinKey(it.hub, it.secret)); return@launch }
    if (com.linkwell.core.agent.AgentLinks.isAgentSeatLink(text)) {
      snackbar.showSnackbar("That link is for the AI agent, not for your phone. Paste it into your agent.")
      return@launch
    }
    when (val link = QrLink.parse(text)) {
      is QrLink.Join -> runner.run {
        val preview = session.hub.previewInvite(link.inviteToken)
        withContext(Dispatchers.Main) { joinPreview = link to preview }
      }
      is QrLink.Pair -> snackbar.showSnackbar("That code adds a new phone to an account. Scan it on the phone you want to add, before signing in.")
      null -> snackbar.showSnackbar("That QR code isn't from LinkWell.")
    }
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    floatingActionButton = {
      if (rows.isNotEmpty() && !archived) {
        ExtendedFloatingActionButton(
          onClick = { sheet = true },
          expanded = fabExpanded,
          icon = { Icon(LwIcons.AddComment, null) },
          text = { Text("New") },
          containerColor = com.linkwell.app.ui.theme.Iris.I500,
          contentColor = Color.White,
          shape = RoundedCornerShape(20.dp),
          modifier = Modifier.testTag("addNew"),
        )
      }
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { pad ->
    Column(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
      // Header
      if (archived) ScreenHeader("Archived", back, subtitle = "Kept out of your chat list. New messages don't bring them back.")
      Column(Modifier.then(if (archived) Modifier else Modifier.statusBarsPadding()).padding(start = 20.dp, end = 8.dp, top = if (archived) 0.dp else 12.dp)) {
        if (!archived) Row(verticalAlignment = Alignment.CenterVertically) {
          Text("Chats", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
          IconButton(onClick = { open(com.linkwell.app.AgentRoomsKey) }) { Icon(LwIcons.Agent, "Agent rooms") }
          IconButton(onClick = { scan() }) { Icon(LwIcons.Scan, "Scan QR") }
          IconButton(onClick = { open(SettingsKey) }) { Icon(LwIcons.Settings, "Settings") }
        }
        AnimatedVisibility(status == SyncStatus.CONNECTING || status == SyncStatus.OFFLINE, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
          Box(Modifier.padding(top = 6.dp)) {
            if (status == SyncStatus.OFFLINE) StatusPill("Offline · server may be waking up", icon = LwIcons.CloudOff)
            else StatusPill("Connecting…", pulsing = true)
          }
        }
      }
      if (!archived) UpdateStrip(open)
      if (rows.isNotEmpty() && !archived) {
        SearchBox(query, { query = it }, Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp))
        if (query.isBlank()) FilterRow(filter, { filter = it }, rows)
      }
      if (archived && rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          EmptyState("No archived chats", "Long-press a chat and choose Archive to tidy your list.")
        }
      } else if (rows.isEmpty() && archivedCount == 0 && (status == SyncStatus.IDLE || status == SyncStatus.CONNECTING)) {
        // First sync still running: placeholders instead of a misleading "no chats yet".
        val brush = com.linkwell.app.ui.components.shimmerBrush()
        Column(Modifier.padding(top = 8.dp)) {
          listOf(150, 110, 170, 90, 130).forEach { com.linkwell.app.ui.components.SkeletonChatRow(brush, it.dp) }
        }
      } else if (rows.isEmpty() && archivedCount == 0) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          EmptyState(
            "Start your first chat",
            "Create a chat and show its QR code, or scan a code someone shows you. Everything is end-to-end encrypted.",
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
              GradientButton("New chat", ::newChat, icon = LwIcons.AddComment, loading = runner.busy, modifier = Modifier.fillMaxWidth())
              TonalButton("Scan QR", { scan() }, icon = LwIcons.Scan, modifier = Modifier.fillMaxWidth())
              TextButton(onClick = { sheet = true }, modifier = Modifier.fillMaxWidth()) { Text("More options") }
            }
          }
        }
      } else {
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 96.dp), modifier = Modifier.fillMaxSize()) {
          if (!archived && archivedCount > 0 && query.isBlank()) item(key = "archived") {
            ArchivedRow(archivedCount, Modifier.animateItem()) { open(ArchivedKey) }
          }
          items(shown, key = { it.id }) { row ->
            ChatRowItem(
              row, Modifier.animateItem(), online = row.direct && peers.inChat(row.id).any { it.online },
              photoOf = if (row.direct) peers.inChat(row.id).firstOrNull { it.avatarVersion != null } else null,
              onLongClick = { rowActions = row },
            ) { open(ChatKey(row.id)) }
          }
          if (shown.isEmpty() && hits.isEmpty()) item {
            Text(
              when {
                query.isNotBlank() -> "Nothing matches \"$query\""
                filter == Filter.UNREAD -> "You're all caught up"
                else -> "No chats here yet"
              },
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.fillMaxWidth().padding(32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
          }
          if (hits.isNotEmpty()) {
            item(key = "hits-header") {
              Text(
                "Messages", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
              )
            }
            items(hits, key = { "hit-" + it.localId }) { hit ->
              SearchHitRow(hit, query) { open(ChatKey(hit.chatId, focus = hit.localId)) }
            }
          }
        }
      }
    }
  }

  if (sheet) {
    ModalBottomSheet(onDismissRequest = { sheet = false }, containerColor = MaterialTheme.colorScheme.surface) {
      Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 20.dp).navigationBarsPadding()) {
        Text("Start something", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
        val c = com.linkwell.app.ui.components.ActionColors
        com.linkwell.app.ui.components.ActionRow("New chat", "Show a QR to one person", LwIcons.AddComment, c.Purple) { sheet = false; newChat() }
        com.linkwell.app.ui.components.ActionRow("New group", "Name it, share one code", LwIcons.GroupAdd, c.Pink) { sheet = false; askGroupName = true }
        com.linkwell.app.ui.components.ActionRow("My computer or script", "Control a computer from this phone", LwIcons.Devices, c.Blue) { sheet = false; askScriptName = true }
        com.linkwell.app.ui.components.ActionRow("Scan a QR", "Join a chat someone shows you", LwIcons.Scan, c.Teal) { sheet = false; scan() }
        com.linkwell.app.ui.components.ActionRow("Agent room", "Chat with an AI agent, no account needed", LwIcons.Agent, c.Amber) {
          sheet = false; open(com.linkwell.app.AgentRoomsKey)
        }
        com.linkwell.app.ui.components.ActionRow("Add a device", "Use your account on another phone", LwIcons.Devices, c.Blue) {
          sheet = false
          runner.run {
            val qr = session.flows.addDeviceQr("LinkWell · added device")
            withContext(Dispatchers.Main) {
              open(QrKey("Add a device", "On the new phone open LinkWell and tap \"Scan from my other phone\". Works once, for 10 minutes.", qr, avatarName = session.identity.username))
            }
          }
        }
      }
    }
  }

  if (askScriptName) {
    var name by remember { mutableStateOf("My computer") }
    AlertDialog(
      onDismissRequest = { askScriptName = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Connect a computer") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("Makes a private encrypted chat for a script running on your computer, and the details to connect it.", color = MaterialTheme.colorScheme.onSurfaceVariant)
          LwTextField(name, { name = it.take(60) }, "Name", LwIcons.Devices)
        }
      },
      confirmButton = {
        TextButton(enabled = name.isNotBlank(), onClick = {
          askScriptName = false
          runner.run {
            val s = session.flows.createScriptChat(name)
            session.engine.refreshChats()
            withContext(Dispatchers.Main) { open(com.linkwell.app.ScriptSetupKey(s.chatId, s.title, s.server, s.pairingCode, s.key, s.phoneDeviceId)) }
          }
        }) { Text("Create") }
      },
      dismissButton = { TextButton(onClick = { askScriptName = false }) { Text("Cancel") } },
    )
  }

  if (askGroupName) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { askGroupName = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("New group") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("Give it a name everyone will recognise.", color = MaterialTheme.colorScheme.onSurfaceVariant)
          LwTextField(name, { name = it.take(80) }, "Group name", LwIcons.Group)
        }
      },
      confirmButton = {
        TextButton(enabled = name.isNotBlank(), onClick = {
          askGroupName = false
          runner.run { showInvite(session.flows.createChat(name, direct = false), direct = false) }
        }) { Text("Create") }
      },
      dismissButton = { TextButton(onClick = { askGroupName = false }) { Text("Cancel") } },
    )
  }

  rowActions?.let { row -> QuickActions(row, snackbar, onDismiss = { rowActions = null }, openInfo = { open(ChatInfoKey(row.id)) }) }

  joinPreview?.let { (link, preview) ->
    AlertDialog(
      onDismissRequest = { joinPreview = null },
      shape = RoundedCornerShape(28.dp),
      icon = { Avatar(if (link.direct) preview.invitedBy else preview.channelName, 64.dp, icon = if (link.direct) null else LwIcons.Group) },
      title = { Text(if (link.direct) "Chat with ${preview.invitedBy}?" else "Join ${preview.channelName}?") },
      text = {
        Text(
          (if (link.direct) "You'll start a private, end-to-end encrypted chat." else "Invited by ${preview.invitedBy}. Messages are end-to-end encrypted.") +
            (if (link.key == null) "\n\nThis invite has no key, so encrypted messages will stay locked." else "") +
            (if (preview.requireApproval) "\n\nThe owner must approve you first." else ""),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      },
      confirmButton = {
        TextButton(onClick = {
          joinPreview = null
          runner.run {
            val id = session.flows.join(link)
            session.engine.refreshChats()
            session.engine.sync(id)
            withContext(Dispatchers.Main) { sync.refreshNow(); open(ChatKey(id)) }
          }
        }) { Text("Join", fontWeight = FontWeight.SemiBold) }
      },
      dismissButton = { TextButton(onClick = { joinPreview = null }) { Text("Cancel") } },
    )
  }
}

@Composable
private fun SearchBox(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
  Row(
    modifier.fillMaxWidth().heightIn(min = 46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(LwIcons.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(10.dp))
    Box(Modifier.weight(1f)) {
      if (value.isEmpty()) Text("Search chats", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
      BasicTextField(
        value, onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
      )
    }
    if (value.isNotEmpty()) IconButton(onClick = { onChange("") }, Modifier.size(32.dp)) { Icon(LwIcons.Close, "Clear", Modifier.size(18.dp)) }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRowItem(row: ChatRow, modifier: Modifier = Modifier, online: Boolean = false, photoOf: com.linkwell.core.chat.Peer? = null, onLongClick: () -> Unit, onClick: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  val unread = row.unread > 0 || row.markedUnread
  val preview = when {
    row.gone -> "You no longer have access"
    row.lastBody == null && row.lastContent == null -> "No messages yet · say hi 👋"
    !row.draft.isNullOrBlank() -> row.draft
    row.lastDeleted == true -> "Message deleted"
    row.lastContent == Content.LOCKED.name -> "Encrypted message"
    row.lastContent == Content.SYSTEM.name -> row.lastBody.orEmpty()
    row.lastContent == Content.MEDIA.name -> (if (row.lastMine != true && !row.direct) "${row.lastSender}: " else "") + mediaPreview(row)
    else -> (if (row.lastMine != true && !row.direct) "${row.lastSender}: " else "") + row.lastBody.orEmpty()
  }
  Row(
    modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 20.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box {
      val photo = if (row.direct) photoOf else null
      com.linkwell.app.ui.components.PeerAvatar(photo?.deviceId, photo?.avatarVersion, row.title, 54.dp, icon = if (row.direct) null else LwIcons.Group)
      if (online) com.linkwell.app.ui.components.OnlineDot(Modifier.align(Alignment.BottomEnd))
    }
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        // Title and lock share the space left of the time; the title only shortens when it really must.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
          Text(
            row.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          if (row.encrypted) {
            Spacer(Modifier.width(6.dp))
            Icon(LwIcons.Lock, "Encrypted", Modifier.size(13.dp), tint = colors.onSurfaceVariant.copy(alpha = 0.7f))
          }
        }
        Spacer(Modifier.width(8.dp))
        Text(
          shortTime(row.lastAt), style = MaterialTheme.typography.labelSmall,
          color = if (unread) colors.primary else colors.onSurfaceVariant,
        )
      }
      Spacer(Modifier.height(3.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        val hasDraft = !row.draft.isNullOrBlank() && !row.gone
        if (hasDraft) {
          Text("Draft: ", style = MaterialTheme.typography.bodyMedium, color = colors.error, fontWeight = FontWeight.Medium)
        } else if (row.lastMine == true && row.lastDeleted != true && row.lastContent != Content.SYSTEM.name) {
          val read = row.lastCursor != null && row.lastCursor <= row.othersReadCursor
          val (icon, tint) = when (row.lastState) {
            SendState.SENDING.name -> LwIcons.Schedule to colors.onSurfaceVariant
            SendState.FAILED.name -> LwIcons.Error to colors.error
            else -> (if (read) LwIcons.DoneAll else LwIcons.Check) to (if (read) colors.primary else colors.onSurfaceVariant)
          }
          Icon(icon, null, Modifier.size(16.dp), tint = tint)
          Spacer(Modifier.width(4.dp))
        }
        Text(
          preview, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
          style = MaterialTheme.typography.bodyMedium,
          color = if (unread) colors.onSurface else colors.onSurfaceVariant,
          fontWeight = if (unread) FontWeight.Medium else FontWeight.Normal,
        )
        if (row.pinnedAt != null) {
          Spacer(Modifier.width(6.dp))
          Icon(LwIcons.PinFill, "Pinned", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
        if (unread) {
          Spacer(Modifier.width(8.dp))
          Box(
            // A count, or just a dot for "marked as unread".
            if (row.unread > 0) Modifier.heightIn(min = 22.dp).clip(CircleShape).background(BrandGradient).padding(horizontal = 7.dp, vertical = 2.dp)
            else Modifier.size(12.dp).clip(CircleShape).background(BrandGradient),
            contentAlignment = Alignment.Center,
          ) {
            if (row.unread > 0) Text(if (row.unread > 99) "99+" else row.unread.toString(), color = Color.White, style = MaterialTheme.typography.labelSmall)
          }
        }
      }
    }
  }
}

@Composable
private fun FilterRow(selected: Filter, onSelect: (Filter) -> Unit, rows: List<ChatRow>) {
  Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Filter.entries.forEach { f ->
      val count = when (f) { Filter.UNREAD -> rows.count { it.unread > 0 || it.markedUnread }; else -> 0 }
      FilterChip(
        selected = selected == f, onClick = { onSelect(f) },
        label = { Text(if (count > 0) "${f.label} $count" else f.label) },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
          selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
          selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = null,
      )
    }
  }
}

@Composable
private fun ArchivedRow(count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
  Row(
    modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) {
      Icon(LwIcons.Archive, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
    }
    Spacer(Modifier.width(14.dp))
    Text("Archived", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    Text(count.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
  }
}

@Composable
private fun SearchHitRow(hit: SearchHit, query: String, onClick: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Avatar(hit.chatTitle, 44.dp)
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Row {
        Text(hit.chatTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(shortTime(hit.createdAt), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
      }
      Text(
        com.linkwell.app.ui.components.richText(
          (if (hit.mine) "You: " else "${hit.senderName}: ") + snippet(hit.body, query), query, colors.primary, colors.primaryContainer,
        ),
        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/** The part of [body] around the first match, so the match is visible in two lines. */
internal fun snippet(body: String, query: String): String {
  val i = body.indexOf(query.trim(), ignoreCase = true)
  if (i < 40) return body
  return "…" + body.substring(i - 30).trimStart()
}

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

/**
 * Long-press on a chat: quick list management as a plain list (pin, read/unread, rename, archive, info),
 * plus "Delete from this phone" for chats you can no longer use. Conversation things
 * (search, media, wallpaper, export, clear, leave) are in the chat's ⋮ menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickActions(row: ChatRow, snackbar: SnackbarHostState, onDismiss: () -> Unit, openInfo: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val dao = container.db.chats()
  val peers by session.engine.peers.collectAsStateWithLifecycle()
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  var rename by remember { mutableStateOf(false) }
  var confirmDelete by remember { mutableStateOf(false) }
  val pinned = row.pinnedAt != null
  val unread = row.unread > 0 || row.markedUnread
  fun prefs(message: String? = null, change: (com.linkwell.app.data.db.ChatPrefsEntity) -> com.linkwell.app.data.db.ChatPrefsEntity) {
    onDismiss()
    AppScope.launch { dao.updatePrefs(row.id, change) }
    message?.let { scope.launch { snackbar.showSnackbar(it) } }
  }

  ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
    Column(Modifier.padding(bottom = 20.dp).navigationBarsPadding()) {
      Row(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val photo = if (row.direct) peers.inChat(row.id).firstOrNull { it.avatarVersion != null } else null
        com.linkwell.app.ui.components.PeerAvatar(photo?.deviceId, photo?.avatarVersion, row.title, 44.dp, icon = if (row.direct) null else LwIcons.Group)
        Spacer(Modifier.width(14.dp))
        Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      val action = @Composable { label: String, icon: androidx.compose.ui.graphics.painter.Painter, onClick: () -> Unit ->
        com.linkwell.app.ui.components.SheetAction(label, icon, onClick = onClick)
      }
      action(if (pinned) "Unpin" else "Pin to top", if (pinned) LwIcons.Pin else LwIcons.PinFill) {
        prefs { it.copy(pinnedAt = if (pinned) null else System.currentTimeMillis(), archived = false) }
      }
      action(if (unread) "Mark as read" else "Mark as unread", if (unread) LwIcons.MarkRead else LwIcons.MarkUnread) {
        if (unread) {
          onDismiss()
          AppScope.launch { dao.updatePrefs(row.id) { it.copy(markedUnread = false) }; runCatching { session.engine.markRead(row.id) } }
        } else prefs { it.copy(markedUnread = true) }
      }
      action("Rename for me", LwIcons.Edit) { rename = true }
      action(if (row.archived) "Unarchive" else "Archive", if (row.archived) LwIcons.Unarchive else LwIcons.Archive) {
        prefs(if (row.archived) null else "Chat archived") { it.copy(archived = !row.archived, pinnedAt = null) }
      }
      action("Chat info", LwIcons.Info) { onDismiss(); openInfo() }
      if (row.gone) {
        com.linkwell.app.ui.components.SheetAction("Delete from this phone", LwIcons.Delete, LinkWellTheme.colors.danger) { confirmDelete = true }
      }
    }
  }

  if (rename) {
    TextInputDialog(
      title = "Rename for me",
      body = "Only you see this name, on this phone. Leave it empty to use \"${row.hubTitle}\" again.",
      label = "Name", initial = row.customName.orEmpty(), icon = LwIcons.Edit, allowEmpty = true,
      onDismiss = { rename = false },
    ) { name -> prefs { it.copy(customName = name.ifEmpty { null }) } }
  }
  if (confirmDelete) {
    AlertDialog(
      onDismissRequest = { confirmDelete = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Delete from this phone?") },
      text = { Text("You no longer have access to this chat. Its messages and files are removed from this phone.") },
      confirmButton = {
        TextButton(onClick = { confirmDelete = false; onDismiss(); runner.run { container.deleteChatLocally(row.id) } }) {
          Text("Delete", color = LinkWellTheme.colors.danger)
        }
      },
      dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
  }
}

/**
 * A quiet note under the header when a newer version is out: no popup, closable, and once
 * closed it stays hidden for that version. Tapping it opens Settings › App updates.
 */
@Composable
private fun UpdateStrip(open: (NavKey) -> Unit) {
  val updates = LocalContext.current.app.updates
  val state by updates.state.collectAsStateWithLifecycle()
  val dismissed by updates.dismissed.collectAsStateWithLifecycle()
  val release = (state as? com.linkwell.app.update.UpdateState.Available)?.release
  AnimatedVisibility(release != null && release.version != dismissed, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
    val r = release ?: return@AnimatedVisibility
    Row(
      Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
        .clickable { open(com.linkwell.app.UpdateKey) }.padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF22C55E)))
      Spacer(Modifier.width(10.dp))
      Text(
        "LinkWell ${r.version} is available", style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
      )
      IconButton(onClick = { updates.dismiss(r.version) }, Modifier.size(36.dp)) { Icon(LwIcons.Close, "Not now", Modifier.size(16.dp)) }
    }
  }
}
