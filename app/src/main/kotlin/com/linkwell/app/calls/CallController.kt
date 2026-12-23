package com.linkwell.app.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.linkwell.app.AppContainer
import com.linkwell.core.calls.CallState
import com.linkwell.core.chat.Chat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What an incoming call is called here: my own name for its chat, else the chat's title, as on its page and in
 * outgoing calls. Null (use the caller's name) when the chat is unknown or does not know its other person yet.
 */
internal fun callerName(chat: Chat?, customName: String?, me: String): String? =
  customName?.ifBlank { null } ?: chat?.title?.takeIf { it.isNotBlank() && !(chat.direct && it == me) }

/**
 * Connects the signed-in session's [com.linkwell.core.calls.CallEngine] to the phone: feeds it
 * the hub's ringing calls, rings (ringtone, vibration, ringback), switches the audio into
 * call mode, and runs [CallService] while a call is on. The call screens live in ui/calls.
 */
class CallController(private val context: Context, private val container: AppContainer) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val audio = context.getSystemService(AudioManager::class.java)
  private var ringtone: Ringtone? = null
  private var ringback: ToneGenerator? = null
  private var focus: AudioFocusRequest? = null
  private var inCallAudio = false

  private val _speaker = MutableStateFlow(false)
  val speaker: StateFlow<Boolean> = _speaker.asStateFlow()

  /** The session as last seen here, so the callbacks below never wait for it. */
  private var session: com.linkwell.app.Session? = null

  /** True while the camera is off only because the app left the screen (turned back on when it returns). */
  private var cameraPausedByBackground = false

  fun install() {
    // Video calls: the camera pauses while LinkWell is not on screen (no camera foreground service needed).
    androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
      override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
        val calls = session?.calls ?: return
        if (isVideo(calls.state.value) && calls.cameraOn.value) { calls.setCameraOn(false); cameraPausedByBackground = true }
      }
      override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
        val calls = session?.calls ?: return
        if (cameraPausedByBackground) { cameraPausedByBackground = false; if (isVideo(calls.state.value)) calls.setCameraOn(true) }
      }
    })
    scope.launch {
      // The first read waits for the identity to load: not on the main thread.
      val sessions = withContext(Dispatchers.IO) { container.session }
      sessions.collectLatest { s ->
        session = s
        if (s == null) { settle(CallState.Idle); return@collectLatest }
        coroutineScope {
          launch { s.engine.incomingCall.collect { s.calls.onIncoming(it, it?.let { call -> chatName(s, call.channelId) }) } }
          launch { s.calls.state.collect { settle(it) } }
        }
      }
    }
  }

  private suspend fun chatName(s: com.linkwell.app.Session, chatId: String): String? =
    runCatching { callerName(container.store.chat(chatId), container.db.chats().prefs(chatId)?.customName, s.identity.username) }.getOrNull()

  fun setSpeaker(on: Boolean) {
    _speaker.value = on
    @Suppress("DEPRECATION")
    audio.isSpeakerphoneOn = on
  }

  private var lastKind: Class<*>? = null

  private fun settle(state: CallState) {
    if (state::class.java == lastKind) return
    lastKind = state::class.java
    if (state is CallState.Incoming) startRinging() else stopRinging()
    if (state is CallState.Outgoing) startRingback() else stopRingback()
    when (state) {
      is CallState.Outgoing, is CallState.Connecting, is CallState.Connected -> {
        if (!inCallAudio) { enterCallAudio(); if (isVideo(state)) setSpeaker(true) } // video calls are held away from the ear
        CallService.start(context, peerName(state))
      }
      else -> { cameraPausedByBackground = false; if (inCallAudio) { leaveCallAudio(); CallService.stop(context) } }
    }
  }

  private fun isVideo(s: CallState) = when (s) {
    is CallState.Outgoing -> s.video
    is CallState.Connecting -> s.video
    is CallState.Connected -> s.video
    is CallState.Incoming -> s.call.video
    else -> false
  }

  private fun peerName(s: CallState) = when (s) {
    is CallState.Outgoing -> s.peerName
    is CallState.Connecting -> s.peerName
    is CallState.Connected -> s.peerName
    else -> ""
  }

  private fun enterCallAudio() {
    inCallAudio = true
    audio.mode = AudioManager.MODE_IN_COMMUNICATION
    val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
      .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
      .build()
    focus = req
    audio.requestAudioFocus(req)
    setSpeaker(false)
  }

  private fun leaveCallAudio() {
    inCallAudio = false
    setSpeaker(false)
    focus?.let { audio.abandonAudioFocusRequest(it) }
    focus = null
    audio.mode = AudioManager.MODE_NORMAL
  }

  private fun startRinging() {
    runCatching {
      val r = RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
      if (Build.VERSION.SDK_INT >= 28) r.isLooping = true
      r.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
      r.play()
      ringtone = r
    }
    vibrator()?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 900), 0))
  }

  private fun stopRinging() {
    runCatching { ringtone?.stop() }
    ringtone = null
    vibrator()?.cancel()
  }

  private fun startRingback() {
    ringback = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 60).also { it.startTone(ToneGenerator.TONE_SUP_RINGTONE) } }.getOrNull()
  }

  private fun stopRingback() {
    runCatching { ringback?.stopTone(); ringback?.release() }
    ringback = null
  }

  private fun vibrator(): Vibrator? =
    if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
}
