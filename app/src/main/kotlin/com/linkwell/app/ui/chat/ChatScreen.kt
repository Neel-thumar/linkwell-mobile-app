package com.linkwell.app.ui.chat

import android.content.ClipData
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.QrKey
import com.linkwell.app.app
import com.linkwell.app.data.db.ReactionEntity
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.clockTime
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import com.linkwell.core.chat.format
import com.linkwell.core.hub.MemberDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(chatId: String, open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val dao = container.db.chats()
  val chat by remember(chatId) { dao.chatFlow(chatId).map { it?.toModel() } }.collectAsStateWithLifecycle(null)
  val messages by remember(chatId) { dao.messagesFlow(chatId).map { l -> l.map { it.toModel() } } }.collectAsStateWithLifecycle(emptyList())
  val reactions by remember(chatId) { dao.reactionsFlow(chatId) }.collectAsStateWithLifecycle(emptyList())
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val clipboard = LocalClipboard.current
  val scope = androidx.compose.runtime.rememberCoroutineScope()

  var hasKey by remember { mutableStateOf(true) }
  var draft by remember { mutableStateOf("") }
  var replyTo by remember { mutableStateOf<ChatMessage?>(null) }
  var editing by remember { mutableStateOf<ChatMessage?>(null) }
  var actionsFor by remember { mutableStateOf<ChatMessage?>(null) }
  var menu by remember { mutableStateOf(false) }
  var members by remember { mutableStateOf<List<MemberDto>?>(null) }
  var confirmLeave by remember { mutableStateOf(false) }

  // This chat is "open": polled every 5 s and marked read (see ForegroundSync).
  DisposableEffect(chatId) {
    container.openChatId.value = chatId
    AppScope.launch { runCatching { session.engine.sync(chatId); session.engine.markRead(chatId) } }
    onDispose { if (container.openChatId.value == chatId) container.openChatId.value = null }
  }
  LaunchedEffect(chat?.encrypted) { hasKey = chat?.encrypted != true || container.keys.key(chatId) != null }

  val byServerId = remember(messages) { messages.filter { it.serverId != null }.associateBy { it.serverId!! } }
  val reactionsByMsg = remember(reactions) { reactions.groupBy { it.messageId } }
  val listState = rememberLazyListState()
  val shown = remember(messages) { messages.asReversed() }

  // Load older history from the hub when scrolled to the top.
  LaunchedEffect(listState, chatId) {
    snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
      .distinctUntilChanged()
      .collect { last ->
        if (last != null && last >= shown.size - 2 && container.store.chat(chatId)?.olderCursor != null) {
          runCatching { session.engine.loadOlder(chatId) }
        }
      }
  }
  LaunchedEffect(messages.lastOrNull()?.localId) { if (messages.isNotEmpty()) listState.animateScrollToItem(0) }

  val c = chat
  val protocol = c?.format?.supportsProtocol == true
  val canWrite = c != null && !c.gone && !c.readOnly && hasKey

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        title = {
          Column {
            Text(c?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = when {
              c == null -> ""
              c.gone -> "You no longer have access"
              c.encrypted && !hasKey -> "🔒 Key missing: scan this chat's QR again"
              c.encrypted -> "🔒 End-to-end encrypted"
              !protocol -> "Plain chat (web and devices)"
              else -> "Not encrypted"
            }
            Text(sub, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
          }
        },
        actions = {
          IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
          DropdownMenu(menu, onDismissRequest = { menu = false }) {
            if (session.identity.canManage && c != null && !c.gone) {
              DropdownMenuItem(text = { Text("Invite (show QR)") }, onClick = {
                menu = false
                runner.run {
                  val qr = session.flows.inviteQr(c)
                  withContext(Dispatchers.Main) {
                    open(QrKey("Invite to ${c.title}", if (c.direct) "Works once, for 7 days." else "Anyone who scans this can join for 7 days.", qr))
                  }
                }
              })
            }
            DropdownMenuItem(text = { Text("Members") }, onClick = {
              menu = false
              runner.run { val m = session.hub.members(chatId); withContext(Dispatchers.Main) { members = m } }
            })
            if (session.identity.canManage) DropdownMenuItem(text = { Text("Leave chat") }, onClick = { menu = false; confirmLeave = true })
          }
        },
      )
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { pad ->
    Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
      LazyColumn(
        state = listState, reverseLayout = true, modifier = Modifier.weight(1f).fillMaxWidth().testTag("messages"),
        // Bottom-aligned so a short chat sits above the composer, like other chat apps.
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
      ) {
        items(shown, key = { it.localId }) { m ->
          Bubble(
            m = m,
            showSender = c?.direct == false && !m.mine,
            replied = m.replyTo?.let { byServerId[it] },
            hasReplyTo = m.replyTo != null,
            reactions = m.serverId?.let { reactionsByMsg[it] }.orEmpty(),
            read = m.mine && m.cursor != null && c != null && m.cursor!! <= c.othersReadCursor,
            onLongPress = { if (!m.deleted) actionsFor = m },
            onTap = { if (m.state == SendState.FAILED) runner.run { session.engine.retry(m.localId) } },
          )
        }
      }
      Composer(
        enabled = canWrite,
        disabledText = when {
          c?.gone == true -> "You can't send to this chat anymore."
          c?.readOnly == true -> "You can only read this chat."
          !hasKey -> "Scan this chat's QR code to unlock it."
          else -> ""
        },
        draft = draft, onDraft = { draft = it },
        replyTo = replyTo, editing = editing,
        onCancel = { replyTo = null; editing = null; draft = "" },
        onSend = {
          val text = draft.trim()
          val edit = editing; val reply = replyTo
          draft = ""; replyTo = null; editing = null
          AppScope.launch {
            runCatching {
              if (edit != null) session.engine.edit(edit, text) else session.engine.send(chatId, text, reply?.serverId)
            }.onFailure { e -> withContext(Dispatchers.Main) { snackbar.showSnackbar(com.linkwell.app.ui.common.friendlyError(e)) } }
          }
        },
      )
    }
  }

  actionsFor?.let { m ->
    ModalBottomSheet(onDismissRequest = { actionsFor = null }) {
      Column(Modifier.padding(bottom = 24.dp)) {
        if (protocol && m.serverId != null && canWrite) {
          Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            val mineNow = reactions.firstOrNull { it.messageId == m.serverId && it.deviceId == session.identity.deviceId }?.emoji
            QUICK_REACTIONS.forEach { e ->
              TextButton(onClick = {
                actionsFor = null
                runner.run { session.engine.react(m, if (mineNow == e) "" else e) }
              }) { Text(e, style = MaterialTheme.typography.headlineSmall) }
            }
          }
        }
        if (canWrite && m.serverId != null) Action("Reply") { actionsFor = null; replyTo = m; editing = null }
        if (m.body != null) Action("Copy") {
          actionsFor = null
          scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("message", m.body))) }
        }
        if (m.mine && protocol && canWrite && m.serverId != null && m.content == Content.TEXT) {
          Action("Edit") { actionsFor = null; editing = m; replyTo = null; draft = m.body.orEmpty() }
          Action("Delete for everyone") { actionsFor = null; runner.run { session.engine.deleteForEveryone(m) } }
        }
        Action("Delete for me") { actionsFor = null; runner.run { session.engine.deleteForMe(m) } }
      }
    }
  }

  members?.let { list ->
    AlertDialog(
      onDismissRequest = { members = null },
      title = { Text("Members") },
      text = { Column { list.forEach { Text("${it.username}  ·  ${it.role}") } } },
      confirmButton = { TextButton(onClick = { members = null }) { Text("Close") } },
    )
  }

  if (confirmLeave) {
    AlertDialog(
      onDismissRequest = { confirmLeave = false },
      title = { Text("Leave chat?") },
      text = { Text("You'll stop getting messages. Your copy of the history stays on this phone.") },
      confirmButton = {
        TextButton(onClick = {
          confirmLeave = false
          runner.run(onDone = back) { session.flows.leave(chatId); session.engine.refreshChats() }
        }) { Text("Leave") }
      },
      dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
    )
  }
}

@Composable
private fun Action(label: String, onClick: () -> Unit) =
  ListItem(headlineContent = { Text(label) }, modifier = Modifier.fillMaxWidth().combinedClickableCompat(onClick))

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = combinedClickable(onClick = onClick)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
  m: ChatMessage,
  showSender: Boolean,
  replied: ChatMessage?,
  hasReplyTo: Boolean,
  reactions: List<ReactionEntity>,
  read: Boolean,
  onLongPress: () -> Unit,
  onTap: () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  // Secondary text follows the bubble's text colour so it stays readable on both bubble colours.
  val meta = if (m.mine) colors.onPrimaryContainer.copy(alpha = 0.75f) else colors.outline
  Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
    Surface(
      shape = RoundedCornerShape(16.dp),
      color = if (m.mine) colors.primaryContainer else colors.surfaceVariant,
      modifier = Modifier.widthIn(max = 300.dp).combinedClickable(onClick = onTap, onLongClick = onLongPress),
    ) {
      Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        if (showSender) Text(m.senderName, style = MaterialTheme.typography.labelMedium, color = colors.primary)
        if (hasReplyTo) {
          Surface(shape = RoundedCornerShape(8.dp), color = colors.surface.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 4.dp)) {
            Column(Modifier.padding(8.dp)) {
              if (replied != null) {
                Text(replied.senderName, style = MaterialTheme.typography.labelSmall, color = colors.primary)
                Text(replied.body ?: if (replied.deleted) "Message deleted" else "…", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
              } else {
                Text("Original message is no longer available", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic)
              }
            }
          }
        }
        when {
          m.deleted -> Text("This message was deleted", fontStyle = FontStyle.Italic, color = meta)
          m.content == Content.LOCKED -> Text("🔒 Encrypted message. Scan this chat's QR to read it.", fontStyle = FontStyle.Italic, color = colors.outline)
          m.content == Content.TOO_NEW -> Text("Update LinkWell to see this message.", fontStyle = FontStyle.Italic, color = colors.outline)
          m.content == Content.OTHER -> Text(m.body.orEmpty(), style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
          else -> Text(m.body.orEmpty(), style = MaterialTheme.typography.bodyLarge)
        }
        Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          if (m.edited && !m.deleted) Text("edited", style = MaterialTheme.typography.labelSmall, color = meta)
          Text(clockTime(m.createdAt), style = MaterialTheme.typography.labelSmall, color = meta)
          if (m.mine) {
            val tick = when (m.state) {
              SendState.SENDING -> "🕓"
              SendState.FAILED -> "Not sent · tap to retry"
              SendState.SENT -> if (read) "✓✓" else "✓"
            }
            Text(tick, style = MaterialTheme.typography.labelSmall, color = if (m.state == SendState.FAILED) colors.error else if (read) colors.onPrimaryContainer else meta)
          }
        }
      }
    }
    if (reactions.isNotEmpty() && !m.deleted) {
      Surface(shape = RoundedCornerShape(12.dp), color = colors.secondaryContainer, modifier = Modifier.padding(top = 2.dp)) {
        Text(
          reactions.groupBy { it.emoji }.entries.joinToString("  ") { (e, l) -> if (l.size > 1) "$e ${l.size}" else e },
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium,
        )
      }
    }
  }
}

@Composable
private fun Composer(
  enabled: Boolean,
  disabledText: String,
  draft: String,
  onDraft: (String) -> Unit,
  replyTo: ChatMessage?,
  editing: ChatMessage?,
  onCancel: () -> Unit,
  onSend: () -> Unit,
) {
  Surface(tonalElevation = 3.dp) {
    Column(Modifier.fillMaxWidth().padding(8.dp)) {
      if (!enabled) {
        Text(disabledText, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.outline)
        return@Column
      }
      val banner = editing?.let { "Editing message" } ?: replyTo?.let { "Replying to ${it.senderName}: ${it.body.orEmpty()}" }
      if (banner != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(banner, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.labelMedium)
          IconButton(onClick = onCancel) { Icon(Icons.Default.Close, "Cancel") }
        }
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        // TextFieldValue so text set from outside (Edit) puts the cursor at the end.
        var field by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
        if (field.text != draft) field = TextFieldValue(draft, TextRange(draft.length))
        OutlinedTextField(
          value = field, onValueChange = { field = it; onDraft(it.text.take(4000)) }, placeholder = { Text("Message") },
          modifier = Modifier.weight(1f).testTag("composer"), maxLines = 5,
        )
        IconButton(onClick = onSend, enabled = draft.isNotBlank(), modifier = Modifier.testTag("send")) {
          Icon(Icons.AutoMirrored.Filled.Send, "Send")
        }
      }
    }
  }
}
