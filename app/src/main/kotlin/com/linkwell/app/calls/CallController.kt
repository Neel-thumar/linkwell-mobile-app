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
import com.linkwell.app.AppScreen
import com.linkwell.app.push.PushEvent
import com.linkwell.app.push.ringMs
import com.linkwell.core.calls.CallState
import com.linkwell.core.chat.CallLine
import com.linkwell.core.chat.CallResult
import com.linkwell.core.chat.Chat
import com.linkwell.core.hub.CallPeerDto
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.IncomingCallDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What an incoming call is called here: my own name for its chat, else the chat's title, as on its page and in
 * outgoing calls. Null (use the caller's name) when the chat is unknown or does not know its other person yet.
 */
internal fun callerName(chat: Chat?, customName: String?, me: String): String? =
  customName?.ifBlank { null } ?: chat?.title?.takeIf { it.isNotBlank() && !(chat.direct && it == me) }

/** Who makes the noise for an incoming call. */
internal enum class Ringer { None, App, Notification }

/**
 * Exactly one of them. A closed app may not play sound (Android 17 mutes it), so the notification rings then; on screen the app
 * does it itself, as before pushes. [CallActivity] is not "the app on screen": it belongs to the notification.
 */
internal fun ringerFor(state: CallState, appVisible: Boolean): Ringer =
  if (state !is CallState.Incoming) Ringer.None else if (appVisible) Ringer.App else Ringer.Notification

/** What a stranger who sees the phone may read. The same rule as for the names on the app icon (HomeModel.shortcuts). */
internal fun shownCaller(name: String, appLock: Boolean, hidden: Boolean): String = if (appLock || hidden || name.isBlank()) SOMEONE else name

internal const val SOMEONE = "Someone"

/**
 * Connects the signed-in session's [com.linkwell.core.calls.CallEngine] to the phone: feeds it
 * the hub's ringing calls, rings (ringtone, vibration, ringback), switches the audio into
 * call mode, and runs [CallService] while a call is on. The call screens live in ui/calls.
 */
class CallController(private val context: Context, private val container: AppContainer, private val screen: AppScreen) {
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
        if (s == null) { settle(CallState.Idle); ring(CallState.Idle, false); return@collectLatest }
        coroutineScope {
          launch { s.engine.incomingCall.collect { s.calls.onIncoming(it, it?.let { call -> chatName(s, call.channelId) }) } }
          launch { s.calls.state.collect { settle(it) } }
          launch { combine(s.calls.state, screen.visible, ::Pair).collect { (state, visible) -> ring(state, visible) } }
          launch { s.calls.missedCalls.collect { if (!screen.visible.value) missed(it.channelId) } }
        }
      }
    }
  }

  private suspend fun chatName(s: com.linkwell.app.Session, chatId: String): String? =
    runCatching { callerName(container.store.chat(chatId), container.db.chats().prefs(chatId)?.customName, s.identity.username) }.getOrNull()

  /** Shows that a call was missed while the app was closed; set by LinkWellApp. */
  var missed: (chatId: String) -> Unit = {}

  /** The call is on [CallActivity], so its notification leads back there and not into the app. */
  var ownPage = false

  /** The incoming call that is being rung, and by whom. */
  private val ringing = MutableStateFlow<Pair<String, Ringer>?>(null)

  private fun ring(state: CallState, visible: Boolean) {
    val by = ringerFor(state, visible)
    val now = (state as? CallState.Incoming)?.let { it.call.id to by }
    if (now == ringing.value) return
    if (by != Ringer.App) stopRinging()
    if (by != Ringer.Notification) RingNotification.cancel(context)
    if (state is CallState.Incoming) {
      rung.note(state.call.id, state.call.channelId, state.call.video)
      if (by == Ringer.App) startRinging()
      else RingNotification.show(context, state.call, shownCaller(state.peerName, container.prefs.appLock.value, container.prefs.secureScreen.value))
    }
    // Only what this process rang: a new one starts idle and must keep what the last one left.
    else ringing.value?.let { rung.clear(it.first) }
    ringing.value = now
  }

  private val rung = RungCall(context.getSharedPreferences("ringing", Context.MODE_PRIVATE))

  /**
   * A push reports a call. The hub connection may report the same one; the engine goes by its id. Returns when the phone rings
   * (or will not), because the process of a closed app may end soon after.
   */
  suspend fun pushed(e: PushEvent.Call) {
    val s = withContext(Dispatchers.IO) { container.session.value } ?: return
    val longest = (s.caps.callPushedRingSeconds ?: s.caps.callRingSeconds) * 1000L
    var name = chatName(s, e.chatId)
    var left = ringMs(e.expiresAt, System.currentTimeMillis(), longest)
    var unknown = false
    if (left == null || name == null) {
      // Over by this phone's clock, which may be wrong, or from a chat that is new here: only the hub knows.
      val call = withTimeoutOrNull(ASK_MS) {
        try { s.hub.call(e.callId) } catch (_: HubException.NotFound) { unknown = true; null } catch (_: HubException) { null }
      }
      // Not a call of the person signed in here, or long over.
      if (unknown || (left == null && call?.status != "ringing")) return
      name = name ?: call?.peer?.name
      left = left ?: longest
    }
    s.calls.onIncoming(IncomingCallDto(e.callId, e.chatId, CallPeerDto(e.from, name ?: SOMEONE), ((left + 999) / 1000).toInt(), if (e.video) "video" else "audio"), name ?: SOMEONE, pushed = true)
    withTimeoutOrNull(RING_START_MS) {
      combine(ringing, s.calls.state) { r, state -> r?.first == e.callId || (state as? CallState.Incoming)?.call?.id != e.callId }.first { it }
    }
  }

  suspend fun pushedEnd(callId: String) {
    RingNotification.cancel(context, callId)
    val s = withContext(Dispatchers.IO) { container.session.value } ?: return
    val here = ringing.value?.first == callId
    s.calls.onRingEnded(callId)
    // Android ended the process that rang; its notification went on alone. Nobody else would tell of the missed call.
    if (!here) rung.take(callId)?.let { (chatId, video) ->
      runCatching { s.engine.addCallLine(chatId, CallLine(outgoing = false, video = video, result = CallResult.MISSED)) }
      missed(chatId)
    }
  }

  /** "Decline" on the notification. The process may be a new one that knows nothing of the call. */
  suspend fun declineFromNotification(callId: String) {
    RingNotification.cancel(context, callId)
    rung.clear(callId)
    val s = withContext(Dispatchers.IO) { container.session.value } ?: return
    if ((s.calls.state.value as? CallState.Incoming)?.call?.id == callId) s.calls.decline()
    // Waited for here, also after decline(), which does it in the background: the process may be stopped right after this. Twice is harmless.
    runCatching { s.hub.endCall(callId) }
  }

  fun setSpeaker(on: Boolean) {
    _speaker.value = on
    @Suppress("DEPRECATION")
    audio.isSpeakerphoneOn = on
  }

  private companion object {
    const val ASK_MS = 3_000L
    const val RING_START_MS = 4_000L
  }

  private var lastKind: Class<*>? = null

  private fun settle(state: CallState) {
    if (state::class.java == lastKind) return
    lastKind = state::class.java
    if (state is CallState.Outgoing) startRingback() else stopRingback()
    when (state) {
      is CallState.Outgoing, is CallState.Connecting, is CallState.Connected -> {
        if (!inCallAudio) { enterCallAudio(); if (isVideo(state)) setSpeaker(true) } // video calls are held away from the ear
        CallService.start(context, shownCaller(peerName(state), container.prefs.appLock.value, container.prefs.secureScreen.value), ownPage)
      }
      else -> { cameraPausedByBackground = false; if (state is CallState.Idle) ownPage = false; if (inCallAudio) { leaveCallAudio(); CallService.stop(context) } }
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
