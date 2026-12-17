package com.linkwell.app.ui.chats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.linkwell.app.ChatKey
import com.linkwell.app.QrKey
import com.linkwell.app.SettingsKey
import com.linkwell.app.app
import com.linkwell.app.data.db.ChatRow
import com.linkwell.app.sync.SyncStatus
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.ActionTile
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwTextField
import com.linkwell.app.ui.components.StatusPill
import com.linkwell.app.ui.components.TonalButton
import com.linkwell.app.ui.qr.scanQr
import com.linkwell.app.ui.theme.BrandGradient
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import com.linkwell.core.hub.InvitePreview
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(open: (NavKey) -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val sync = context.app.sync
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val rows by remember { container.db.chats().chatRows() }.collectAsStateWithLifecycle(emptyList())
  val status by sync.status.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  val listState = rememberLazyListState()

  var query by remember { mutableStateOf("") }
  var sheet by remember { mutableStateOf(false) }
  var askGroupName by remember { mutableStateOf(false) }
  var joinPreview by remember { mutableStateOf<Pair<QrLink.Join, InvitePreview>?>(null) }
  val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
  val shown = remember(rows, query) { if (query.isBlank()) rows else rows.filter { it.title.contains(query.trim(), ignoreCase = true) } }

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
      if (rows.isNotEmpty()) {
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
      Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("Chats", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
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
      if (rows.isNotEmpty()) {
        SearchBox(query, { query = it }, Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
      }
      if (rows.isEmpty() && (status == SyncStatus.IDLE || status == SyncStatus.CONNECTING)) {
        // First sync still running: placeholders instead of a misleading "no chats yet".
        val brush = com.linkwell.app.ui.components.shimmerBrush()
        Column(Modifier.padding(top = 8.dp)) {
          listOf(150, 110, 170, 90, 130).forEach { com.linkwell.app.ui.components.SkeletonChatRow(brush, it.dp) }
        }
      } else if (rows.isEmpty()) {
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
          items(shown, key = { it.id }) { row ->
            ChatRowItem(row, Modifier.animateItem()) { open(ChatKey(row.id)) }
          }
          if (shown.isEmpty()) item {
            Text(
              "No chats match \"$query\"", color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.fillMaxWidth().padding(32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
          }
        }
      }
    }
  }

  if (sheet) {
    ModalBottomSheet(onDismissRequest = { sheet = false }, containerColor = MaterialTheme.colorScheme.surface) {
      Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).navigationBarsPadding()) {
        Text("Start something", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          ActionTile("New chat", "One person scans your code", LwIcons.AddComment, { sheet = false; newChat() }, Modifier.weight(1f))
          ActionTile("New group", "Name it, share one code", LwIcons.GroupAdd, { sheet = false; askGroupName = true }, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          ActionTile("Scan QR", "Join a chat you were shown", LwIcons.Scan, { sheet = false; scan() }, Modifier.weight(1f))
          ActionTile("Add a device", "Use your account on another phone", LwIcons.Devices, {
            sheet = false
            runner.run {
              val qr = session.flows.addDeviceQr("LinkWell · added device")
              withContext(Dispatchers.Main) {
                open(QrKey("Add a device", "On the new phone open LinkWell and tap \"Scan from my other phone\". Works once, for 10 minutes.", qr, avatarName = session.identity.username))
              }
            }
          }, Modifier.weight(1f))
        }
      }
    }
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

@Composable
private fun ChatRowItem(row: ChatRow, modifier: Modifier = Modifier, onClick: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  val unread = row.unread > 0
  val preview = when {
    row.gone -> "You no longer have access"
    row.lastBody == null && row.lastContent == null -> "No messages yet · say hi 👋"
    row.lastDeleted == true -> "Message deleted"
    row.lastContent == Content.LOCKED.name -> "Encrypted message"
    else -> (if (row.lastMine != true && !row.direct) "${row.lastSender}: " else "") + row.lastBody.orEmpty()
  }
  Row(
    modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Avatar(row.title, 54.dp, icon = if (row.direct) null else LwIcons.Group)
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
        if (row.lastMine == true && row.lastDeleted != true) {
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
        if (unread) {
          Spacer(Modifier.width(8.dp))
          Box(
            Modifier.heightIn(min = 22.dp).clip(CircleShape).background(BrandGradient).padding(horizontal = 7.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(if (row.unread > 99) "99+" else row.unread.toString(), color = Color.White, style = MaterialTheme.typography.labelSmall)
          }
        }
      }
    }
  }
}
