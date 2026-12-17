package com.linkwell.app.ui.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.linkwell.app.ui.qr.scanQr
import com.linkwell.core.chat.Content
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

  var sheet by remember { mutableStateOf(false) }
  var askGroupName by remember { mutableStateOf(false) }
  var joinPreview by remember { mutableStateOf<Pair<QrLink.Join, InvitePreview>?>(null) }

  // Called inside runner.run (a nested run would be dropped by the busy guard).
  suspend fun showInvite(chatId: String, direct: Boolean) {
    session.engine.refreshChats()
    val chat = requireNotNull(container.store.chat(chatId))
    val qr = session.flows.inviteQr(chat)
    withContext(Dispatchers.Main) {
      open(QrKey(
        title = if (direct) "New chat" else "Invite to ${chat.title}",
        hint = if (direct) "Ask the other person to open LinkWell, tap +, then Scan QR. This code works once and stays valid for 7 days."
        else "Anyone who scans this can join the group for 7 days. Only show it to people you trust.",
        qr = qr, openChatId = chatId,
      ))
    }
  }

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
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("LinkWell")
            val sub = when (status) {
              SyncStatus.CONNECTING -> "Connecting…"
              SyncStatus.OFFLINE -> "Offline. Server may be waking up"
              else -> null
            }
            sub?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline) }
          }
        },
        actions = { IconButton(onClick = { open(SettingsKey) }) { Icon(Icons.Default.Settings, "Settings") } },
      )
    },
    floatingActionButton = {
      FloatingActionButton(onClick = { sheet = true }, modifier = Modifier.testTag("addNew")) { Icon(Icons.Default.Add, "Add new") }
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { pad ->
    if (rows.isEmpty()) {
      Box(Modifier.fillMaxSize().padding(pad).padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
          "No chats yet.\nTap + to start a chat and show its QR code, or scan someone else's.",
          style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.outline,
        )
      }
    } else {
      LazyColumn(Modifier.fillMaxSize().padding(pad)) {
        items(rows, key = { it.id }) { row ->
          ChatRowItem(row) { open(ChatKey(row.id)) }
          HorizontalDivider(Modifier.padding(start = 72.dp))
        }
      }
    }
  }

  if (sheet) {
    ModalBottomSheet(onDismissRequest = { sheet = false }) {
      Column(Modifier.padding(bottom = 24.dp)) {
        SheetItem("New chat", "One person. Show them a QR code to scan.") {
          sheet = false
          runner.run { showInvite(session.flows.createChat("", direct = true), direct = true) }
        }
        SheetItem("New group", "Name it, then share its QR code.") { sheet = false; askGroupName = true }
        SheetItem("Scan QR", "Join a chat someone showed you.") { sheet = false; scan() }
        SheetItem("Add a device", "Use your account on another phone or tablet.") {
          sheet = false
          runner.run {
            val qr = session.flows.addDeviceQr("LinkWell · added device")
            withContext(Dispatchers.Main) {
              open(QrKey("Add a device", "On the new phone open LinkWell and tap \"Scan QR from my other phone\". Works once, for 10 minutes.", qr))
            }
          }
        }
      }
    }
  }

  if (askGroupName) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { askGroupName = false },
      title = { Text("New group") },
      text = { OutlinedTextField(name, { name = it.take(80) }, label = { Text("Group name") }, singleLine = true) },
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
      title = { Text("Join chat?") },
      text = {
        Text(
          (if (link.direct) "Chat with ${preview.invitedBy}." else "\"${preview.channelName}\", invited by ${preview.invitedBy}.") +
            (if (link.key == null) "\n\nThis invite has no key: encrypted messages will stay locked." else "") +
            (if (preview.requireApproval) "\n\nThe owner must approve you first." else ""),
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
        }) { Text("Join") }
      },
      dismissButton = { TextButton(onClick = { joinPreview = null }) { Text("Cancel") } },
    )
  }
}

@Composable
private fun SheetItem(title: String, subtitle: String, onClick: () -> Unit) {
  ListItem(
    headlineContent = { Text(title) },
    supportingContent = { Text(subtitle) },
    modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
  )
}

@Composable
private fun ChatRowItem(row: ChatRow, onClick: () -> Unit) {
  val preview = when {
    row.gone -> "You no longer have access to this chat"
    row.lastBody == null && row.lastContent == null -> "No messages yet"
    row.lastDeleted == true -> "Message deleted"
    row.lastContent == Content.LOCKED.name -> "🔒 Encrypted message"
    else -> (if (row.lastMine == true) "You: " else if (!row.direct) "${row.lastSender}: " else "") + row.lastBody.orEmpty()
  }
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(44.dp)) {
      Box(contentAlignment = Alignment.Center) {
        if (row.direct) Icon(Icons.Default.Person, null)
        else Text(row.title.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
      }
    }
    Column(Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          (if (row.encrypted) "🔒 " else "") + row.title,
          style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
          fontWeight = if (row.unread > 0) FontWeight.Bold else FontWeight.Normal,
        )
        Text(shortTime(row.lastAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          preview, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
          style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (row.unread > 0) Badge { Text(row.unread.toString()) }
      }
    }
  }
}
