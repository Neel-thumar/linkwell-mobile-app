package com.linkwell.app.ui.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.app
import com.linkwell.app.data.db.ChatRow
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.core.calls.CallState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Voice mode with [asked], or with the chat set in the voice settings, or with the one used last time; asks which chat when there is none. */
@Composable
fun VoiceScreen(asked: String?, openChat: (String) -> Unit, settings: () -> Unit, back: () -> Unit) {
  val container = LocalContext.current.app.container
  val saved by container.prefs.voiceChat.collectAsStateWithLifecycle()
  val home by container.prefs.voiceHome.collectAsStateWithLifecycle()
  var choosing by rememberSaveable { mutableStateOf(false) }
  /** Another chat than the page was opened with, chosen here. */
  var picked by rememberSaveable { mutableStateOf<String?>(null) }
  LaunchedEffect(asked) { if (asked != null && picked == null) container.prefs.setVoiceChat(asked) }
  // Null: not looked up yet.
  val rows by produceState<List<ChatRow>?>(null) { value = withContext(Dispatchers.IO) { container.db.chats().chatRows().first() }.filter { !it.gone && !it.readOnly } }
  val list = rows
  val id = if (choosing) null else picked ?: asked ?: home?.takeIf { h -> list?.any { it.id == h } == true } ?: saved
  val row = list?.firstOrNull { it.id == id }
  BackHandler(choosing) { choosing = false }
  when {
    list == null -> Box(Modifier.fillMaxSize().background(CallColors.background))
    row == null -> PickChat(list, back = { if (choosing) choosing = false else back() }) { choosing = false; picked = it; container.prefs.setVoiceChat(it) }
    else -> Talk(row, change = { choosing = true }, openChat = { openChat(row.id) }, settings, back)
  }
}

@Composable
internal fun PickChat(chats: List<ChatRow>, back: () -> Unit, pick: (String) -> Unit) = LwScreen(title = "Voice mode", back = back, scroll = false) {
  LazyColumn(Modifier.weight(1f), contentPadding = listPadding()) {
    item { PageIntro("Who do you want to talk to?", "Your words are sent as a message, and the answers are read aloud. Usually this is the chat with your computer.") }
    if (chats.isEmpty()) item { Notice("There is no chat yet. Connect your computer first, then come back.") }
    items(chats, key = { it.id }) { c ->
      LwRow(c.title, leading = { Avatar(c.title, Sizes.avatarSmall, kind = if (c.direct) AvatarKind.Person else AvatarKind.Group) }) { pick(c.id) }
    }
  }
}

/** [change]: talk to another chat. */
@Composable
private fun Talk(chat: ChatRow, change: () -> Unit, openChat: () -> Unit, settings: () -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val app = context.app
  val session = app.container.session.collectAsStateWithLifecycle().value ?: return
  val model = viewModel(key = "voice-${chat.id}") { VoiceModel(app, session, chat.id) }
  val view by model.view.collectAsStateWithLifecycle()
  val handsFree by app.container.prefs.handsFree.collectAsStateWithLifecycle()
  val times by app.container.prefs.voiceTimes.collectAsStateWithLifecycle()
  val look by app.container.prefs.voiceLook.collectAsStateWithLifecycle()
  val call by session.calls.state.collectAsStateWithLifecycle()
  val hearing = model.hearing.collectAsStateWithLifecycle()
  val sounding = model.sounding.collectAsStateWithLifecycle()

  LifecycleStartEffect(model) { model.arrive(); onStopOrDispose { model.leave() } }
  LaunchedEffect(call is CallState.Idle) { if (call !is CallState.Idle) model.stop() }
  val screen = LocalView.current
  DisposableEffect(screen) { screen.keepScreenOn = true; onDispose { screen.keepScreenOn = false } }

  fun mic() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
  val ask = rememberLauncherForActivityResult(RequestPermission()) { if (it) model.listen() else model.micRefused() }
  VoiceContent(
    chat.title, view, handsFree, times, level = { if (view.phase == VoicePhase.Listening) hearing.value else sounding.value },
    onTap = { if (mic()) model.tap() else ask.launch(Manifest.permission.RECORD_AUDIO) }, onHold = { model.hold() }, onLetGo = model::letGo, onStop = model::stop,
    onHandsFree = { app.container.prefs.setHandsFree(!handsFree) }, onChat = openChat, onChange = change, onSettings = settings, onClose = back, look = look,
    onAllow = { runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) } },
  )
}

internal fun phaseWords(v: VoiceView): String = when (v.phase) {
  VoicePhase.Idle -> "Hold to talk, or tap"
  VoicePhase.Listening -> if (v.held) "Let go to send" else "Listening"
  VoicePhase.Sending -> "Sending"
  VoicePhase.Thinking -> if (v.slow) "Still waiting for the answer" else "Waiting for the answer"
  VoicePhase.Speaking -> "Speaking"
}

/** Its own world, chosen by [look]: a moving picture that follows the voice, my words small above, the answer big below. */
@Composable
internal fun VoiceContent(
  title: String, v: VoiceView, handsFree: Boolean, showTimes: Boolean, level: () -> Float, onTap: () -> Unit, onHold: () -> Unit, onLetGo: () -> Unit, onStop: () -> Unit,
  onHandsFree: () -> Unit, onChat: () -> Unit, onChange: () -> Unit, onSettings: () -> Unit, onClose: () -> Unit, onAllow: () -> Unit,
  look: VoiceLook = VoiceLook.Galaxy,
) {
  val pulse = rememberPulse(v.phase, level)
  SystemBarIcons(dark = !look.dark)
  Box(Modifier.fillMaxSize().background(look.bottom), contentAlignment = Alignment.TopCenter) {
    Crossfade(look, animationSpec = Motion.spec(600), label = "ground") { l ->
      val scene = remember(l) { sceneOf(l) }
      Canvas(Modifier.fillMaxSize()) { drawRect(Brush.verticalGradient(listOf(l.top, l.bottom))); with(scene) { ground(pulse) } }
    }
    Column(Modifier.fillMaxSize().widthIn(max = Space.maxWidth).systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
      Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        LwIconButton(LwIcons.Close, "Close voice mode", onClose, tint = look.on)
        Text(title, style = MaterialTheme.typography.titleMedium, color = look.on, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f).clip(Corners.control).clickable(role = Role.Button, onClickLabel = "Talk to another chat", onClick = onChange).padding(vertical = Space.m).semantics { heading() })
        LwIconButton(LwIcons.Advanced, "Voice settings", onSettings, tint = look.on)
      }
      Orb(look, pulse, v.phase, onTap, onHold, onLetGo, Modifier.padding(top = Space.l, bottom = Space.s))
      Text(phaseWords(v), style = MaterialTheme.typography.titleMedium, color = look.onSoft, textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.m).semantics { liveRegion = LiveRegionMode.Polite })
      Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.xl, vertical = Space.s),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.l),
      ) {
        if (v.heard.isNotEmpty()) Text(v.heard, style = if (v.answer.isEmpty()) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge, color = if (v.answer.isEmpty()) look.on else look.onSoft, textAlign = TextAlign.Center)
        if (v.answer.isNotEmpty()) Text(v.answer, style = MaterialTheme.typography.headlineSmall, color = look.on, textAlign = TextAlign.Center)
        v.note?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = look.on, textAlign = TextAlign.Center) }
        if (v.needsMic) Pill(look, "Allow the microphone", onAllow)
        if (v.inChat) Pill(look, "Open the chat", onChat)
      }
      if (showTimes) v.times.words()?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = look.onSoft, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.s)) }
      Row(Modifier.fillMaxWidth().padding(horizontal = Space.s).padding(top = Space.s, bottom = Space.l), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
        Control(look, LwIcons.Refresh, "Hands-free", onHandsFree, on = handsFree)
        if (v.phase == VoicePhase.Listening || v.phase == VoicePhase.Speaking) Control(look, LwIcons.Stop, "Stop", onStop)
        Control(look, LwIcons.Forum, "Chat", onChat)
      }
    }
  }
}

@Composable
private fun Pill(look: VoiceLook, label: String, onClick: () -> Unit) =
  Surface(onClick = onClick, shape = Corners.round, color = look.controlOn, contentColor = look.onControlOn, modifier = Modifier.heightIn(min = 48.dp)) {
    Box(contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = Space.l, vertical = Space.m)) }
  }

/** Like CallButton, in the colours of the look. */
@Composable
private fun Control(look: VoiceLook, icon: Painter, label: String, onClick: () -> Unit, on: Boolean? = null) =
  Column(Modifier.width(if (isLargeText) 108.dp else 88.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Surface(onClick = onClick, shape = Corners.round, color = if (on == true) look.controlOn else look.control, contentColor = if (on == true) look.onControlOn else look.on,
      modifier = Modifier.size(60.dp).semantics { on?.let { stateDescription = if (it) "On" else "Off" } }) {
      Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(Sizes.icon + 2.dp)) }
    }
    Text(label, style = MaterialTheme.typography.titleSmall, color = look.on, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
      autoSize = TextAutoSize.StepBased(minFontSize = if (isLargeText) 9.sp else 12.sp, maxFontSize = 14.sp), modifier = Modifier.clearAndSetSemantics {})
  }

/** Shorter is a tap. As for voice messages in a chat. */
private const val HOLD_MS = 400L

/** The only button that matters. Its picture may reach over its edge. */
@Composable
private fun Orb(look: VoiceLook, pulse: Pulse, phase: VoicePhase, onTap: () -> Unit, onHold: () -> Unit, onLetGo: () -> Unit, modifier: Modifier = Modifier) {
  val action = when (phase) { VoicePhase.Listening -> "Finish and send"; VoicePhase.Speaking -> "Interrupt and talk"; else -> "Talk" }
  val tap by rememberUpdatedState(onTap); val hold by rememberUpdatedState(onHold); val letGo by rememberUpdatedState(onLetGo); val now by rememberUpdatedState(phase)
  // With big text the words need the room.
  val across = if (LocalDensity.current.fontScale > 1.3f) 144.dp else 256.dp
  Box(modifier.size(across)
    .semantics { role = Role.Button; onClick(action) { tap(); true } }
    // Listening starts with the finger, so that no word is lost. Lifted soon it was a tap; later, letting go sends.
    .pointerInput(Unit) {
      awaitEachGesture {
        awaitFirstDown().consume()
        val finishing = now == VoicePhase.Listening
        if (!finishing) tap()
        val up = withTimeoutOrNull(HOLD_MS) { while (awaitPointerEvent().changes.any { it.pressed }) Unit }
        if (up != null) { if (finishing) tap(); return@awaitEachGesture }
        hold()
        try { while (awaitPointerEvent().changes.any { it.pressed }) Unit } finally { letGo() }
      }
    }, contentAlignment = Alignment.Center) {
    Crossfade(look, animationSpec = Motion.spec(600), label = "orb") { l ->
      val scene = remember(l) { sceneOf(l) }
      Canvas(Modifier.fillMaxSize()) { with(scene) { orb(pulse, size.minDimension / 2) } }
    }
    val icon = when (phase) { VoicePhase.Idle -> LwIcons.MicFill; VoicePhase.Listening -> LwIcons.Send; VoicePhase.Speaking -> LwIcons.Sound; else -> LwIcons.Schedule }
    Icon(icon, action, Modifier.size(across / 5), tint = look.onCore)
  }
}
