package com.linkwell.app.ui.chat

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ChatCodeKey
import com.linkwell.app.ChatExit
import com.linkwell.app.ChatInfoKey
import com.linkwell.app.ChatPrivacyKey
import com.linkwell.app.MediaFilesKey
import com.linkwell.app.MediaKey
import com.linkwell.app.SendContent
import com.linkwell.app.VoiceKey
import com.linkwell.app.WallpaperKey
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.sendPreviewKey
import com.linkwell.app.shareKey
import com.linkwell.app.sync.Connection
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.calls.CallPermissions
import com.linkwell.app.ui.common.KnownFaces
import com.linkwell.app.ui.common.clipOf
import com.linkwell.app.ui.common.openOr
import com.linkwell.app.ui.common.presenceText
import com.linkwell.app.ui.common.typingText
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ChatTopBar
import com.linkwell.app.ui.components.DeleteMessageDialog
import com.linkwell.app.ui.components.DialogText
import com.linkwell.app.ui.components.FindBar
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwDialog
import com.linkwell.app.ui.components.LwIconButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwSnackbarHost
import com.linkwell.app.ui.components.PeerAvatar
import com.linkwell.app.ui.components.offerUndo
import com.linkwell.app.ui.lock.AppLock
import com.linkwell.app.ui.lock.LockAnswer
import com.linkwell.app.ui.lock.rememberLockQuestion
import com.linkwell.app.ui.qr.rememberCodeScanner
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.core.account.NeedsAccountException
import com.linkwell.core.calls.CallState
import com.linkwell.core.chat.onlyComputers
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.Chat
import com.linkwell.core.chat.ChatEngine
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.Peer
import com.linkwell.core.chat.SendState
import com.linkwell.core.chat.format
import com.linkwell.core.control.Control
import com.linkwell.core.control.CardCodec
import com.linkwell.core.control.ControlCodec
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** Name, second line and picture on top of a chat. */
@Immutable
data class ChatHead(val title: String, val subtitle: String?, val online: Boolean = false, val kind: AvatarKind = AvatarKind.Person, val photoOf: String? = null, val photoVersion: String? = null, val waiting: Boolean = false)

/** What the top of [chat] says. [name]: my own name for it. Null [hasKey]: not known yet. [noLink]: why nothing can arrive now, said instead of who is online. [typing]: who is writing, said instead of who is online. */
internal fun chatHead(chat: Chat, name: String?, hasKey: Boolean?, waiting: Boolean, computer: Boolean, peers: List<Peer>, members: List<String>?, noLink: String? = null, typing: String? = null): ChatHead {
  // Alone with a computer: whether that is on, not how many are.
  val group = !chat.direct && !(computer && peers.size <= 1)
  val presence = noLink ?: typing ?: presenceText(peers, group, short = true)
  val people = members ?: peers.map { it.name }.distinct()
  val photo = if (group) null else peers.firstOrNull { it.avatarVersion != null }
  return ChatHead(
    // Nobody is there yet: the server's name for it is my own.
    title = name ?: if (waiting) "New chat" else chat.title, waiting = waiting,
    subtitle = when {
      chat.gone -> "You're no longer in this chat"
      waiting -> "Waiting for your friend"
      !chat.encrypted -> listOfNotNull("Not private", presence).joinToString(" · ")
      hasKey == false -> "Locked on this phone"
      group && !computer && noLink == null && typing == null && people.isNotEmpty() -> (listOfNotNull(presence) + people.joinToString(", ")).joinToString(" · ")
      else -> presence
    },
    online = noLink == null && !group && !chat.gone && !waiting && peers.any { it.online },
    kind = if (computer) AvatarKind.Computer else if (group) AvatarKind.Group else AvatarKind.Person,
    photoOf = photo?.deviceId, photoVersion = photo?.avatarVersion,
  )
}

internal fun noLink(connection: Connection): String? = when (connection) {
  Connection.NO_INTERNET -> "No internet"
  Connection.CANT_CONNECT -> "Can't connect. Trying again…"
  else -> null
}

internal fun noWriting(chat: Chat, hasKey: Boolean?): NoWriting? = when {
  chat.gone -> NoWriting.Gone
  chat.encrypted && hasKey == false -> NoWriting.Locked
  chat.readOnly -> NoWriting.ReadOnly
  else -> null
}

/** Why a call cannot be placed right now. */
private enum class NoCall { ThisPhoneOffline, TheyAreAway }

private fun Context.has(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** One conversation. State that must survive rotation is in [ConversationModel], the text being written in [ChatDraft]. */
@Composable
fun ChatScreen(chatId: String, focus: String? = null, open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val activity = LocalActivity.current
  val app = context.app
  val container = app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val model = viewModel(key = chatId) { ConversationModel(app, session, chatId, focus) }
  val draft = model.draft

  val stored by model.chat.collectAsStateWithLifecycle()
  val rows by model.rows.collectAsStateWithLifecycle()
  val prefs by model.prefs.collectAsStateWithLifecycle()
  val hasKey by model.hasKey.collectAsStateWithLifecycle()
  val starred by model.starred.collectAsStateWithLifecycle()
  val reactions by model.reactions.collectAsStateWithLifecycle()
  val hello by model.hello.collectAsStateWithLifecycle()
  val peers by session.engine.peers.collectAsStateWithLifecycle()
  val writing by remember(session, chatId) { session.engine.typing.chats.map { it[chatId].orEmpty() }.distinctUntilChanged() }.collectAsStateWithLifecycle(emptySet())
  val enterSends by container.prefs.enterSends.collectAsStateWithLifecycle()
  val wallpaper by container.prefs.defaultWallpaper.collectAsStateWithLifecycle()
  val textScale by container.prefs.textScale.collectAsStateWithLifecycle()
  val connection by app.sync.connection.collectAsStateWithLifecycle()
  val callState by session.calls.state.collectAsStateWithLifecycle()
  // What the server can do is learned while connecting.
  val caps = remember(connection) { session.caps }

  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val runner = rememberRunner(snackbar)
  val withAccount = rememberAccountGate(snackbar)
  val clipboard = LocalClipboard.current
  val list = rememberLazyListState()
  val field = remember { FocusRequester() }

  LifecycleStartEffect(model) {
    model.arrive()
    onStopOrDispose {
      model.leave()
      if (activity?.isChangingConfigurations != true) model.holdRecording()
    }
  }
  DisposableEffect(model) { onDispose { if (activity?.isChangingConfigurations != true) VoicePlayer.stop() } }
  LaunchedEffect(model) { for (text in model.says) snackbar.showSnackbar(text) }
  LaunchedEffect(callState is CallState.Idle) { if (callState !is CallState.Idle) { model.holdRecording(); VoicePlayer.stop() } }

  // An edit also survives the end of the process.
  var keptEdit by rememberSaveable { mutableStateOf<List<String>?>(null) }
  LaunchedEffect(model) {
    keptEdit?.let { (id, original, text) -> if (draft.edit == null) draft.edit = EditOf(id, original, text) }
  }
  LaunchedEffect(draft.edit) { keptEdit = draft.edit?.let { listOf(it.localId, it.original, it.text) } }

  val c = stored
  val group = c?.direct == false
  val computer = hello != null
  val protocol = c?.format?.supportsProtocol == true
  val waiting = c != null && session.engine.waitingForOther(c)
  val here = remember(peers, chatId) { peers.inChat(chatId) }
  /** Also before the computer has introduced itself. */
  val computerOnly = computer || onlyComputers(here)
  // Before the hub has said who is here: the photo known from last time.
  val known by produceState(KnownFaces.peek(chatId), chatId) { value = withContext(Dispatchers.IO) { KnownFaces.get(context).of(chatId) } }
  val head = c?.let { chatHead(it, prefs?.customName, hasKey, waiting, computer, here, model.members, noLink(connection), typingText(writing, here, group && !(computer && here.size <= 1), session.identity.username)) }
    ?.let { h -> if (c.direct && here.isEmpty() && !waiting) h.copy(photoOf = known?.deviceId, photoVersion = known?.version) else h }
  val title = head?.title.orEmpty()
  val closed = c?.let { noWriting(it, hasKey) }
  val canWrite = c != null && closed == null && (hasKey != null || !c.encrypted)
  val files = caps.blobs && c?.encrypted == true && protocol

  // ---- things that open over the chat ----
  var menu by remember { mutableStateOf(false) }
  var attach by remember { mutableStateOf(false) }
  var commands by remember { mutableStateOf(false) }
  var unlock by rememberSaveable { mutableStateOf(false) }
  var leaving by rememberSaveable { mutableStateOf(false) }
  var actionsFor by remember { mutableStateOf<ChatMessage?>(null) }
  var deleting by remember { mutableStateOf<ChatMessage?>(null) }
  var noCall by rememberSaveable { mutableStateOf<NoCall?>(null) }
  var askingForCall by rememberSaveable { mutableStateOf<Boolean?>(null) }

  fun needs(what: String) {
    scope.launch {
      if (snackbar.showSnackbar("$what You can allow it in Android's settings.", actionLabel = "Settings") == SnackbarResult.ActionPerformed) {
        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
      }
    }
  }
  fun toComposer() { runCatching { field.requestFocus() } }

  // A recording is only here: going back asks first.
  var dropping by rememberSaveable { mutableStateOf(false) }
  fun leaveScreen() {
    model.holdRecording()
    if (model.recording == Recording.Off) back() else dropping = true
  }

  // ---- photos, files, voice: picked things go to the preview, never straight out ----
  fun preview(uris: List<Uri>, photos: Boolean) {
    if (uris.isNotEmpty()) open(sendPreviewKey(chatId, SendContent(uris, photos, draft.text, draft.reply?.serverId)))
  }
  val pickPhotos = rememberLauncherForActivityResult(PickMultipleVisualMedia(10)) { preview(it, photos = true) }
  val pickFile = rememberLauncherForActivityResult(OpenDocument()) { uri -> preview(listOfNotNull(uri), photos = false) }
  // The camera app may push LinkWell out of memory: the place of its picture is in saved state.
  var capture by rememberSaveable { mutableStateOf<String?>(null) }
  val takePicture = rememberLauncherForActivityResult(TakePicture()) { ok ->
    val file = capture?.let(::File) ?: return@rememberLauncherForActivityResult
    capture = null
    if (ok) preview(listOf(Uri.fromFile(file)), photos = true) else file.delete()
  }
  fun openCamera() {
    val file = FileActions.newCapture(context)
    capture = file.absolutePath
    runCatching { takePicture.launch(FileActions.uriFor(context, file.absolutePath)) }.onFailure { capture = null; model.say("No camera app found on this phone.") }
  }
  // Android refuses the camera app to an app that could ask for the camera itself and did not get it.
  val askCamera = rememberLauncherForActivityResult(RequestPermission()) { if (it) openCamera() else needs("LinkWell needs the camera to take a photo.") }
  val askMic = rememberLauncherForActivityResult(RequestPermission()) { if (it) model.startRecording() else needs("LinkWell needs the microphone to record a voice message.") }

  var saving by rememberSaveable { mutableStateOf<String?>(null) }
  val saveFile = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { target ->
    val id = saving
    saving = null
    if (target != null && id != null) runner.run(onDone = { snackbar.showSnackbar("Saved") }) {
      container.db.chats().attachment(id)?.let { FileActions.copyTo(context, it.toModel(), target) }
    }
  }

  // ---- calls ----
  fun placeCall(video: Boolean) { session.calls.start(chatId, title, video) }
  val askForCall = rememberLauncherForActivityResult(RequestMultiplePermissions()) { answer ->
    val video = askingForCall ?: return@rememberLauncherForActivityResult
    askingForCall = null
    if (!context.has(Manifest.permission.RECORD_AUDIO)) { needs("LinkWell needs the microphone for calls."); return@rememberLauncherForActivityResult }
    placeCall(video)
    // Video without the camera: the call still goes, they see my name instead.
    if (video && !computerOnly && answer[Manifest.permission.CAMERA] == false) session.calls.setCameraOn(false)
  }
  fun call(video: Boolean, anyway: Boolean = false) {
    when {
      connection == Connection.NO_INTERNET || connection == Connection.CANT_CONNECT -> noCall = NoCall.ThisPhoneOffline
      !anyway && caps.presence && !caps.pushCalls && here.isNotEmpty() && here.none { it.online } -> { askingForCall = video; noCall = NoCall.TheyAreAway }
      with(CallPermissions) { context.missing(video && !computerOnly) }.isNotEmpty() -> askingForCall = video
      else -> { askingForCall = null; placeCall(video) }
    }
  }

  // ---- computer ----
  // A phone without a lock has nothing to ask with; any other failure to ask is a no.
  val askLock = rememberLockQuestion { model.lockAnswered(it == LockAnswer.Yes || (it == LockAnswer.CannotAsk && !AppLock.canLock(context))) }
  /** Every way to send [cmd], also for the second time, goes through here: dangerous actions first ask for the phone's own lock. */
  fun guarded(cmd: String?, action: () -> Unit) {
    scope.launch {
      val h = model.helloNow()
      val cap = h?.caps?.firstOrNull { it.name == cmd }
      // Without the computer's list nobody knows whether it is dangerous, so it counts as that.
      if (cap?.gated == true || (h == null && cmd != null)) { model.waitForLock(action); askLock("Confirm “${cap?.label ?: cmd}”", "This runs on your computer") } else action()
    }
  }
  /** Buttons and forms of an agent's card; a red button asks for the phone's own lock, also for the second time. */
  fun sendAct(label: String, danger: Boolean, d: JsonObject) {
    val go = { model.sendControl("act", d) }
    if (danger) { model.waitForLock(go); askLock("Confirm “$label”", "This runs on your computer") } else go()
  }
  fun runCommand(cmd: String, args: JsonObject?, onSent: () -> Unit = {}) = guarded(cmd) {
    onSent()
    model.sendControl("cmd", ControlCodec.cmdData(newId("c"), cmd, args, System.currentTimeMillis()))
  }
  fun retry(m: ChatMessage) {
    val act = if (m.content == Content.CONTROL) ControlCodec.parseRaw(m.raw, mine = true) as? Control.Act else null
    if (act != null) {
      val again = { model.sendControlAgain(m) }
      if (act.danger) { model.waitForLock(again); askLock("Confirm “${act.label}”", "This runs on your computer") } else again()
    } else if (m.content == Content.CONTROL) guarded((ControlCodec.parseRaw(m.raw, mine = true) as? Control.Cmd)?.cmd) { model.sendControlAgain(m) } else model.retry(m)
  }
  fun send() {
    if (!draft.text.trimStart().startsWith("/")) { model.send(); return }
    scope.launch {
      if (model.tooEarlyForCommands()) { model.say("Your computer hasn't sent its list of actions yet. Your text stays here."); return@launch }
      val command = model.helloNow()?.let { parseSlash(it, draft.text.trim()) }
      if (command != null) runCommand(command.first.name, command.second) { draft.type("") } else model.send()
    }
  }

  // ---- unlocking ----
  val scan = rememberCodeScanner(
    snackbar, onPhone = { model.unlockWith(it) }, onChat = { link -> withAccount { model.unlockWith(link) } },
  )

  // ---- the list ----
  fun openFile(m: ChatMessage, a: Attachment) {
    val path = a.path
    when {
      m.mine && a.state == AttState.FAILED -> model.retry(m)
      a.state == AttState.EXPIRED -> model.say("This file is no longer available. Ask ${if (m.mine) "someone who has it" else m.senderName} to send it again.")
      a.state == AttState.REMOTE || a.state == AttState.FAILED -> model.fetch(a)
      a.isAudio && path != null -> VoicePlayer.toggle(a.messageLocalId, path) { model.say("This voice message can't be played.") }
      a.state != AttState.READY -> Unit
      a.isImage -> open(MediaKey(chatId, a.messageLocalId))
      !FileActions.open(context, a) -> model.say("No app on this phone can open this file.")
    }
  }
  fun reply(m: ChatMessage) {
    val id = m.serverId ?: return
    draft.edit = null
    draft.reply = ReplyTo(m.localId, id, if (m.mine) "You" else m.senderName, messageWords(m, model.rows.value?.page?.attachments?.get(m.localId)))
    toComposer()
  }
  fun tap(m: ChatMessage) = when {
    m.mine && m.state == SendState.FAILED -> retry(m)
    m.content == Content.LOCKED && stored?.gone != true -> unlock = true
    else -> actionsFor = m
  }
  val tapNow by rememberUpdatedState(::tap)
  val fileNow by rememberUpdatedState(::openFile)
  val commandNow by rememberUpdatedState { cmd: String, args: JsonObject? -> runCommand(cmd, args) }
  val replyNow by rememberUpdatedState(::reply)
  val actNow by rememberUpdatedState { label: String, danger: Boolean, d: JsonObject -> sendAct(label, danger, d) }
  val events = remember(model) {
    MessageEvents(
      tap = { tapNow(it) }, actions = { actionsFor = it }, file = { m, a -> fileNow(m, a) }, uploads = model.uploads, cancelUpload = model::cancelUpload, reply = { replyNow(it) },
      quote = { q -> q.localId?.let { model.goTo(it) } }, react = model::react, command = { cmd, args -> commandNow(cmd, args) },
      confirm = { card, value -> model.sendControl("tap", ControlCodec.tapData(newId("t"), card.id, value, card.cmdHash)) },
      form = { form, values -> model.sendControl("form", ControlCodec.formData(newId("f"), form.id, values)) },
      // The time is that of the tap: an answer to the lock question that takes long makes it old, and the computer refuses it.
      action = { card, a -> actNow(a.label, a.danger, CardCodec.actionData(newId("a"), card, a, System.currentTimeMillis())) },
      cardForm = { card, f, values -> actNow(f.submit, false, CardCodec.formData(newId("a"), card, f, values, System.currentTimeMillis())) },
    )
  }
  val dangerous = remember(rows, hello) { dangerousCommands(rows?.page?.messages.orEmpty(), hello) }
  val look = ListLook(
    group = group, canReply = canWrite, readUpTo = c?.othersReadCursor ?: 0, textScale = textScale, starred = starred, reactions = reactions,
    highlight = model.query.takeIf { model.searching && it.isNotBlank() }, flash = model.hitKey ?: model.flash, busy = model.busy.toMap(), older = model.older,
    dangerous = dangerous, otherName = title.takeIf { c?.direct == true && !waiting && !computer },
  )

  BackHandler(model.recording != Recording.Off) { leaveScreen() }
  BackHandler(model.searching) { model.closeSearch() }
  BackHandler(!model.searching && draft.edit != null) { draft.edit = null }

  // ---- drawing ----
  ChatFrame(
    wallpaper = prefs?.wallpaper ?: wallpaper, snackbar = snackbar,
    top = {
      if (model.searching) FindBar(model.query, model::search, model.hitWords, { model.step(1) }, { model.step(-1) }, model::closeSearch)
      else ChatHeader(head, ::leaveScreen, { open(ChatInfoKey(chatId)) }) {
        // The hub calls between two people. A computer of my own account needs a hub that allows it (R-18); the call page says so until then.
        if (caps.calls && c != null && closed == null && !waiting && (c.direct || computerOnly || model.members?.size == 2)) {
          if (caps.videoCalls) LwIconButton(LwIcons.Videocam, "Video call", { call(video = true) }, Modifier.testTag("video-call"))
          LwIconButton(LwIcons.Call, "Voice call", { call(video = false) }, Modifier.testTag("call"))
        }
        Box {
          LwIconButton(LwIcons.More, "More", { menu = true })
          ChatMenu(menu, canAdd = group && !computer && c.gone == false && !c.readOnly && hasKey != false, canLeave = model.canLeave && c?.gone == false, canTalk = canWrite && !waiting, onDismiss = { menu = false }) { item ->
            when (item) {
              ChatMenuItem.Voice -> open(VoiceKey(chatId))
              ChatMenuItem.Search -> model.openSearch()
              ChatMenuItem.Photos -> open(MediaFilesKey(chatId))
              ChatMenuItem.AddPeople -> withAccount { open(ChatCodeKey(chatId)) }
              ChatMenuItem.Wallpaper -> open(WallpaperKey(chatId))
              ChatMenuItem.Info -> open(ChatInfoKey(chatId))
              ChatMenuItem.Leave -> leaving = true
            }
          }
        }
      }
    },
    bottom = {
      // Around both: the mic gives way to the recording bar while the finger is still on it.
      Box(Modifier.allFingersUp(model::letGoOfMic)) { when {
        c == null -> Unit
        closed != null -> NoComposer(closed, model.unlocking) { unlock = true }
        model.recording != Recording.Off -> VoiceComposer(model.recording == Recording.Running, model.holding, { model.recordedMs }, model::dropRecording, model::sendRecording, model::hearRecording)
        else -> Composer(
          draft.text, { t -> draft.edit.let { e -> if (e == null) model.type(t) else if (!e.saving) draft.edit = e.copy(text = t) } }, draft.reply, draft.edit, files, enterSends, field,
          onSend = ::send, onSaveEdit = model::saveEdit, onCancel = { if (draft.edit != null) draft.edit = null else draft.reply = null },
          onAttach = { attach = true }, onCamera = { if (context.has(Manifest.permission.CAMERA)) openCamera() else askCamera.launch(Manifest.permission.CAMERA) },
          onMic = { if (context.has(Manifest.permission.RECORD_AUDIO)) model.startRecording() else askMic.launch(Manifest.permission.RECORD_AUDIO) },
          onMicDown = { context.has(Manifest.permission.RECORD_AUDIO).also { if (it) model.pressMic() } },
          above = {
            hello?.takeIf { draft.edit == null }?.let { h ->
              CommandBar(h, draft.text, onRun = { cmd, args -> runCommand(cmd, args) { if (draft.text.startsWith("/")) draft.type("") } }, onFill = { draft.type(it); toComposer() }, onAll = { commands = true })
            }
          },
        )
      } }
    },
  ) {
    val r = rows
    if (c != null && r != null) {
      val settled by rememberSettled(model.catchingUp)
      Conversation(
        model, r, look, events, list, peers,
        empty = when {
          !settled && c.syncCursor == null -> null
          waiting -> EmptyChat("Nobody is here yet. Your friend has to scan the code.", "Show the code") { withAccount { open(ChatCodeKey(chatId)) } }
          !c.encrypted -> EmptyChat("Not private: LinkWell can read what is written here.", "Say hi 👋".takeIf { canWrite && !computer }) { model.sendText(HI) }
          else -> EmptyChat("Private: only people in this chat can read it.", "Say hi 👋".takeIf { canWrite && !computer }, private = true) { model.sendText(HI) }
        },
      )
    }
  }

  // ---- sheets and questions ----
  if (attach) AttachSheet({ attach = false }, { pickPhotos.openOr(PickVisualMediaRequest(PickVisualMedia.ImageOnly), model::say) }, { pickFile.openOr(arrayOf("*/*"), model::say) })
  hello?.let { h -> if (commands) CommandSheet(h, onRun = { cap, args -> runCommand(cap.name, args) }, onDismiss = { commands = false }) }
  if (unlock) UnlockSheet(title.takeIf { c?.direct == true && !waiting }, { unlock = false }, scan, scan) { open(ChatPrivacyKey(chatId, enterKey = true)) }
  if (dropping && model.recording != Recording.Off) LwDialog("Delete recording?", { dropping = false }, buttons = {
    LwButton("Delete recording", { dropping = false; model.dropRecording(); back() }, Modifier.fillMaxWidth(), ButtonKind.Danger)
    LwButton("Keep it", { dropping = false }, Modifier.fillMaxWidth(), ButtonKind.Text)
  }) { DialogText("Your voice message isn't sent yet. If you leave this chat now, it is gone.") }
  if (leaving) LeaveDialog(exitWords(ChatExit.LEAVE, title, group, null), runner.isBusy("leave"), { leaving = false }) {
    fun leave() {
      runner.run(tag = "leave", onDone = { leaving = false; back() }, onError = { e -> (e is NeedsAccountException).also { if (it) { leaving = false; withAccount { leaving = true } } } }) {
        session.flows.leave(chatId)
        runCatching { session.engine.refreshChats() }
      }
    }
    leave()
  }

  actionsFor?.let { m ->
    val a = rows?.page?.attachments?.get(m.localId)
    val can = messageCan(m, a, canWrite, protocol, m.localId in starred)
    fun close() { actionsFor = null }
    MessageActionsSheet(
      messageWords(m, a), stateWords(m, m.cursor.let { it != null && it <= look.readUpTo }), can, m.serverId?.let { reactions[it] }?.list?.firstOrNull { it.mine }?.emoji, ::close,
      onReact = { close(); model.react(m, it) },
    ) { action ->
      close()
      when (action) {
        MessageAction.Retry -> retry(m)
        MessageAction.Reply -> reply(m)
        MessageAction.Star -> model.star(m, true)
        MessageAction.Unstar -> model.star(m, false)
        MessageAction.Copy -> scope.launch { clipboard.setClipEntry(clipOf("message", m.body.orEmpty())) }
        MessageAction.Forward -> open(shareKey(m.body.orEmpty(), forward = true))
        MessageAction.SaveFile -> { saving = m.localId; saveFile.openOr(a?.name?.ifBlank { null } ?: "file") { saving = null; model.say(it) } }
        MessageAction.ShareFile -> a?.let { FileActions.share(context, it, m.body) }
        MessageAction.Edit -> { draft.reply = null; draft.edit = EditOf(m.localId, m.body.orEmpty(), m.body.orEmpty()); toComposer() }
        MessageAction.Delete -> deleting = m
      }
    }
  }
  // Longer for people who asked Android for more time to act.
  val undoMs = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(ChatEngine.UNDO_MS, containsControls = true)?.coerceIn(ChatEngine.UNDO_MS, 120_000) ?: ChatEngine.UNDO_MS
  deleting?.let { m ->
    DeleteMessageDialog(
      onDismiss = { deleting = null }, onForEveryone = if (messageCan(m, null, canWrite, protocol, false).deleteForEveryone) ({ model.deleteForEveryone(m) }) else null,
      onForMe = { scope.launch { model.deleteForMe(m, undoMs); if (snackbar.offerUndo("Deleted from this phone", undoMs)) model.undoDelete(m) } },
    )
  }

  noCall?.let { why ->
    fun close() { noCall = null; askingForCall = null }
    LwDialog(if (why == NoCall.TheyAreAway) "$title isn't here now" else "You're not connected", ::close, buttons = {
      LwButton("Send a message", { close(); toComposer() }, Modifier.fillMaxWidth())
      if (why == NoCall.TheyAreAway) LwButton("Call anyway", { val video = askingForCall == true; noCall = null; call(video, anyway = true) }, Modifier.fillMaxWidth(), ButtonKind.Secondary)
      LwButton("Cancel", ::close, Modifier.fillMaxWidth(), ButtonKind.Text)
    }) {
      DialogText(if (why == NoCall.TheyAreAway) if (computerOnly) "The program that answers calls has to be running there." else "$title doesn't have LinkWell open. Calls only work when you both do." else "Calls need the internet. You can write a message now. Keep LinkWell open to send it.")
    }
  }
  if (askingForCall != null && noCall == null) {
    val video = askingForCall == true && !computerOnly
    val mic = !context.has(Manifest.permission.RECORD_AUDIO)
    LwDialog("Before you call", { askingForCall = null }, buttons = {
      LwButton("Continue", { askForCall.launch(with(CallPermissions) { context.missing(video) }) }, Modifier.fillMaxWidth())
      LwButton("Cancel", { askingForCall = null }, Modifier.fillMaxWidth(), ButtonKind.Text)
    }) {
      DialogText("Android will ask if LinkWell may use your ${if (video && mic) "microphone and camera" else if (video) "camera" else "microphone"}. It is used only during a call.")
    }
  }
}

private const val HI = "Hi 👋"

private fun newId(prefix: String) = prefix + UUID.randomUUID().toString().take(8)

/** True once the first check is done, or has taken so long that waiting for it says nothing any more. */
@Composable
private fun rememberSettled(catchingUp: Boolean) = remember { mutableStateOf(false) }.also { done ->
  LaunchedEffect(catchingUp) { if (catchingUp) delay(3_000); done.value = true }
}

@Composable
internal fun ChatHeader(head: ChatHead?, back: () -> Unit, onTitle: () -> Unit, actions: @Composable RowScope.() -> Unit) = ChatTopBar(
  head?.title.orEmpty(), head?.subtitle, back, if (head != null) onTitle else null, online = head?.online == true,
  avatar = {
    if (head != null) {
      // The same sign as in the chat list: nobody is there yet.
      if (head.waiting) Avatar(head.title, Sizes.avatarSmall, icon = LwIcons.QrCode)
      else if (head.photoVersion != null) PeerAvatar(head.photoOf, head.photoVersion, head.title, Sizes.avatarSmall, online = head.online)
      else Avatar(head.title, Sizes.avatarSmall, kind = head.kind, online = head.online)
    }
  },
  actions = { if (head != null) actions() },
)

/** Top bar, wallpaper behind everything under it, messages, and the composer floating over the wallpaper. */
@Composable
internal fun ChatFrame(wallpaper: String?, snackbar: SnackbarHostState, top: @Composable () -> Unit, bottom: @Composable () -> Unit, messages: @Composable () -> Unit) {
  Column(Modifier.fillMaxSize().background(LinkWellTheme.colors.paper).windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
    top()
    Box(Modifier.weight(1f).fillMaxWidth()) {
      WallpaperBackground(wallpaper, Modifier.matchParentSize())
      Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { messages() }
        // Its own line: Undo stays for seconds and would hide the newest message.
        LwSnackbarHost(snackbar)
        bottom()
      }
    }
  }
}
