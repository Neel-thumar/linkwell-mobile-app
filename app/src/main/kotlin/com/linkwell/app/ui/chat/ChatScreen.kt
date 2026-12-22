package com.linkwell.app.ui.chat

import android.content.ClipData
import android.content.Intent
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
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ChatInfoKey
import com.linkwell.app.QrKey
import com.linkwell.app.ShareKey
import com.linkwell.app.StarredKey
import com.linkwell.app.app
import com.linkwell.app.data.db.StarredEntity
import com.linkwell.app.data.db.toModel
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.components.SheetAction
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.presenceText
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
import com.linkwell.core.control.Cap
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import kotlinx.serialization.json.JsonObject
import com.linkwell.core.hub.MemberDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(chatId: String, focus: String? = null, open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val dao = container.db.chats()
  val chat by remember(chatId) { dao.chatFlow(chatId).map { it?.toModel() } }.collectAsStateWithLifecycle(null)
  val messages by remember(chatId) { dao.messagesFlow(chatId).map { l -> l.map { it.toModel() } } }.collectAsStateWithLifecycle(emptyList())
  val reactions by remember(chatId) { dao.reactionsFlow(chatId) }.collectAsStateWithLifecycle(emptyList())
  val prefs by remember(chatId) { dao.prefsFlow(chatId) }.collectAsStateWithLifecycle(null)
  val starredIds by remember(chatId) { dao.starredIds(chatId).map { it.toSet() } }.collectAsStateWithLifecycle(emptySet())
  val attachments by remember(chatId) { dao.attachmentsFlow(chatId).map { l -> l.associate { it.messageLocalId to it.toModel() } } }
    .collectAsStateWithLifecycle(emptyMap())
  val enterSends by container.prefs.enterSends.collectAsStateWithLifecycle()
  val defaultWallpaper by container.prefs.defaultWallpaper.collectAsStateWithLifecycle()
  val textScale by container.prefs.textScale.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val exportChat = rememberChatExporter(snackbar)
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
  var draftLoaded by remember { mutableStateOf(false) }
  // In-chat search: matches are local ids, newest first; [hitIndex] is the one on screen.
  var searching by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var hitIndex by remember { mutableStateOf(0) }
  // Message flashed after jumping to it (search, starred, reply quote).
  var flashId by remember { mutableStateOf<String?>(null) }
  // Files: attach sheet, camera target, save target, voice recording.
  var attachSheet by remember { mutableStateOf(false) }
  var commandSheet by remember { mutableStateOf(false) }
  // A chat with a script (device control): its newest `hello` gives the command list.
  val helloRaw by remember(chatId) { dao.latestHello(chatId) }.collectAsStateWithLifecycle(null)
  val hello = remember(helloRaw) { ControlCodec.parseRaw(helloRaw) as? Control.Hello }
  var cameraFile by remember { mutableStateOf<java.io.File?>(null) }
  var saveTarget by remember { mutableStateOf<com.linkwell.core.chat.Attachment?>(null) }
  val recorder = remember { VoiceRecorder(context) }
  var recording by remember { mutableStateOf(false) }
  DisposableEffect(Unit) { onDispose { recorder.cancel(); VoicePlayer.stop() } }

  /** Prepares (off the main thread) and sends one file; the caption is the current draft for the first one. */
  fun sendPrepared(prepare: () -> Pair<ByteArray, com.linkwell.core.chat.FileMeta>) {
    val caption = draft.trim().takeIf { it.isNotEmpty() }
    val reply = replyTo?.serverId
    if (caption != null) draft = ""
    replyTo = null
    AppScope.launch {
      runCatching {
        val (bytes, meta) = withContext(Dispatchers.Default) { prepare() }
        session.engine.sendFile(chatId, bytes, meta, caption, reply)
      }.onFailure { e -> withContext(Dispatchers.Main) { snackbar.showSnackbar(friendlyError(e)) } }
    }
  }
  val maxFile = session.caps.blobMaxBytes - com.linkwell.core.crypto.FileCrypto.OVERHEAD
  val pickPhotos = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(10),
  ) { uris -> uris.forEach { uri -> sendPrepared { FileActions.preparePhoto(context, uri) } } }
  val takePicture = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.TakePicture(),
  ) { ok ->
    val f = cameraFile ?: return@rememberLauncherForActivityResult
    cameraFile = null
    if (ok) sendPrepared { FileActions.preparePhoto(context, android.net.Uri.fromFile(f)).also { f.delete() } } else f.delete()
  }
  val pickFile = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
  ) { uri -> uri?.let { sendPrepared { FileActions.readDocument(context, it, maxFile) } } }
  val saveFile = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream"),
  ) { uri ->
    val a = saveTarget ?: return@rememberLauncherForActivityResult
    saveTarget = null
    uri?.let { runner.run(onDone = { snackbar.showSnackbar("Saved") }) { FileActions.copyTo(context, a, it) } }
  }
  val askMic = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) runCatching { recorder.start(); recording = true }.onFailure { e -> scope.launch { snackbar.showSnackbar(friendlyError(e)) } }
    else scope.launch { snackbar.showSnackbar("LinkWell needs the microphone to record voice messages.") }
  }
  fun startRecording() {
    val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
      android.content.pm.PackageManager.PERMISSION_GRANTED
    if (!granted) { askMic.launch(android.Manifest.permission.RECORD_AUDIO); return }
    VoicePlayer.stop()
    runCatching { recorder.start(); recording = true }.onFailure { e -> scope.launch { snackbar.showSnackbar(friendlyError(e)) } }
  }
  var pendingCallVideo by remember { mutableStateOf(false) }
  fun placeCall(video: Boolean) { chat?.let { session.calls.start(it.id, prefs?.customName ?: it.title, video) } }
  val askForCall = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
  ) { result ->
    val micOk = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
      android.content.pm.PackageManager.PERMISSION_GRANTED
    if (!micOk) { scope.launch { snackbar.showSnackbar("LinkWell needs the microphone for calls.") }; return@rememberLauncherForActivityResult }
    placeCall(pendingCallVideo)
    // Video without camera permission: the call still goes, with my camera off.
    if (pendingCallVideo && result[android.Manifest.permission.CAMERA] == false) session.calls.setCameraOn(false)
  }
  fun startCall(video: Boolean) {
    val missing = with(com.linkwell.app.ui.calls.CallPermissions) { context.missing(video) }
    if (missing.isNotEmpty()) { pendingCallVideo = video; askForCall.launch(missing); return }
    placeCall(video)
  }
  fun stopRecording(send: Boolean) {
    recording = false
    if (!send) { recorder.cancel(); return }
    val (bytes, ms) = recorder.finish() ?: run { scope.launch { snackbar.showSnackbar("Too short. Tap the mic, speak, then tap send.") }; return }
    sendPrepared { bytes to com.linkwell.core.chat.FileMeta("audio/mp4", "Voice message.m4a", durationMs = ms) }
  }
  fun takePhoto() {
    val dir = java.io.File(context.cacheDir, "camera").apply { mkdirs() }
    val file = java.io.File(dir, "capture-${System.currentTimeMillis()}.jpg")
    cameraFile = file
    takePicture.launch(FileActions.uriFor(context, file.absolutePath))
  }
  fun openAttachment(a: com.linkwell.core.chat.Attachment) {
    when {
      a.isImage -> open(com.linkwell.app.MediaKey(chatId, a.messageLocalId))
      !FileActions.open(context, a) -> scope.launch { snackbar.showSnackbar("No app on this phone can open this file.") }
    }
  }
  val inputFocus = remember { FocusRequester() }

  // This chat is "open": polled every 5 s and marked read (see ForegroundSync).
  DisposableEffect(chatId) {
    container.openChatId.value = chatId
    AppScope.launch { dao.prefs(chatId)?.takeIf { it.markedUnread }?.let { dao.upsertPrefs(it.copy(markedUnread = false)) } }
    AppScope.launch { runCatching { session.engine.sync(chatId); session.engine.markRead(chatId) } }
    onDispose { if (container.openChatId.value == chatId) container.openChatId.value = null }
  }
  LaunchedEffect(chat?.encrypted) { hasKey = chat?.encrypted != true || container.keys.key(chatId) != null }
  LaunchedEffect(chatId) { members = runCatching { withContext(Dispatchers.IO) { session.hub.members(chatId) } }.getOrNull() }
  LaunchedEffect(replyTo, editing) { if (replyTo != null || editing != null) runCatching { inputFocus.requestFocus() } }
  // Drafts are kept per chat (also filled by "share to LinkWell" and forward).
  LaunchedEffect(chatId) {
    draft = withContext(Dispatchers.IO) { dao.prefs(chatId)?.draft }.orEmpty()
    draftLoaded = true
  }
  LaunchedEffect(draft, draftLoaded) {
    if (!draftLoaded || editing != null) return@LaunchedEffect
    delay(400)
    withContext(Dispatchers.IO) { dao.updatePrefs(chatId) { it.copy(draft = draft.ifBlank { null }) } }
  }

  val byServerId = remember(messages) { messages.filter { it.serverId != null }.associateBy { it.serverId!! } }
  val reactionsByMsg = remember(reactions) { reactions.groupBy { it.messageId } }
  val items = remember(messages) { buildChatItems(collapseJobCards(messages)).asReversed() }
  val answered = remember(messages) { answeredCards(messages) }
  val listState = rememberLazyListState()
  val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 1 } }
  val hits = remember(items, searchQuery) {
    val q = searchQuery.trim()
    if (q.isEmpty()) emptyList()
    else items.filterIsInstance<ChatItem.Msg>()
      .filter { !it.m.deleted && it.m.content == Content.TEXT && it.m.body?.contains(q, ignoreCase = true) == true }
      .map { it.m.localId }
  }
  fun scrollTo(localId: String) {
    val index = items.indexOfFirst { it.key == localId }
    if (index >= 0) scope.launch { listState.animateScrollToItem(index, scrollOffset = -200) }
  }
  LaunchedEffect(hits, hitIndex) { hits.getOrNull(hitIndex)?.let { scrollTo(it) } }
  // Opened from search or starred: jump to that message once it is loaded, and flash it.
  var focusDone by remember { mutableStateOf(focus == null) }
  LaunchedEffect(items.size) {
    if (focusDone || focus == null) return@LaunchedEffect
    if (items.any { it.key == focus }) {
      focusDone = true
      scrollTo(focus)
      flashId = focus
      delay(1600)
      flashId = null
    }
  }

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
    if (!searching && focusDone && (atBottom || newest.mine)) listState.animateScrollToItem(0)
  }

  val c = chat
  val protocol = c?.format?.supportsProtocol == true
  val canWrite = c != null && !c.gone && !c.readOnly && hasKey

  fun sendControl(kind: String, d: JsonObject) {
    AppScope.launch {
      runCatching { session.engine.sendControl(chatId, kind, d) }
        .onFailure { e -> withContext(Dispatchers.Main) { snackbar.showSnackbar(friendlyError(e)) } }
    }
  }
  fun newId(prefix: String) = prefix + java.util.UUID.randomUUID().toString().take(8)
  /** Sends a script command. Commands marked dangerous or needsAuth first ask for the phone's lock. */
  fun runCommand(cap: Cap?, cmd: String, args: JsonObject?) {
    val d = ControlCodec.cmdData(newId("c"), cmd, args, System.currentTimeMillis())
    if (cap?.gated == true) {
      com.linkwell.app.ui.lock.confirmWithDeviceLock(context, "Confirm \"${cap.label}\"", "This runs on your computer") { ok ->
        if (ok) sendControl("cmd", d) else scope.launch { snackbar.showSnackbar("Not sent: the lock was not confirmed") }
      }
    } else sendControl("cmd", d)
  }
  val group = c?.direct == false
  val title = prefs?.customName ?: c?.title.orEmpty()
  val waiting = c != null && session.engine.waitingForOther(c)
  val peers by session.engine.peers.collectAsStateWithLifecycle()
  val chatPeers = peers.inChat(chatId)
  val presence = presenceText(chatPeers, group)
  val subtitle = when {
    c == null -> ""
    c.gone -> "You no longer have access"
    waiting -> "Waiting for someone to scan your code"
    c.encrypted && !hasKey -> "Key missing · scan this chat's QR again"
    presence != null && !group -> presence
    group && members != null -> members!!.joinToString(", ") { it.username } + (presence?.let { " · $it" } ?: "")
    c.encrypted -> "End-to-end encrypted"
    !protocol -> "Plain chat"
    else -> "Not encrypted"
  }

  Scaffold(
    containerColor = lw.chatBackground,
    topBar = {
      Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        if (searching) {
          SearchBar(
            query = searchQuery, onQuery = { searchQuery = it; hitIndex = 0 },
            position = if (hits.isEmpty()) null else hitIndex + 1 to hits.size,
            // hits are oldest-first in reversed items, so index 0 is the newest match.
            onOlder = { if (hits.isNotEmpty()) hitIndex = (hitIndex + 1) % hits.size },
            onNewer = { if (hits.isNotEmpty()) hitIndex = (hitIndex - 1 + hits.size) % hits.size },
            onClose = { searching = false; searchQuery = "" },
          )
          return@Surface
        }
        Row(Modifier.statusBarsPadding().fillMaxWidth().height(64.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = back) { Icon(LwIcons.ArrowBack, "Back") }
          Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { open(ChatInfoKey(chatId)) }.padding(vertical = 6.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val photo = if (group) null else chatPeers.firstOrNull { it.avatarVersion != null }
            com.linkwell.app.ui.components.PeerAvatar(photo?.deviceId, photo?.avatarVersion, title, 40.dp, icon = if (group) LwIcons.Group else null)
            Spacer(Modifier.width(12.dp))
            Column {
              Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
              Row(verticalAlignment = Alignment.CenterVertically) {
                if (c?.encrypted == true && hasKey && !group && !waiting) {
                  Icon(LwIcons.Lock, null, Modifier.size(11.dp), tint = MaterialTheme.colorScheme.primary)
                  Spacer(Modifier.width(4.dp))
                }
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
          }
          // Calls: two-person chats on hubs with `calls`; the other phone must have the app open.
          if (session.caps.calls && c?.direct == true && !c.gone && !c.readOnly && !waiting) {
            if (session.caps.videoCalls) {
              IconButton(onClick = { startCall(video = true) }, modifier = Modifier.testTag("video-call")) { Icon(LwIcons.Videocam, "Video call") }
            }
            IconButton(onClick = { startCall(video = false) }, modifier = Modifier.testTag("call")) { Icon(LwIcons.Call, "Voice call") }
          }
          IconButton(onClick = { searching = true }) { Icon(LwIcons.Search, "Search in chat") }
          Box {
            IconButton(onClick = { menu = true }) { Icon(LwIcons.More, "More") }
            ChatMenu(
              chatId, expanded = menu, snackbar = snackbar, open = open,
              onDismiss = { menu = false }, onExport = { exportChat(chatId) }, onSearch = { searching = true }, onLeft = back,
            )
          }
        }
      }
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { pad ->
    // The wallpaper fills everything under the top bar, also behind the floating composer.
    Box(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
    WallpaperBackground(prefs?.wallpaper ?: defaultWallpaper, Modifier.matchParentSize())
    Column(Modifier.fillMaxSize().imePadding()) {
      Box(Modifier.weight(1f).fillMaxWidth()) {
        // Message text size (Settings): scales only the conversation.
        val density = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(
          androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale * textScale),
        ) {
        LazyColumn(
          state = listState, reverseLayout = true, modifier = Modifier.fillMaxSize().testTag("messages"),
          // Bottom-aligned so a short chat sits above the composer, like other chat apps.
          verticalArrangement = Arrangement.Bottom,
          contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
        ) {
          items(items, key = { it.key }, contentType = { it::class }) { item ->
            when (item) {
              is ChatItem.Day -> DayChip(item.label)
              is ChatItem.Msg -> if (item.m.content == Content.SYSTEM) {
                SystemNote(item.m.body.orEmpty())
              } else if (item.m.content == Content.CONTROL) {
                val m = item.m
                val control = remember(m.raw, m.mine) { ControlCodec.parseRaw(m.raw, m.mine) }
                if (control != null) Box(Modifier.animateItem()) {
                  ControlRow(
                    m, control, answered,
                    onCmd = { cmd, args -> runCommand(hello?.caps?.firstOrNull { it.name == cmd }, cmd, args) },
                    onTap = { card, value -> sendControl("tap", ControlCodec.tapData(newId("t"), card.id, value, card.cmdHash)) },
                    onSubmit = { form, values -> sendControl("form", ControlCodec.formData(newId("f"), form.id, values)) },
                    onRetry = { runner.run { session.engine.retry(m.localId) } },
                  )
                }
              } else {
                val m = item.m
                Box(Modifier.animateItem()) {
                  MessageRow(
                    item = item, group = group,
                    senderAvatarVersion = if (m.mine) null else peers.byDevice(m.senderDeviceId)?.avatarVersion,
                    attachment = attachments[m.localId],
                    quoteText = m.replyTo?.let { byServerId[it] }?.let { q -> attachments[q.localId]?.preview },
                    onOpenAttachment = { attachments[m.localId]?.let { a -> openAttachment(a) } },
                    onFetchAttachment = { AppScope.launch { session.engine.downloadAttachment(m.localId) } },
                    highlight = searchQuery.takeIf { searching },
                    starred = m.localId in starredIds,
                    flash = flashId == m.localId || (searching && hits.getOrNull(hitIndex) == m.localId),
                    onQuoteTap = { m.replyTo?.let { r -> byServerId[r] }?.let { q -> scrollTo(q.localId); scope.launch { flashId = q.localId; delay(1600); flashId = null } } },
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
        }
        JumpToLatest(!atBottom, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { scope.launch { listState.animateScrollToItem(0) } }
      }
      if (hello != null && canWrite) {
        CommandBar(
          hello, draft,
          onRun = { cap, cmd, args -> draft = ""; runCommand(cap, cmd, args) },
          onFill = { draft = it },
          onAll = { commandSheet = true },
        )
      }
      Composer(
        enabled = canWrite,
        canAttach = session.caps.blobs && c?.encrypted == true && protocol,
        onAttach = { attachSheet = true },
        onCamera = { takePhoto() },
        recorder = recorder,
        recording = recording,
        onStartRecording = { startRecording() },
        onStopRecording = { send -> stopRecording(send) },
        disabledText = when {
          c?.gone == true -> "You can't send messages to this chat anymore."
          c?.readOnly == true -> "You can only read this chat."
          !hasKey -> "Scan this chat's QR code to unlock it."
          else -> ""
        },
        draft = draft, onDraft = { draft = it },
        replyTo = replyTo, editing = editing, focus = inputFocus, enterSends = enterSends,
        onCancel = { if (editing != null) draft = ""; replyTo = null; editing = null },
        onSend = {
          val text = draft.trim()
          val edit = editing; val reply = replyTo
          val slash = if (hello != null && edit == null) parseSlash(hello, text) else null
          if (slash != null) {
            draft = ""
            runCommand(slash.first, slash.first.name, slash.second)
            return@Composer
          }
          draft = ""; replyTo = null; editing = null
          AppScope.launch {
            dao.updatePrefs(chatId) { it.copy(draft = null) }
            runCatching {
              if (edit != null) session.engine.edit(edit, text) else session.engine.send(chatId, text, reply?.serverId)
            }.onFailure { e -> withContext(Dispatchers.Main) { snackbar.showSnackbar(friendlyError(e)) } }
          }
        },
      )
    }
    }
  }

  if (commandSheet && hello != null) {
    CommandSheet(hello, onRun = { cap -> runCommand(cap, cap.name, null) }, onFill = { draft = it }, onDismiss = { commandSheet = false })
  }
  if (attachSheet) {
    ModalBottomSheet(onDismissRequest = { attachSheet = false }, containerColor = MaterialTheme.colorScheme.surface) {
      Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
          com.linkwell.app.ui.components.ActionCircle("Gallery", LwIcons.Image, com.linkwell.app.ui.components.ActionColors.Purple, {
            attachSheet = false
            pickPhotos.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
          })
          com.linkwell.app.ui.components.ActionCircle("Camera", LwIcons.Camera, com.linkwell.app.ui.components.ActionColors.Pink, {
            attachSheet = false
            takePhoto()
          })
          com.linkwell.app.ui.components.ActionCircle("Document", LwIcons.FileDoc, com.linkwell.app.ui.components.ActionColors.Blue, {
            attachSheet = false
            pickFile.launch(arrayOf("*/*"))
          })
          com.linkwell.app.ui.components.ActionCircle("Voice", LwIcons.Mic, com.linkwell.app.ui.components.ActionColors.Amber, {
            attachSheet = false
            startRecording()
          })
        }
        Text(
          "End-to-end encrypted · kept on the server only until everyone has them (max ${session.caps.blobTtlDays} days)",
          style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.fillMaxWidth().padding(top = 10.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
      }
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
        val isStarred = m.localId in starredIds
        SheetAction(if (isStarred) "Unstar" else "Star", if (isStarred) LwIcons.StarFill else LwIcons.Star) {
          actionsFor = null
          AppScope.launch { if (isStarred) dao.unstar(m.localId) else dao.star(StarredEntity(m.localId, chatId, System.currentTimeMillis())) }
        }
        if (m.body != null && m.content == Content.TEXT) {
          SheetAction("Copy text", LwIcons.Copy) {
            actionsFor = null
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("message", m.body))) }
          }
          SheetAction("Forward", LwIcons.Forward) { actionsFor = null; open(ShareKey(m.body!!, "Forward to…")) }
          SheetAction("Share", LwIcons.Share) {
            actionsFor = null
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.body), null))
          }
        }
        if (m.mine && protocol && canWrite && m.serverId != null && m.content == Content.TEXT) {
          SheetAction("Edit", LwIcons.Edit) { actionsFor = null; editing = m; replyTo = null; draft = m.body.orEmpty() }
          SheetAction("Delete for everyone", LwIcons.Delete, lw.danger) { actionsFor = null; runner.run { session.engine.deleteForEveryone(m) } }
        }
        attachments[m.localId]?.let { a ->
          if (a.state == com.linkwell.core.chat.AttState.READY && a.path != null) {
            SheetAction("Save to…", LwIcons.Download) { actionsFor = null; saveTarget = a; saveFile.launch(a.name.ifBlank { "file" }) }
            SheetAction("Share", LwIcons.Share) { actionsFor = null; FileActions.share(context, a, m.body) }
          }
        }
        SheetAction("Delete for me", LwIcons.Delete, lw.danger) { actionsFor = null; runner.run { session.engine.deleteForMe(m) } }
      }
    }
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
private fun Composer(
  enabled: Boolean,
  canAttach: Boolean,
  onAttach: () -> Unit,
  onCamera: () -> Unit,
  recorder: VoiceRecorder,
  recording: Boolean,
  onStartRecording: () -> Unit,
  onStopRecording: (send: Boolean) -> Unit,
  disabledText: String,
  draft: String,
  onDraft: (String) -> Unit,
  replyTo: ChatMessage?,
  editing: ChatMessage?,
  focus: FocusRequester,
  enterSends: Boolean,
  onCancel: () -> Unit,
  onSend: () -> Unit,
) {
  // Floating pieces over the wallpaper (no full-width bar): attach circle, message pill with the
  // mic at its end, camera circle that turns into send once there is text.
  val colors = MaterialTheme.colorScheme
  val pill = colors.surface
  Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)) {
    if (!enabled) {
      Row(
        Modifier.fillMaxWidth().shadow(2.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(pill).padding(14.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
      ) {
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
        Modifier.fillMaxWidth().padding(bottom = 6.dp).shadow(2.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(pill)
          .height(IntrinsicSize.Min),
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
    if (recording) {
      Box(Modifier.fillMaxWidth().shadow(2.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(pill).padding(4.dp)) {
        RecordingBar(recorder, onCancel = { onStopRecording(false) }, onSend = { onStopRecording(true) })
      }
      return@Column
    }
    val files = canAttach && editing == null
    val ready = draft.isNotBlank()
    Row(verticalAlignment = Alignment.Bottom) {
      if (files) {
        Box(
          Modifier.size(48.dp).shadow(2.dp, CircleShape).clip(CircleShape).background(pill).clickable(onClick = onAttach),
          contentAlignment = Alignment.Center,
        ) { Icon(LwIcons.Attach, "Attach", Modifier.size(22.dp), tint = colors.onSurfaceVariant) }
        Spacer(Modifier.width(6.dp))
      }
      // TextFieldValue so text set from outside (Edit) puts the cursor at the end.
      var field by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
      if (field.text != draft) field = TextFieldValue(draft, TextRange(draft.length))
      Row(
        Modifier.weight(1f).heightIn(min = 48.dp).shadow(2.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(pill)
          .padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(Modifier.weight(1f).padding(vertical = 13.dp), contentAlignment = Alignment.CenterStart) {
          if (draft.isEmpty()) Text("Message", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
          BasicTextField(
            value = field, onValueChange = { field = it; onDraft(it.text.take(4000)) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary), maxLines = 6,
            keyboardOptions = KeyboardOptions(
              capitalization = KeyboardCapitalization.Sentences,
              imeAction = if (enterSends) ImeAction.Send else ImeAction.Default,
            ),
            keyboardActions = KeyboardActions(onSend = { if (draft.isNotBlank()) onSend() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("composer"),
          )
        }
        // Mic at the end of the box while it is empty.
        if (files && !ready) {
          IconButton(onClick = onStartRecording, modifier = Modifier.size(40.dp).testTag("mic")) {
            Icon(LwIcons.Mic, "Record voice message", Modifier.size(22.dp), tint = colors.onSurfaceVariant)
          }
        } else Spacer(Modifier.width(14.dp))
      }
      Spacer(Modifier.width(6.dp))
      // Camera while empty (when files are possible), send once there is text.
      val camera = files && !ready
      val active = ready || camera
      val scale by animateFloatAsState(if (active) 1f else 0.9f, label = "send")
      Box(
        Modifier.size(48.dp).scale(scale).shadow(if (active) 3.dp else 2.dp, CircleShape).clip(CircleShape)
          .then(if (active) Modifier.background(BrandGradient) else Modifier.background(pill))
          .clickable(enabled = active, onClick = if (camera) onCamera else onSend).testTag(if (camera) "camera" else "send"),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          when { camera -> LwIcons.Camera; editing != null -> LwIcons.Check; else -> LwIcons.Send },
          when { camera -> "Take a photo"; editing != null -> "Save"; else -> "Send" },
          Modifier.size(22.dp), tint = if (active) Color.White else colors.onSurfaceVariant,
        )
      }
    }
  }
}

/** Centered note for events (group renamed). */
@Composable
private fun SystemNote(text: String) {
  Box(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)) {
      Text(
        text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
      )
    }
  }
}

/** Search field that replaces the top bar while searching in the chat. */
@Composable
private fun SearchBar(
  query: String,
  onQuery: (String) -> Unit,
  position: Pair<Int, Int>?,
  onOlder: () -> Unit,
  onNewer: () -> Unit,
  onClose: () -> Unit,
) {
  val requester = remember { FocusRequester() }
  LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
  val colors = MaterialTheme.colorScheme
  Row(Modifier.statusBarsPadding().fillMaxWidth().height(64.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(onClick = onClose) { Icon(LwIcons.ArrowBack, "Close search") }
    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
      if (query.isEmpty()) Text("Search this chat", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
      BasicTextField(
        query, onQuery, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onOlder() }),
        modifier = Modifier.fillMaxWidth().focusRequester(requester).testTag("chatSearch"),
      )
    }
    if (query.isNotBlank()) {
      Text(
        position?.let { "${it.first} of ${it.second}" } ?: "No results",
        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
      )
    }
    IconButton(onClick = onOlder, enabled = position != null) { Icon(LwIcons.ArrowUp, "Older match") }
    IconButton(onClick = onNewer, enabled = position != null) { Icon(LwIcons.ArrowDown, "Newer match") }
  }
}

/** Replaces the composer while recording: time, cancel, send. */
@Composable
private fun RecordingBar(recorder: VoiceRecorder, onCancel: () -> Unit, onSend: () -> Unit) {
  var elapsed by remember { mutableStateOf(0L) }
  LaunchedEffect(Unit) { while (true) { elapsed = recorder.elapsedMs; kotlinx.coroutines.delay(200) } }
  val colors = MaterialTheme.colorScheme
  Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(onClick = onCancel) { Icon(LwIcons.Delete, "Cancel recording", tint = LinkWellTheme.colors.danger) }
    Box(Modifier.size(10.dp).clip(CircleShape).background(LinkWellTheme.colors.danger))
    Spacer(Modifier.width(10.dp))
    Text("Recording  " + clock(elapsed), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
    Box(
      Modifier.size(48.dp).clip(CircleShape).background(BrandGradient).clickable(onClick = onSend),
      contentAlignment = Alignment.Center,
    ) { Icon(LwIcons.Send, "Send voice message", Modifier.size(22.dp), tint = Color.White) }
  }
}
