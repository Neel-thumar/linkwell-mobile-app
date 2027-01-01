package com.linkwell.app.ui.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.calls.SOMEONE
import com.linkwell.app.calls.SoundKind
import com.linkwell.app.calls.SoundPlace
import com.linkwell.app.calls.SoundState
import com.linkwell.app.ui.chat.suggestDraft
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.clock
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ButtonStack
import com.linkwell.app.ui.components.CallButton
import com.linkwell.app.ui.components.CallButtonKind
import com.linkwell.app.ui.components.CallControls
import com.linkwell.app.ui.components.CallHeader
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwMenu
import com.linkwell.app.ui.components.LwMenuItem
import com.linkwell.app.ui.components.PeerAvatar
import com.linkwell.app.ui.theme.CallColors
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.calls.CallEnd
import com.linkwell.core.calls.CallState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private fun Context.granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

/** Permissions a call needs: the microphone always, the camera for video. */
object CallPermissions {
  fun all(video: Boolean): Array<String> =
    if (video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else arrayOf(Manifest.permission.RECORD_AUDIO)

  fun Context.missing(video: Boolean): Array<String> = all(video).filterNot { granted(it) }.toTypedArray()
}

/**
 * [hideName]: whoever holds the locked phone must not read who is calling. [answerNow]: Answer was tapped on the notification;
 * [answerTaken] confirms it. [unlock]: gets the phone's lock out of the way of Android's own questions, then says whether it worked.
 */
class OwnCallPage(val hideName: Boolean, val answerNow: Boolean, val answerTaken: () -> Unit, val unlock: ((Boolean) -> Unit) -> Unit)

/** The page for a call that was over before it could be shown. */
@Composable
fun CallOver() = CallContent(CallView(CallPhase.Over, SOMEONE, endText(CallEnd.MISSED, SOMEONE, iCalled = false)), CallEvents(), avatar = { PeerAvatar(null, null, SOMEONE, Sizes.avatarHero) })

/**
 * Full-screen call UI above the whole app: incoming (Answer, Decline), calling, connecting, in the call and a short note on why it ended.
 * Voice: photo, name, time, Mute, Speaker, End. Video: the other person full screen (their photo while their camera is off), my picture
 * in a corner (mirrored for the front camera), plus camera on/off and flip.
 * Shown whenever the session's [com.linkwell.core.calls.CallEngine] is not idle, and after a call nobody could take until it is closed:
 * the engine's own note is gone after 2.5 s, too short to choose "Send a message". That part lives here only; the engine is idle by then.
 * [page]: alone on [com.linkwell.app.calls.CallActivity], where nothing may lead into the app; null inside the app.
 */
@Composable
fun CallOverlay(page: OwnCallPage? = null) {
  val context = LocalContext.current
  val container = context.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val controller = context.app.calls
  val calls = session.calls
  val state by calls.state.collectAsStateWithLifecycle()
  val muted by calls.muted.collectAsStateWithLifecycle()
  val cameraOn by calls.cameraOn.collectAsStateWithLifecycle()
  val remoteCameraOn by calls.remoteCameraOn.collectAsStateWithLifecycle()
  val sound by controller.sound.state.collectAsStateWithLifecycle()
  val link by container.peerLinks.current.collectAsStateWithLifecycle()
  val noTrack = remember { MutableStateFlow<VideoTrack?>(null) }
  val localVideo by (link?.localVideo ?: noTrack).collectAsStateWithLifecycle()
  val remoteVideo by (link?.remoteVideo ?: noTrack).collectAsStateWithLifecycle()
  val front by (link?.frontCamera ?: remember { MutableStateFlow(true) }).collectAsStateWithLifecycle()

  var iCalled by remember(session) { mutableStateOf(false) }
  /** The call that found nobody; stays on screen after the engine is idle again. */
  var unanswered by remember(session) { mutableStateOf<CallState.Ended?>(null) }
  var closed by remember(session) { mutableStateOf<CallState?>(null) }
  LaunchedEffect(state) {
    when (val now = state) {
      is CallState.Outgoing -> { iCalled = true; unanswered = null }
      is CallState.Incoming -> { iCalled = false; unanswered = null }
      is CallState.Ended -> if (nobodyThere(now.why, iCalled, calls.computer.value ?: session.isComputer(now.chatId, null))) unanswered = now
      is CallState.Connecting, is CallState.Connected -> unanswered = null
      CallState.Idle -> Unit
    }
  }
  val s = if (state is CallState.Idle) unanswered ?: return else state
  if (s === closed) return

  val video = when (s) {
    is CallState.Incoming -> s.call.video
    is CallState.Outgoing -> s.video
    is CallState.Connecting -> s.video
    is CallState.Connected -> s.video
    is CallState.Ended -> s.video
    CallState.Idle -> false
  }

  val chatId = when (s) {
    is CallState.Incoming -> s.call.channelId
    is CallState.Outgoing -> s.chatId
    is CallState.Connecting -> s.chatId
    is CallState.Connected -> s.chatId
    is CallState.Ended -> s.chatId
    CallState.Idle -> null
  }
  val from = (s as? CallState.Incoming)?.call?.from
  val peers by session.engine.peers.collectAsStateWithLifecycle()
  /** It shows its screen, not a face, and gets no camera of mine. The device of the call decides; before it is known, the chat. */
  val called by calls.computer.collectAsStateWithLifecycle()
  val looksLike by produceState(false, chatId, from, peers) { value = chatId != null && session.isComputer(chatId, from) }
  val computer = called ?: looksLike
  val scope = rememberCoroutineScope()

  val askToAnswer = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
    if (result[Manifest.permission.RECORD_AUDIO] == false || !context.granted(Manifest.permission.RECORD_AUDIO)) {
      Toast.makeText(context, "Calls need the microphone. You can allow it in your phone's settings.", Toast.LENGTH_LONG).show()
      calls.decline()
    } else {
      calls.accept()
      // No camera permission: still answer, with my camera off.
      if (video && !context.granted(Manifest.permission.CAMERA)) calls.setCameraOn(false)
    }
  }
  fun answer() { scope.launch {
    // Asked here again: Answer on the notification comes before the page has found out.
    val camera = video && !(chatId != null && session.isComputer(chatId, from))
    val missing = with(CallPermissions) { context.missing(camera) }
    if (calls.state.value !is CallState.Incoming) return@launch
    if (missing.isEmpty()) calls.accept()
    else if (page == null) askToAnswer.launch(missing)
    // Not unlocked: the call goes on ringing, and Answer can be tapped again.
    else page.unlock { open -> if (open && calls.state.value is CallState.Incoming) askToAnswer.launch(missing) }
  } }
  if (page?.answerNow == true) LaunchedEffect(s) { if (s is CallState.Incoming) answer(); page.answerTaken() }

  val name = if (page?.hideName == true) SOMEONE else when (s) {
    is CallState.Incoming -> s.peerName
    is CallState.Outgoing -> s.peerName
    is CallState.Connecting -> s.peerName
    is CallState.Connected -> s.peerName
    is CallState.Ended -> s.peerName
    CallState.Idle -> ""
  }
  val inCall = s is CallState.Outgoing || s is CallState.Connecting || s is CallState.Connected
  val egl = link?.eglContext
  // Their picture once it arrives (and their camera is on); before that my own, so I can see how I look.
  val theirs = remoteVideo
  val own = localVideo
  val zoom = remember(chatId, video) { ScreenZoom() }
  val bigRemote = video && inCall && egl != null && theirs != null && remoteCameraOn && s is CallState.Connected
  val bigLocal = video && inCall && egl != null && !bigRemote && s !is CallState.Connected && own != null && cameraOn

  val offerMessage = s is CallState.Ended && nobodyThere(s.why, iCalled, computer)
  fun close() { closed = s; unanswered = null }
  val face = if (page?.hideName == true) null else remember(peers, chatId) { chatId?.let { id -> peers.inChat(id).firstOrNull { it.avatarVersion != null } } }
  val view = CallView(
    phase = when (s) { is CallState.Incoming -> CallPhase.Ringing; is CallState.Ended -> CallPhase.Over; else -> CallPhase.On },
    name = name, video = video, camera = video && !computer, muted = muted, cameraOn = cameraOn, sound = sound,
    status = when (s) {
      is CallState.Incoming -> if (video) "Video call" else "Voice call"
      is CallState.Outgoing -> "Calling…"
      is CallState.Connecting -> "Connecting…"
      is CallState.Connected -> null
      is CallState.Ended -> endText(s.why, name, iCalled, wakes = session.caps.pushCalls, computer = computer)
      CallState.Idle -> null
    },
    sinceMs = (s as? CallState.Connected)?.sinceMs,
    note = when {
      s is CallState.Incoming -> with(CallPermissions) { askText(name, context.missing(video && !computer).toList()) }
      s is CallState.Connected && video && !remoteCameraOn -> if (computer) "$name isn't showing its screen" else "$name turned their camera off"
      else -> null
    },
    picture = bigRemote || bigLocal, offerMessage = offerMessage, bare = bigRemote && computer && zoom.bare,
  )
  CallWindow(own = page != null, awake = video && inCall, back = { if (offerMessage) close() }) { CallContent(
    view, CallEvents(
      answer = ::answer, decline = calls::decline, end = calls::hangUp, mute = { calls.setMuted(!muted) }, flip = calls::switchCamera, speaker = controller.sound::toggleSpeaker, place = controller.sound::choose,
      camera = {
        // The camera cannot join a call that began without its permission (WebRtcLink), so this points to the next one.
        if (!cameraOn && !context.granted(Manifest.permission.CAMERA)) Toast.makeText(context, "Allow the camera in your phone's settings to use it in your next call.", Toast.LENGTH_LONG).show()
        else calls.setCameraOn(!cameraOn)
      },
      message = {
        close()
        // The call usually started in that chat: it is still underneath.
        if (chatId != null) AppScope.launch {
          // The other person never learns of the call by itself.
          if (!computer) runCatching { suggestDraft(container, session, chatId, TRIED_TO_CALL) }
          if (container.openChatId.value != chatId) container.pendingOpenChat.value = chatId
        }
      },
      close = ::close,
    ),
    avatar = { PeerAvatar(face?.deviceId, face?.avatarVersion, name.ifBlank { "?" }, Sizes.avatarHero) },
    big = {
      if (bigRemote && computer) ScreenView(theirs, egl, zoom, Modifier.fillMaxSize().testTag("call-screen"))
      else if (bigRemote) VideoView(theirs, egl, mirror = false, overlay = false, Modifier.fillMaxSize().testTag("call-remote-video"))
      else if (bigLocal) VideoView(own, egl, mirror = front, overlay = false, Modifier.fillMaxSize().testTag("call-local-video"))
    },
    // My picture in the corner once theirs is big.
    mine = if (bigRemote && own != null && cameraOn && !computer) ({ VideoView(own, egl, mirror = front, overlay = true, Modifier.fillMaxSize().testTag("call-self-view")) }) else null,
    gestures = if (bigRemote && computer) zoom.gestures else null,
  ) }
}

/**
 * A window of its own above the app: dialogs, sheets and menus are windows too and would cover a page drawn in the app's window,
 * so that a phone rings and shows no way to answer. [own]: the activity shows nothing else, no window needed. [awake]: the screen stays on.
 */
@Composable
private fun CallWindow(own: Boolean, awake: Boolean, back: () -> Unit, content: @Composable () -> Unit) {
  // The keyboard of the chat underneath would cover the buttons.
  val keyboard = LocalSoftwareKeyboardController.current
  val focus = LocalFocusManager.current
  LaunchedEffect(Unit) { focus.clearFocus(); keyboard?.hide() }
  // Back must not walk through the screens under the call. It ends nothing: End does.
  if (own) { BackHandler(onBack = back); content() }
  else Dialog(back, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    // The page is dark in both themes: light icons in the bars.
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window
    // Nobody touches the screen in a video call.
    DisposableEffect(view, awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    LaunchedEffect(window) { window?.let { w -> WindowCompat.getInsetsController(w, w.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false } } }
    content()
  }
}

internal enum class CallPhase { Ringing, On, Over }

/** What the call screen shows. [status] null = the running time since [sinceMs]. [picture]: a video fills the screen. */
internal data class CallView(
  val phase: CallPhase, val name: String, val status: String?, val sinceMs: Long? = null, val note: String? = null, val video: Boolean = false, val picture: Boolean = false,
  val muted: Boolean = false, val cameraOn: Boolean = true, val sound: SoundState = SoundState(), val offerMessage: Boolean = false,
  /** Video: my camera can be sent. Not to a computer, which only shows its screen. */
  val camera: Boolean = video,
  /** Only the picture: names and buttons are hidden until the next tap. */
  val bare: Boolean = false,
)

internal class CallEvents(
  val answer: () -> Unit = {}, val decline: () -> Unit = {}, val end: () -> Unit = {}, val mute: () -> Unit = {}, val camera: () -> Unit = {}, val flip: () -> Unit = {},
  val speaker: () -> Unit = {}, val place: (SoundPlace) -> Unit = {}, val message: () -> Unit = {}, val close: () -> Unit = {},
)

/** The call screen without any call logic; [big] and [mine] are the video pictures, [gestures] what fingers do to the big one. The same in light and dark mode. */
@Composable
internal fun CallContent(v: CallView, on: CallEvents, avatar: @Composable () -> Unit, big: @Composable () -> Unit = {}, mine: (@Composable () -> Unit)? = null, gestures: Modifier? = null) = LinkWellTheme(darkTheme = true) {
  Box(
    Modifier.fillMaxSize().testTag("call-overlay").semantics { paneTitle = "Call with ${v.name}" }.background(CallColors.background)
      // The overlay covers the app: swallow touches that miss a button.
      .then(gestures ?: Modifier.clickable(enabled = true, indication = null, interactionSource = remember { MutableInteractionSource() }) {}),
  ) {
    big()
    if (v.bare) return@Box
    // Dim the video behind the text and buttons.
    if (v.picture) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to CallColors.scrim, 0.3f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = Space.m, vertical = Space.l), horizontalAlignment = Alignment.CenterHorizontally) {
      // Scrolls when large text needs more than the screen; the buttons below always stay.
      Column(Modifier.weight(1f).fillMaxWidth().then(if (gestures == null) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(top = if (v.picture) 0.dp else 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val status = v.status ?: v.sinceMs?.let { runningTime(it) }.orEmpty()
        // A running time must not be read out every second.
        val live = if (v.status != null) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
        if (v.picture) {
          Text(v.name, style = MaterialTheme.typography.titleLarge, color = CallColors.on, textAlign = TextAlign.Center, maxLines = 2)
          Text(status, style = MaterialTheme.typography.titleMedium, color = CallColors.on, textAlign = TextAlign.Center, modifier = live)
        } else CallHeader(v.name, status, live, avatar)
        v.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (v.picture) CallColors.on else CallColors.onSoft, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = Space.xl, vertical = Space.l)) }
      }
      when (v.phase) {
        CallPhase.Ringing -> CallControls(Modifier.padding(vertical = Space.l)) {
          CallButton(LwIcons.CallEnd, "Decline", on.decline, Modifier.testTag("call-decline"), CallButtonKind.End)
          CallButton(if (v.video) LwIcons.Videocam else LwIcons.Call, "Answer", on.answer, Modifier.testTag("call-accept"), CallButtonKind.Answer)
        }
        CallPhase.On -> Column(Modifier.padding(bottom = Space.l), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xl)) {
          CallControls {
            CallButton(if (v.muted) LwIcons.MicOff else LwIcons.Mic, "Mute", on.mute, Modifier.weight(1f).testTag("call-mute"), on = v.muted)
            if (v.camera) {
              CallButton(if (v.cameraOn) LwIcons.Videocam else LwIcons.VideocamOff, "Camera", on.camera, Modifier.weight(1f).testTag("call-camera"), on = v.cameraOn)
              CallButton(LwIcons.FlipCamera, "Flip", on.flip, Modifier.weight(1f).testTag("call-flip"))
            }
            SoundButton(v.sound, on.speaker, on.place, Modifier.weight(1f))
          }
          CallButton(LwIcons.CallEnd, "End", on.end, Modifier.testTag("call-end"), CallButtonKind.End)
        }
        CallPhase.Over -> if (v.offerMessage) ButtonStack(Modifier.padding(horizontal = Space.s)) {
          LwButton("Send a message", on.message, Modifier.fillMaxWidth().testTag("call-message"))
          LwButton("Close", on.close, Modifier.fillMaxWidth().testTag("call-close"), ButtonKind.Text)
        }
      }
    }

    mine?.let {
      Box(Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(top = 80.dp, end = Space.l).size(width = 104.dp, height = 156.dp).clip(Corners.media)) { it() }
    }
  }
}

/** Speaker on and off; with buds or a headset connected it shows where the sound is and opens the list of places. */
@Composable
private fun SoundButton(sound: SoundState, toggle: () -> Unit, choose: (SoundPlace) -> Unit, modifier: Modifier) {
  if (!sound.choice) { CallButton(LwIcons.VolumeUp, "Speaker", toggle, modifier.testTag("call-speaker"), on = sound.speaker); return }
  var open by remember { mutableStateOf(false) }
  Box(modifier, contentAlignment = Alignment.TopCenter) {
    CallButton(soundIcon(sound.at?.kind), soundWord(sound.at?.kind), { open = true }, Modifier.fillMaxWidth().testTag("call-sound"))
    LwMenu(open, { open = false }) {
      sound.places.forEach { place ->
        LwMenuItem(place.name, if (place == sound.at) LwIcons.Check else soundIcon(place.kind)) { open = false; choose(place) }
      }
    }
  }
}

@Composable
private fun soundIcon(kind: SoundKind?) = when (kind) { SoundKind.Bluetooth, SoundKind.Wired -> LwIcons.Headphones; SoundKind.Phone -> LwIcons.Smartphone; else -> LwIcons.VolumeUp }

internal fun soundWord(kind: SoundKind?) = when (kind) { SoundKind.Bluetooth -> "Bluetooth"; SoundKind.Wired -> "Headset"; SoundKind.Phone -> "Phone"; else -> "Speaker" }

/** Draws a WebRTC video track. [overlay] puts it above another video surface (the self view). */
@Composable
private fun VideoView(track: VideoTrack, egl: EglBase.Context, mirror: Boolean, overlay: Boolean, modifier: Modifier) {
  var renderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
  AndroidView(
    factory = { ctx ->
      SurfaceViewRenderer(ctx).apply {
        init(egl, null)
        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        setEnableHardwareScaler(true)
        if (overlay) setZOrderMediaOverlay(true)
      }.also { renderer = it }
    },
    update = { it.setMirror(mirror) },
    onRelease = { it.release() },
    modifier = modifier,
  )
  val r = renderer
  if (r != null) {
    DisposableEffect(track, r) {
      runCatching { track.addSink(r) }
      // The track may already be disposed when the call closed first.
      onDispose { runCatching { track.removeSink(r) } }
    }
  }
}

@Composable
private fun runningTime(sinceMs: Long): String {
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(sinceMs) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
  return clock(now - sinceMs)
}

internal const val TRIED_TO_CALL = "I tried to call you"

/** Calls that reached nobody, so writing is the next best thing. */
internal fun nobodyThere(why: CallEnd, iCalled: Boolean, computer: Boolean = false) = iCalled && (why == CallEnd.OFFLINE || why == CallEnd.MISSED || (computer && why == CallEnd.UNAVAILABLE))

/** Said before the phone's own permission question. Null when nothing will be asked. */
internal fun askText(name: String, missing: List<String>): String? {
  val mic = Manifest.permission.RECORD_AUDIO in missing
  val camera = Manifest.permission.CAMERA in missing
  return when {
    mic && camera -> "When you answer, your phone asks for the microphone and camera, so $name can hear and see you. The camera is your choice."
    mic -> "When you answer, your phone asks for the microphone, so $name can hear you."
    camera -> "When you answer, your phone asks for the camera. Without it you can still talk."
    else -> null
  }
}

/** [wakes]: a call also rings a closed app, so "not open" is not the reason. */
internal fun endText(why: CallEnd, name: String, iCalled: Boolean, wakes: Boolean = false, computer: Boolean = false) = if (computer && why == CallEnd.OFFLINE) "$name isn't ready for calls. The program that answers them has to be running there."
else if (computer && why == CallEnd.UNAVAILABLE) "Calls to $name don't work yet. LinkWell's server can't connect them so far."
else when (why) {
  CallEnd.DECLINED -> "$name can't talk now"
  CallEnd.MISSED -> if (iCalled) "No answer" else "The call had already ended"
  CallEnd.HUNG_UP, CallEnd.NONE -> "Call ended"
  CallEnd.OFFLINE -> if (wakes) "$name's phone can't be reached right now" else "$name doesn't have LinkWell open. Calls only work when you both do."
  CallEnd.BUSY -> "$name is on another call"
  CallEnd.UNAVAILABLE -> "Calls don't work in this chat"
  CallEnd.FAILED -> "Couldn't connect. Some networks block calls. Another Wi-Fi or mobile data may work."
  CallEnd.CONNECTION_LOST -> "The connection was lost"
  CallEnd.ERROR -> "The call didn't work. Check your internet and try again."
}
