package com.linkwell.app.ui.calls

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.core.calls.CallEnd
import com.linkwell.core.calls.CallState
import kotlinx.coroutines.delay

/**
 * Full-screen call UI above the whole app: incoming (answer / decline), calling, connecting,
 * in the call (timer, mute, speaker, hang up) and a short "why it ended" note. Shown whenever
 * the session's [com.linkwell.core.calls.CallEngine] is not idle.
 */
@Composable
fun CallOverlay() {
  val context = LocalContext.current
  val session = context.app.container.session.collectAsStateWithLifecycle().value ?: return
  val controller = context.app.calls
  val state by session.calls.state.collectAsStateWithLifecycle()
  val muted by session.calls.muted.collectAsStateWithLifecycle()
  val speaker by controller.speaker.collectAsStateWithLifecycle()
  val s = state
  if (s is CallState.Idle) return

  val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    if (granted) session.calls.accept() else {
      Toast.makeText(context, "LinkWell needs the microphone for calls.", Toast.LENGTH_LONG).show()
      session.calls.decline()
    }
  }
  fun answer() {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) session.calls.accept()
    else askMic.launch(Manifest.permission.RECORD_AUDIO)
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
    is CallState.Incoming -> "LinkWell voice call"
    is CallState.Outgoing -> "Calling…"
    is CallState.Connecting -> "Connecting…"
    is CallState.Connected -> "" // timer below
    is CallState.Ended -> endText(s.why, name)
    CallState.Idle -> ""
  }

  Box(
    Modifier.fillMaxSize().testTag("call-overlay")
      .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, Color(0xFF17142E))))
      // The overlay covers the app: swallow touches that miss a button.
      .clickable(enabled = true, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {},
  ) {
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
      Spacer(Modifier.height(72.dp))
      com.linkwell.app.ui.components.PeerAvatar(null, null, name.ifBlank { "?" }, 112.dp)
      Spacer(Modifier.height(20.dp))
      Text(name, style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center)
      Spacer(Modifier.height(6.dp))
      if (s is CallState.Connected) Timer(s.sinceMs) else Text(status, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
      Box(Modifier.weight(1f))
      when (s) {
        is CallState.Incoming -> Row(Modifier.fillMaxWidth().padding(bottom = 32.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
          RoundAction(LwIcons.CallEnd, "Decline", Color(0xFFE5484D), "call-decline") { session.calls.decline() }
          RoundAction(LwIcons.Call, "Answer", Color(0xFF2FBF71), "call-accept") { answer() }
        }
        is CallState.Ended -> Unit
        else -> Row(Modifier.fillMaxWidth().padding(bottom = 32.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
          RoundAction(if (muted) LwIcons.MicOff else LwIcons.Mic, if (muted) "Unmute" else "Mute", if (muted) Color.White else Color.White.copy(alpha = 0.18f), "call-mute", dark = muted) { session.calls.setMuted(!muted) }
          RoundAction(LwIcons.CallEnd, "End", Color(0xFFE5484D), "call-end") { session.calls.hangUp() }
          RoundAction(LwIcons.VolumeUp, "Speaker", if (speaker) Color.White else Color.White.copy(alpha = 0.18f), "call-speaker", dark = speaker) { controller.setSpeaker(!speaker) }
        }
      }
    }
  }
}

@Composable
private fun Timer(sinceMs: Long) {
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(sinceMs) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
  val secs = ((now - sinceMs) / 1000).coerceAtLeast(0)
  Text("%d:%02d".format(secs / 60, secs % 60), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.testTag("call-timer"))
}

@Composable
private fun RoundAction(icon: Painter, label: String, fill: Color, tag: String, dark: Boolean = false, onClick: () -> Unit) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(68.dp).clip(CircleShape).background(fill).clickable(onClick = onClick).testTag(tag), contentAlignment = Alignment.Center) {
      Icon(icon, label, Modifier.size(30.dp), tint = if (dark) Color(0xFF17142E) else Color.White)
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
