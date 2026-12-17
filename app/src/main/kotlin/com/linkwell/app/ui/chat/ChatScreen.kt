package com.linkwell.app.ui.chat

import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.QrKey
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.theme.BrandGradient
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.SenderColors
import com.linkwell.app.ui.theme.stableIndex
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

@OptIn(ExperimentalMaterial3Api::class)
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
  val scope = rememberCoroutineScope()
  val lw = LinkWellTheme.colors

  var hasKey by remember { mutableStateOf(true) }
  var draft by remember { mutableStateOf("") }
  var replyTo by remember { mutableStateOf<ChatMessage?>(null) }
  var editing by remember { mutableStateOf<ChatMessage?>(null) }
  var actionsFor by remember { mutableStateOf<ChatMessage?>(null) }
  var menu by remember { mutableStateOf(false) }
  var members by remember { mutableStateOf<List<MemberDto>?>(null) }
  var showMembers by remember { mutableStateOf(false) }
  var confirmLeave by remember { mutableStateOf(false) }
  val focus = remember { FocusRequester() }

  // This chat is "open": polled every 5 s and marked read (see ForegroundSync).
  DisposableEffect(chatId) {
    container.openChatId.value = chatId
    AppScope.launch { runCatching { session.engine.sync(chatId); session.engine.markRead(chatId) } }
    onDispose { if (container.openChatId.value == chatId) container.openChatId.value = null }
  }
  LaunchedEffect(chat?.encrypted) { hasKey = chat?.encrypted != true || container.keys.key(chatId) != null }
  LaunchedEffect(chatId) { members = runCatching { withContext(Dispatchers.IO) { session.hub.members(chatId) } }.getOrNull() }
  LaunchedEffect(replyTo, editing) { if (replyTo != null || editing != null) runCatching { focus.requestFocus() } }

  val byServerId = remember(messages) { messages.filter { it.serverId != null }.associateBy { it.serverId!! } }
  val reactionsByMsg = remember(reactions) { reactions.groupBy { it.messageId } }
  val items = remember(messages) { buildChatItems(messages).asReversed() }
  val listState = rememberLazyListState()
  val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 1 } }

  // Load older history from the hub when scrolled to the top.
  LaunchedEffect(listState, chatId) {
    snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
      .distinctUntilChanged()
      .collect { last ->
        if (last != null && last >= items.size - 3 && container.store.chat(chatId)?.olderCursor != null) {
          runCatching { session.engine.loadOlder(chatId) }
        }
      }
  }
  // Follow new messages only when already at the bottom (or when I sent one).
  LaunchedEffect(messages.lastOrNull()?.localId) {
    val newest = messages.lastOrNull() ?: return@LaunchedEffect
    if (atBottom || newest.mine) listState.animateScrollToItem(0)
  }

  val c = chat
  val protocol = c?.format?.supportsProtocol == true
  val canWrite = c != null && !c.gone && !c.readOnly && hasKey
  val group = c?.direct == false
  val subtitle = when {
    c == null -> ""
    c.gone -> "You no longer have access"
    c.encrypted && !hasKey -> "Key missing · scan this chat's QR again"
    group && members != null -> members!!.joinToString(", ") { it.username }
    c.encrypted -> "End-to-end encrypted"
    !protocol -> "Plain chat"
    else -> "Not encrypted"
  }

  Scaffold(
    containerColor = lw.chatBackground,
    topBar = {
      Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        Row(Modifier.statusBarsPadding().fillMaxWidth().height(64.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = back) { Icon(LwIcons.ArrowBack, "Back") }
          Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { showMembers = true }.padding(vertical = 6.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Avatar(c?.title.orEmpty(), 40.dp, icon = if (group) LwIcons.Group else null)
            Spacer(Modifier.width(12.dp))
            Column {
              Text(c?.title.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
              Row(verticalAlignment = Alignment.CenterVertically) {
                if (c?.encrypted == true && hasKey && !group) {
                  Icon(LwIcons.Lock, null, Modifier.size(11.dp), tint = MaterialTheme.colorScheme.primary)
                  Spacer(Modifier.width(4.dp))
                }
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
          }
          Box {
            IconButton(onClick = { menu = true }) { Icon(LwIcons.More, "More") }
            DropdownMenu(menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(16.dp)) {
              if (session.identity.canManage && c != null && !c.gone) {
                DropdownMenuItem(text = { Text("Invite with QR") }, leadingIcon = { Icon(LwIcons.QrCode, null, Modifier.size(20.dp)) }, onClick = {
                  menu = false
                  runner.run {
                    val qr = session.flows.inviteQr(c)
                    withContext(Dispatchers.Main) {
                      open(QrKey(
                        if (c.direct) "Scan to chat" else c.title,
                        if (c.direct) "Works once, valid for 7 days." else "Anyone who scans this joins the group for 7 days.",
                        qr, avatarName = c.title, group = !c.direct,
                      ))
                    }
                  }
                })
              }
              DropdownMenuItem(text = { Text("Members") }, leadingIcon = { Icon(LwIcons.Group, null, Modifier.size(20.dp)) }, onClick = { menu = false; showMembers = true })
              if (session.identity.canManage) {
                DropdownMenuItem(
                  text = { Text("Leave chat", color = lw.danger) },
                  leadingIcon = { Icon(LwIcons.Logout, null, Modifier.size(20.dp), tint = lw.danger) },
                  onClick = { menu = false; confirmLeave = true },
                )
              }
            }
          }
        }
      }
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { pad ->
    Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).imePadding()) {
      Box(Modifier.weight(1f).fillMaxWidth().background(Brush.verticalGradient(listOf(lw.chatGlow, lw.chatBackground)))) {
        LazyColumn(
          state = listState, reverseLayout = true, modifier = Modifier.fillMaxSize().testTag("messages"),
          // Bottom-aligned so a short chat sits above the composer, like other chat apps.
          verticalArrangement = Arrangement.Bottom,
          contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
        ) {
          items(items, key = { it.key }, contentType = { it::class }) { item ->
            when (item) {
              is ChatItem.Day -> DayChip(item.label)
              is ChatItem.Msg -> {
                val m = item.m
                Box(Modifier.animateItem()) {
                  MessageRow(
                    item = item, group = group,
                    replied = m.replyTo?.let { byServerId[it] },
                    reactions = m.serverId?.let { reactionsByMsg[it] }.orEmpty(),
                    read = m.mine && m.cursor != null && c != null && m.cursor!! <= c.othersReadCursor,
                    canReply = canWrite && m.serverId != null && !m.deleted,
                    onReply = { replyTo = m; editing = null },
                    onLongPress = { if (!m.deleted) actionsFor = m },
                    onTap = { if (m.state == SendState.FAILED) runner.run { session.engine.retry(m.localId) } },
                  )
                }
              }
            }
          }
          if (messages.isEmpty()) item { EncryptedNotice(c?.encrypted == true) }
        }
        JumpToLatest(!atBottom, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { scope.launch { listState.animateScrollToItem(0) } }
      }
      Composer(
        enabled = canWrite,
        disabledText = when {
          c?.gone == true -> "You can't send messages to this chat anymore."
          c?.readOnly == true -> "You can only read this chat."
          !hasKey -> "Scan this chat's QR code to unlock it."
          else -> ""
        },
        draft = draft, onDraft = { draft = it },
        replyTo = replyTo, editing = editing, focus = focus,
        onCancel = { if (editing != null) draft = ""; replyTo = null; editing = null },
        onSend = {
          val text = draft.trim()
          val edit = editing; val reply = replyTo
          draft = ""; replyTo = null; editing = null
          AppScope.launch {
            runCatching {
              if (edit != null) session.engine.edit(edit, text) else session.engine.send(chatId, text, reply?.serverId)
            }.onFailure { e -> withContext(Dispatchers.Main) { snackbar.showSnackbar(friendlyError(e)) } }
          }
        },
      )
    }
  }

  actionsFor?.let { m ->
    ModalBottomSheet(onDismissRequest = { actionsFor = null }, containerColor = MaterialTheme.colorScheme.surface) {
      Column(Modifier.padding(bottom = 20.dp).navigationBarsPadding()) {
        // Preview of the message being acted on.
        Text(
          m.body ?: "Message", maxLines = 2, overflow = TextOverflow.Ellipsis,
          style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp),
        )
        if (protocol && m.serverId != null && canWrite) {
          val mineNow = reactions.firstOrNull { it.messageId == m.serverId && it.deviceId == session.identity.deviceId }?.emoji
          Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            QUICK_REACTIONS.forEach { e ->
              val selected = mineNow == e
              Box(
                Modifier.size(46.dp).clip(CircleShape)
                  .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                  .clickable { actionsFor = null; runner.run { session.engine.react(m, if (selected) "" else e) } },
                contentAlignment = Alignment.Center,
              ) { Text(e, style = MaterialTheme.typography.headlineSmall) }
            }
          }
          Spacer(Modifier.height(10.dp))
        }
        if (canWrite && m.serverId != null) SheetAction("Reply", LwIcons.Reply) { actionsFor = null; replyTo = m; editing = null }
        if (m.body != null && m.content == Content.TEXT) SheetAction("Copy text", LwIcons.Copy) {
          actionsFor = null
          scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("message", m.body))) }
        }
        if (m.mine && protocol && canWrite && m.serverId != null && m.content == Content.TEXT) {
          SheetAction("Edit", LwIcons.Edit) { actionsFor = null; editing = m; replyTo = null; draft = m.body.orEmpty() }
          SheetAction("Delete for everyone", LwIcons.Delete, lw.danger) { actionsFor = null; runner.run { session.engine.deleteForEveryone(m) } }
        }
        SheetAction("Delete for me", LwIcons.Delete, lw.danger) { actionsFor = null; runner.run { session.engine.deleteForMe(m) } }
      }
    }
  }

  if (showMembers) {
    ModalBottomSheet(onDismissRequest = { showMembers = false }, containerColor = MaterialTheme.colorScheme.surface) {
      Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp).navigationBarsPadding()) {
        Text(if (group) "Members" else "Chat info", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(LwIcons.Lock, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
          Text(
            if (c?.encrypted == true) "  End-to-end encrypted · keys shared only by QR" else "  Not encrypted",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.height(16.dp))
        val list = members
        if (list == null) Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else list.forEach { mem ->
          Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(mem.username, 40.dp)
            Spacer(Modifier.width(12.dp))
            Text(mem.username + if (mem.username == session.identity.username) " (you)" else "", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (mem.role != "member") Text(mem.role, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
          }
        }
      }
    }
  }

  if (confirmLeave) {
    AlertDialog(
      onDismissRequest = { confirmLeave = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Leave chat?") },
      text = { Text("You'll stop getting messages. Your copy of the history stays on this phone.") },
      confirmButton = {
        TextButton(onClick = {
          confirmLeave = false
          runner.run(onDone = back) { session.flows.leave(chatId); session.engine.refreshChats() }
        }) { Text("Leave", color = lw.danger) }
      },
      dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
    )
  }
}

/** Small round button that appears when scrolled up; jumps to the newest message. */
@Composable
private fun JumpToLatest(visible: Boolean, modifier: Modifier, onClick: () -> Unit) {
  AnimatedVisibility(visible, modifier = modifier, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
    SmallFloatingActionButton(
      onClick = onClick, shape = CircleShape,
      containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.primary,
    ) { Icon(LwIcons.ArrowDown, "Latest messages") }
  }
}

@Composable
private fun SheetAction(label: String, icon: Painter, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 15.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(icon, null, Modifier.size(22.dp), tint = tint)
    Spacer(Modifier.width(18.dp))
    Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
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
  focus: FocusRequester,
  onCancel: () -> Unit,
  onSend: () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  Surface(color = colors.surface, shadowElevation = 6.dp) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp)) {
      if (!enabled) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
          Icon(LwIcons.Info, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
          Spacer(Modifier.width(8.dp))
          Text(disabledText, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        return@Column
      }
      AnimatedVisibility(replyTo != null || editing != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val target = editing ?: replyTo
        val accent = if (editing != null) colors.primary else target?.let { SenderColors[stableIndex(it.senderDeviceId, SenderColors.size)] } ?: colors.primary
        Row(
          Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceVariant).height(IntrinsicSize.Min),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
          Icon(if (editing != null) LwIcons.Edit else LwIcons.Reply, null, Modifier.padding(start = 10.dp).size(18.dp), tint = accent)
          Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(if (editing != null) "Edit message" else "Reply to ${target?.senderName.orEmpty()}", style = MaterialTheme.typography.labelLarge, color = accent)
            Text(target?.body.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
          }
          IconButton(onClick = onCancel) { Icon(LwIcons.Close, "Cancel", Modifier.size(18.dp)) }
        }
      }
      Row(verticalAlignment = Alignment.Bottom) {
        // TextFieldValue so text set from outside (Edit) puts the cursor at the end.
        var field by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
        if (field.text != draft) field = TextFieldValue(draft, TextRange(draft.length))
        Box(
          Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(colors.surfaceVariant)
            .padding(horizontal = 18.dp, vertical = 13.dp),
          contentAlignment = Alignment.CenterStart,
        ) {
          if (draft.isEmpty()) Text("Message", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
          BasicTextField(
            value = field, onValueChange = { field = it; onDraft(it.text.take(4000)) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary), maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("composer"),
          )
        }
        Spacer(Modifier.width(8.dp))
        val ready = draft.isNotBlank()
        val scale by animateFloatAsState(if (ready) 1f else 0.86f, label = "send")
        Box(
          Modifier.size(48.dp).scale(scale).clip(CircleShape)
            .then(if (ready) Modifier.background(BrandGradient) else Modifier.background(colors.surfaceVariant))
            .clickable(enabled = ready, onClick = onSend).testTag("send"),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            if (editing != null) LwIcons.Check else LwIcons.Send, if (editing != null) "Save" else "Send",
            Modifier.size(22.dp), tint = if (ready) Color.White else colors.onSurfaceVariant,
          )
        }
      }
    }
  }
}
