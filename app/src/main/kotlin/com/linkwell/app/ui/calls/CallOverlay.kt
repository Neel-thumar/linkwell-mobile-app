package com.linkwell.app.ui.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.core.calls.CallEnd
import com.linkwell.core.calls.CallState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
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
 * Full-screen call UI above the whole app: incoming (answer / decline), calling, connecting,
 * in the call and a short "why it ended" note. Voice: avatar, timer, mute, speaker, end.
 * Video: the other person full screen (avatar while their camera is off), my picture in a
 * corner (mirrored for the front camera), plus camera on/off and flip.
 * Shown whenever the session's [com.linkwell.core.calls.CallEngine] is not idle.
 */
@Composable
fun CallOverlay() {
  val context = LocalContext.current
  val session = context.app.container.session.collectAsStateWithLifecycle().value ?: return
  val controller = context.app.calls
  val calls = session.calls
  val state by calls.state.collectAsStateWithLifecycle()
  val muted by calls.muted.collectAsStateWithLifecycle()
  val cameraOn by calls.cameraOn.collectAsStateWithLifecycle()
  val remoteCameraOn by calls.remoteCameraOn.collectAsStateWithLifecycle()
  val speaker by controller.speaker.collectAsStateWithLifecycle()
  val link by context.app.container.peerLinks.current.collectAsStateWithLifecycle()
  val noTrack = remember { MutableStateFlow<VideoTrack?>(null) }
  val localVideo by (link?.localVideo ?: noTrack).collectAsStateWithLifecycle()
  val remoteVideo by (link?.remoteVideo ?: noTrack).collectAsStateWithLifecycle()
  val front by (link?.frontCamera ?: remember { MutableStateFlow(true) }).collectAsStateWithLifecycle()
  val s = state
  if (s is CallState.Idle) return

  val video = when (s) {
    is CallState.Incoming -> s.call.video
    is CallState.Outgoing -> s.video
    is CallState.Connecting -> s.video
    is CallState.Connected -> s.video
    is CallState.Ended -> s.video
    CallState.Idle -> false
  }

  val askToAnswer = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
    if (result[Manifest.permission.RECORD_AUDIO] == false || !context.granted(Manifest.permission.RECORD_AUDIO)) {
      Toast.makeText(context, "LinkWell needs the microphone for calls.", Toast.LENGTH_LONG).show()
      calls.decline()
    } else {
      calls.accept()
      // No camera permission: still answer, with my camera off.
      if (video && !context.granted(Manifest.permission.CAMERA)) calls.setCameraOn(false)
    }
  }
  fun answer() {
    val missing = with(CallPermissions) { context.missing(video) }
    if (missing.isEmpty()) calls.accept() else askToAnswer.launch(missing)
  }

  val name = when (s) {
    is CallState.Incoming -> s.call.from.name
    is CallState.Outgoing -> s.peerName
    is CallState.Connecting -> s.peerName
    is CallState.Connected -> s.peerName
    is CallState.Ended -> s.peerName
    CallState.Idle -> ""
  }
  val status = when (s) {
    is CallState.Incoming -> if (video) "LinkWell video call" else "LinkWell voice call"
    is CallState.Outgoing -> "Calling…"
    is CallState.Connecting -> "Connecting…"
    is CallState.Connected -> "" // timer instead
    is CallState.Ended -> endText(s.why, name)
    CallState.Idle -> ""
  }
  val inCall = s is CallState.Outgoing || s is CallState.Connecting || s is CallState.Connected
  val egl = link?.eglContext
  // Their picture once it arrives (and their camera is on); before that my own, so I can see how I look.
  val bigRemote = video && inCall && egl != null && remoteVideo != null && remoteCameraOn && s is CallState.Connected
  val bigLocal = video && inCall && egl != null && !bigRemote && s !is CallState.Connected && localVideo != null && cameraOn

  Box(
    Modifier.fillMaxSize().testTag("call-overlay")
      .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, Color(0xFF17142E))))
      // The overlay covers the app: swallow touches that miss a button.
      .clickable(enabled = true, indication = null, interactionSource = remember { MutableInteractionSource() }) {},
  ) {
    if (bigRemote) VideoView(remoteVideo!!, egl!!, mirror = false, overlay = false, Modifier.fillMaxSize().testTag("call-remote-video"))
    else if (bigLocal) VideoView(localVideo!!, egl!!, mirror = front, overlay = false, Modifier.fillMaxSize().testTag("call-local-video"))
    // Dim the video behind the text and buttons.
    if (bigRemote || bigLocal) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.55f)))))

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
      val showVideo = bigRemote || bigLocal
      Spacer(Modifier.height(if (showVideo) 8.dp else 72.dp))
      if (!showVideo) {
        com.linkwell.app.ui.components.PeerAvatar(null, null, name.ifBlank { "?" }, 112.dp)
        Spacer(Modifier.height(20.dp))
      }
      Text(name, style = if (showVideo) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center)
      Spacer(Modifier.height(6.dp))
      if (s is CallState.Connected) {
        Timer(s.sinceMs)
        if (video && !remoteCameraOn) Text("$name turned their camera off", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.7f))
      } else Text(status, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
      Box(Modifier.weight(1f))
      when (s) {
        is CallState.Incoming -> Row(Modifier.fillMaxWidth().padding(bottom = 32.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
          RoundAction(LwIcons.CallEnd, "Decline", Color(0xFFE5484D), "call-decline") { calls.decline() }
          RoundAction(if (video) LwIcons.Videocam else LwIcons.Call, "Answer", Color(0xFF2FBF71), "call-accept") { answer() }
        }
        is CallState.Ended -> Unit
        else -> {
          val size = if (video) 58.dp else 68.dp
          Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
            RoundAction(if (muted) LwIcons.MicOff else LwIcons.Mic, if (muted) "Unmute" else "Mute", toggle(muted), "call-mute", dark = muted, size = size) { calls.setMuted(!muted) }
            if (video) {
              RoundAction(if (cameraOn) LwIcons.Videocam else LwIcons.VideocamOff, if (cameraOn) "Camera" else "Camera off", toggle(!cameraOn), "call-camera", dark = !cameraOn, size = size) {
                if (!cameraOn && !context.granted(Manifest.permission.CAMERA)) Toast.makeText(context, "Allow the camera for LinkWell in Settings to turn it on.", Toast.LENGTH_LONG).show()
                else calls.setCameraOn(!cameraOn)
              }
              RoundAction(LwIcons.FlipCamera, "Flip", toggle(false), "call-flip", size = size) { calls.switchCamera() }
            }
            RoundAction(LwIcons.VolumeUp, "Speaker", toggle(speaker), "call-speaker", dark = speaker, size = size) { controller.setSpeaker(!speaker) }
            RoundAction(LwIcons.CallEnd, "End", Color(0xFFE5484D), "call-end", size = size) { calls.hangUp() }
          }
        }
      }
    }

    // My picture in the corner once theirs is big.
    if (bigRemote && localVideo != null && cameraOn) {
      Box(Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(top = 72.dp, end = 16.dp).size(width = 104.dp, height = 156.dp).clip(RoundedCornerShape(16.dp))) {
        VideoView(localVideo!!, egl!!, mirror = front, overlay = true, Modifier.fillMaxSize().testTag("call-self-view"))
      }
    }
  }
}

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

private fun toggle(on: Boolean) = if (on) Color.White else Color.White.copy(alpha = 0.18f)

@Composable
private fun Timer(sinceMs: Long) {
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(sinceMs) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
  val secs = ((now - sinceMs) / 1000).coerceAtLeast(0)
  Text("%d:%02d".format(secs / 60, secs % 60), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.testTag("call-timer"))
}

@Composable
private fun RoundAction(icon: Painter, label: String, fill: Color, tag: String, dark: Boolean = false, size: Dp = 68.dp, onClick: () -> Unit) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(size).clip(CircleShape).background(fill).clickable(onClick = onClick).testTag(tag), contentAlignment = Alignment.Center) {
      Icon(icon, label, Modifier.size(size * 0.44f), tint = if (dark) Color(0xFF17142E) else Color.White)
    }
    Spacer(Modifier.height(8.dp))
    Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f))
  }
}

private fun endText(why: CallEnd, name: String) = when (why) {
  CallEnd.DECLINED -> "Call declined"
  CallEnd.MISSED -> "No answer"
  CallEnd.HUNG_UP, CallEnd.NONE -> "Call ended"
  CallEnd.OFFLINE -> "$name isn't available. Calls need LinkWell open on both phones."
  CallEnd.BUSY -> "$name is on another call"
  CallEnd.UNAVAILABLE -> "Calls aren't available in this chat"
  CallEnd.FAILED -> "Couldn't connect. Some networks block direct calls."
  CallEnd.CONNECTION_LOST -> "Connection lost"
  CallEnd.ERROR -> "The call failed. Check your connection."
}
