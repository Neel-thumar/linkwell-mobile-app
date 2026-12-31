package com.linkwell.core.calls

import com.linkwell.core.chat.CallLine
import com.linkwell.core.chat.CallResult
import com.linkwell.core.hub.CallApi
import com.linkwell.core.hub.CallPeerDto
import com.linkwell.core.hub.CallSignalDto
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.IncomingCallDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

/** What the call screens show. */
sealed interface CallState {
  data object Idle : CallState
  /** I called; the other phone is ringing. */
  data class Outgoing(val chatId: String, val peerName: String, val video: Boolean = false) : CallState
  /** A call is ringing here; answer with [CallEngine.accept] or [CallEngine.decline]. */
  data class Incoming(val call: IncomingCallDto, val peerName: String = call.from.name) : CallState
  /** Answered; the phones are finding each other. */
  data class Connecting(val chatId: String, val peerName: String, val video: Boolean = false) : CallState
  data class Connected(val chatId: String, val peerName: String, val sinceMs: Long, val video: Boolean = false) : CallState
  /** Shown for a moment after a call ends, with the reason. */
  data class Ended(val chatId: String, val peerName: String, val why: CallEnd, val video: Boolean = false) : CallState
}

enum class CallEnd {
  /** Not shown: I hung up or declined. */
  NONE,
  /** The other person said no. */
  DECLINED,
  /** Nobody answered in time. */
  MISSED,
  /** The other person hung up. */
  HUNG_UP,
  /** The other phone is not reachable (app closed or offline). */
  OFFLINE,
  /** One of the phones is already in a call. */
  BUSY,
  /** The chat cannot take calls (not two people, calls off, read-only). */
  UNAVAILABLE,
  /** The phones could not connect (no TURN: strict networks fail). */
  FAILED,
  /** Audio was flowing, then the connection broke. */
  CONNECTION_LOST,
  /** Hub or network trouble. */
  ERROR,
}

/** The audio connection to the other phone. The app implements it with WebRTC; strings are opaque set-up data that only another [PeerLink] reads. */
interface PeerLink {
  suspend fun createOffer(): String
  /** Takes the caller's [offer], returns my answer. */
  suspend fun acceptOffer(offer: String): String
  suspend fun applyAnswer(answer: String)
  suspend fun addRemoteIce(candidate: String)
  fun setMuted(muted: Boolean)
  /** Video calls: camera on/off (the link tells the other side, so it shows the avatar instead of a frozen frame). */
  fun setCameraOn(on: Boolean) {}
  /** Video calls: front ↔ back camera. */
  fun switchCamera() {}
  /** Tells the other side over the audio connection itself (the hub is not used after set-up). */
  fun sendHangup()
  fun close()
}

/** Callbacks from a [PeerLink]; safe to call from any thread. */
interface PeerEvents {
  fun onLocalIce(candidate: String)
  /** Audio is flowing. */
  fun onConnected()
  /** Could not connect, or the connection broke for good. */
  fun onFailed()
  fun onRemoteHangup()
  /** Video calls: the other side turned its camera on or off. */
  fun onRemoteCamera(on: Boolean) {}
}

fun interface PeerLinkFactory {
  /** [video]: receive video; audio-only otherwise. [camera]: send mine too; false towards a computer, then the camera is never opened. */
  fun create(stunServers: List<String>, video: Boolean, camera: Boolean, events: PeerEvents): PeerLink
}

/**
 * One voice call at a time. The hub only passes the set-up (offer, answer, ICE) over
 * HTTP long-polls; once both phones hear audio the polling stops and hang-up goes over
 * the audio connection. Everything for a call is handled one event at a time in one coroutine.
 * A ringing call can be reported twice, by the hub connection and by a push: everything goes by the call's id.
 */
class CallEngine(
  private val api: CallApi,
  private val links: PeerLinkFactory,
  private val stunServers: () -> List<String>,
  /** How long set-up may take before it counts as failed (hub `setupSeconds`). */
  private val setupMs: () -> Long,
  private val scope: CoroutineScope,
  private val now: () -> Long = System::currentTimeMillis,
  private val endedShownMs: Long = 2_500,
  /** Once per call that rang here or that I started: how it went, for the line in the chat. */
  private val onFinished: (chatId: String, line: CallLine) -> Unit = { _, _ -> },
  /** The other device is a computer: it shows its screen and gets my voice only, never my camera. Asked before each connection. */
  private val isComputer: suspend (chatId: String, peer: CallPeerDto) -> Boolean = { _, _ -> false },
) {
  private val _state = MutableStateFlow<CallState>(CallState.Idle)
  val state: StateFlow<CallState> = _state.asStateFlow()

  private val _muted = MutableStateFlow(false)
  val muted: StateFlow<Boolean> = _muted.asStateFlow()

  private val _cameraOn = MutableStateFlow(true)
  /** Video calls: my camera is sending. */
  val cameraOn: StateFlow<Boolean> = _cameraOn.asStateFlow()
  private val _remoteCameraOn = MutableStateFlow(true)
  /** Video calls: the other side's camera is sending. */
  val remoteCameraOn: StateFlow<Boolean> = _remoteCameraOn.asStateFlow()

  private val _computer = MutableStateFlow<Boolean?>(null)
  /** The device of this call is a computer; null until the hub has said which device it is. */
  val computer: StateFlow<Boolean?> = _computer.asStateFlow()

  private sealed interface Ev {
    data class LocalIce(val c: String) : Ev
    data class Signal(val s: CallSignalDto) : Ev
    data object Accepted : Ev
    data object LinkConnected : Ev
    data object LinkFailed : Ev
    data object RemoteHangup : Ev
    data object UserHangup : Ev
    data class HubEnded(val reason: String?) : Ev
    data object PollFailed : Ev
    data object TimedOut : Ev
  }

  private inner class Active(val chatId: String, val peerName: String, val outgoing: Boolean, val video: Boolean) : PeerEvents {
    @Volatile var callId: String? = null
    @Volatile var link: PeerLink? = null
    val events = Channel<Ev>(Channel.UNLIMITED)
    var job: Job? = null
    var pollJob: Job? = null
    var connected = false
    var connectedAt = 0L
    var finished = false
    override fun onLocalIce(candidate: String) { events.trySend(Ev.LocalIce(candidate)) }
    override fun onConnected() { events.trySend(Ev.LinkConnected) }
    override fun onFailed() { events.trySend(Ev.LinkFailed) }
    override fun onRemoteHangup() { events.trySend(Ev.RemoteHangup) }
    override fun onRemoteCamera(on: Boolean) { if (active === this) _remoteCameraOn.value = on }
  }

  private var active: Active? = null
  private var watchJob: Job? = null
  /** Calls already answered, declined or ended here: a late changes answer must not ring them again. */
  private val handled = ArrayDeque<String>()
  /** The hub connection itself reported the ringing call, so its silence means that the ring stopped. */
  private var seenOnHub = false

  private val _missed = MutableSharedFlow<IncomingCallDto>(extraBufferCapacity = 8)
  /** Calls that rang here and stopped without an answer. */
  val missedCalls: SharedFlow<IncomingCallDto> = _missed.asSharedFlow()

  // ---- outgoing ----

  /** Rings the other person of the two-person chat [chatId]; [video] needs hub feature `video-calls`. */
  @Synchronized
  fun start(chatId: String, peerName: String, video: Boolean = false) {
    if (_state.value !is CallState.Idle && _state.value !is CallState.Ended) return
    val a = Active(chatId, peerName, outgoing = true, video = video)
    active = a
    resetMedia()
    _state.value = CallState.Outgoing(chatId, peerName, video)
    a.job = scope.launch {
      try {
        val view = try {
          api.startCall(chatId, video)
        } catch (e: HubException.Conflict) {
          return@launch finish(a, conflictReason(e.message))
        } catch (e: HubException.Forbidden) {
          return@launch finish(a, CallEnd.UNAVAILABLE)
        }
        a.callId = view.id
        remember(view.id)
        val link = connect(a, view.peer)
        api.sendCallSignal(view.id, "offer", link.createOffer())
        session(a)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        finish(a, CallEnd.ERROR)
      }
    }
  }

  private fun conflictReason(message: String?): CallEnd = when {
    message?.contains("offline", ignoreCase = true) == true -> CallEnd.OFFLINE
    message?.contains("busy", ignoreCase = true) == true -> CallEnd.BUSY
    else -> CallEnd.UNAVAILABLE
  }

  // ---- incoming ----

  /**
   * Feed with the changes answer's `incomingCall` (null when none is ringing). [name]: what this phone calls the
   * chat; without one the caller's own name is shown. [pushed]: a push said so, not the hub connection. Such a call
   * may be over already (pushes can be late), so it is checked at once.
   */
  @Synchronized
  fun onIncoming(call: IncomingCallDto?, name: String? = null, pushed: Boolean = false) {
    val s = _state.value
    if (call == null) {
      // The ring stopped (caller hung up, answered elsewhere, timed out).
      // A connection that has not mentioned this call yet knows nothing about it (it starts out silent).
      if (s is CallState.Incoming && seenOnHub) { watchJob?.cancel(); _state.value = CallState.Idle; missed(s.call) }
      return
    }
    if (s is CallState.Incoming && s.call.id == call.id) { if (!pushed) seenOnHub = true; return }
    if (call.id in handled) return
    if (s !is CallState.Idle && s !is CallState.Ended) return
    remember(call.id)
    seenOnHub = !pushed
    _computer.value = null
    _state.value = CallState.Incoming(call, name ?: call.from.name)
    watchJob?.cancel()
    // The changes answer is not the only way to learn the ring stopped: ask the call itself now and then.
    watchJob = scope.launch {
      val giveUpAt = now() + (call.expiresInSeconds + 3) * 1000L
      var first = pushed
      while (isActive && now() < giveUpAt) {
        if (!first) delay(2_000)
        first = false
        val still = try { api.call(call.id).status == "ringing" } catch (e: CancellationException) { throw e } catch (e: HubException.NotFound) { false } catch (e: Exception) { true }
        if (!still) break
      }
      synchronized(this@CallEngine) {
        val cur = _state.value
        if (cur is CallState.Incoming && cur.call.id == call.id) { _state.value = CallState.Idle; missed(cur.call) }
      }
    }
  }

  /** A push says that the call [id] no longer rings. It may even come before the push that reports the call. */
  @Synchronized
  fun onRingEnded(id: String) {
    val s = _state.value
    if (s is CallState.Incoming && s.call.id == id) { watchJob?.cancel(); _state.value = CallState.Idle; missed(s.call) }
    if (id !in handled) remember(id)
  }

  private fun missed(call: IncomingCallDto) {
    onFinished(call.channelId, CallLine(outgoing = false, video = call.video, result = CallResult.MISSED))
    _missed.tryEmit(call)
  }

  /** Answers the ringing call. */
  @Synchronized
  fun accept() {
    val s = _state.value as? CallState.Incoming ?: return
    watchJob?.cancel()
    val a = Active(s.call.channelId, s.peerName, outgoing = false, video = s.call.video)
    a.callId = s.call.id
    active = a
    resetMedia()
    _state.value = CallState.Connecting(a.chatId, a.peerName, a.video)
    a.job = scope.launch {
      try {
        try {
          api.acceptCall(s.call.id)
        } catch (e: HubException.Conflict) {
          return@launch finish(a, CallEnd.MISSED)
        } catch (e: HubException.NotFound) {
          return@launch finish(a, CallEnd.MISSED)
        }
        connect(a, s.call.from)
        session(a)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        finish(a, CallEnd.ERROR)
      }
    }
  }

  /** Says no to the ringing call. */
  @Synchronized
  fun decline() {
    val s = _state.value as? CallState.Incoming ?: return
    watchJob?.cancel()
    _state.value = CallState.Idle
    onFinished(s.call.channelId, CallLine(outgoing = false, video = s.call.video, result = CallResult.DECLINED))
    scope.launch { runCatching { api.endCall(s.call.id) } }
  }

  // ---- during a call ----

  /** Ends the call from my side (cancel while ringing, hang up while talking). */
  @Synchronized
  fun hangUp() {
    val a = active
    if (a != null && !a.finished) a.events.trySend(Ev.UserHangup) else if (_state.value is CallState.Incoming) decline()
  }

  fun setMuted(muted: Boolean) {
    _muted.value = muted
    active?.link?.setMuted(muted)
  }

  /** Video calls: camera on/off (also used to pause the camera while the app is in the background). */
  fun setCameraOn(on: Boolean) {
    _cameraOn.value = on
    active?.link?.setCameraOn(on)
  }

  fun switchCamera() { active?.link?.switchCamera() }

  private suspend fun connect(a: Active, peer: CallPeerDto): PeerLink {
    val computer = isComputer(a.chatId, peer)
    if (active === a) { _computer.value = computer; if (computer) _cameraOn.value = false }
    return links.create(stunServers(), a.video, camera = a.video && !computer, a).also { a.link = it; applyMedia(it) }
  }

  /** A link made after the user already muted or turned the camera off (or had no camera permission) starts that way. */
  private fun applyMedia(link: PeerLink) {
    if (_muted.value) link.setMuted(true)
    if (!_cameraOn.value) link.setCameraOn(false)
  }

  private fun resetMedia() {
    _muted.value = false
    _cameraOn.value = true
    _remoteCameraOn.value = true
    _computer.value = null
  }

  // ---- the call's one loop ----

  private suspend fun session(a: Active) = coroutineScope {
    val id = a.callId!!
    a.pollJob = launch { pollSignals(a, id) }
    val timeout = launch { delay(setupMs()); a.events.send(Ev.TimedOut) }
    for (ev in a.events) {
      if (a.finished) break
      val link = a.link!!
      when (ev) {
        is Ev.LocalIce -> launch { runCatching { api.sendCallSignal(id, "ice", ev.c) } }
        is Ev.Signal -> try {
          when (ev.s.type) {
            "offer" -> if (!a.outgoing) api.sendCallSignal(id, "answer", link.acceptOffer(ev.s.data))
            "answer" -> if (a.outgoing) link.applyAnswer(ev.s.data)
            "ice" -> link.addRemoteIce(ev.s.data)
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          finish(a, CallEnd.FAILED)
        }
        Ev.Accepted -> if (_state.value is CallState.Outgoing && active === a) _state.value = CallState.Connecting(a.chatId, a.peerName, a.video)
        Ev.LinkConnected -> if (!a.connected) {
          a.connected = true
          a.connectedAt = now()
          timeout.cancel()
          a.pollJob?.cancel() // set-up is over: nothing stays open on the hub
          if (active === a) _state.value = CallState.Connected(a.chatId, a.peerName, now(), a.video)
          launch { runCatching { api.callConnected(id) } }
        }
        Ev.LinkFailed -> finish(a, if (a.connected) CallEnd.CONNECTION_LOST else CallEnd.FAILED)
        Ev.RemoteHangup -> finish(a, CallEnd.HUNG_UP)
        Ev.UserHangup -> {
          if (!a.connected) runCatching { api.endCall(id) }
          link.sendHangup()
          finish(a, CallEnd.NONE)
        }
        is Ev.HubEnded -> when (ev.reason) {
          "declined" -> finish(a, CallEnd.DECLINED)
          "missed" -> finish(a, if (a.outgoing) CallEnd.MISSED else CallEnd.NONE)
          "timeout" -> finish(a, CallEnd.FAILED)
          "connected" -> Unit // both sides are connected: the hub just forgot the call
          else -> if (!a.connected) finish(a, CallEnd.HUNG_UP)
        }
        Ev.PollFailed -> if (!a.connected) finish(a, CallEnd.ERROR)
        Ev.TimedOut -> if (!a.connected) finish(a, CallEnd.FAILED)
      }
    }
  }

  private suspend fun pollSignals(a: Active, id: String) {
    var after = 0
    var accepted = false
    var failures = 0
    while (currentCoroutineContext().isActive && !a.finished) {
      try {
        val r = api.callSignals(id, after, 25)
        failures = 0
        after = r.cursor
        if (r.call.status == "accepted" && !accepted) { accepted = true; a.events.send(Ev.Accepted) }
        for (s in r.signals) a.events.send(Ev.Signal(s))
        if (r.call.status == "ended") {
          // Signals that came with the end (the answer, then a hang-up) were queued first.
          a.events.send(Ev.HubEnded(r.call.reason))
          if (r.call.reason != "connected") return
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: HubException.NotFound) {
        a.events.send(Ev.PollFailed); return
      } catch (e: HubException.Forbidden) {
        a.events.send(Ev.PollFailed); return
      } catch (e: Exception) {
        // Network blip or sleeping hub: retry until the set-up deadline ends the call.
        failures++
        delay(1_000L * minOf(failures, 5))
      }
    }
  }

  private fun finish(a: Active, why: CallEnd) {
    synchronized(this) {
      if (a.finished) return
      a.finished = true
      a.pollJob?.cancel()
      // Set-up failed on my side: tell the hub, so the other phone stops waiting at once (not after the set-up time).
      val id = a.callId
      if (!a.connected && id != null && (why == CallEnd.FAILED || why == CallEnd.ERROR)) scope.launch { runCatching { api.endCall(id) } }
      runCatching { a.link?.close() }
      a.events.close()
      onFinished(a.chatId, CallLine(a.outgoing, a.video, resultOf(a, why), if (a.connected) (now() - a.connectedAt).coerceAtLeast(0) / 1000 else 0))
      if (active === a) {
        active = null
        _state.value = if (why == CallEnd.NONE) CallState.Idle else CallState.Ended(a.chatId, a.peerName, why, a.video)
        if (why != CallEnd.NONE) {
          val shown = _state.value
          scope.launch {
            delay(endedShownMs)
            synchronized(this@CallEngine) { if (_state.value === shown) _state.value = CallState.Idle }
          }
        }
      }
      a.job?.cancel()
    }
  }

  private fun resultOf(a: Active, why: CallEnd): CallResult = when {
    a.connected -> CallResult.ANSWERED
    !a.outgoing -> if (why == CallEnd.MISSED) CallResult.MISSED else CallResult.FAILED
    why == CallEnd.NONE -> CallResult.CANCELLED
    why == CallEnd.MISSED -> CallResult.NO_ANSWER
    why == CallEnd.DECLINED -> CallResult.DECLINED
    why == CallEnd.OFFLINE -> CallResult.OFFLINE
    why == CallEnd.BUSY -> CallResult.BUSY
    else -> CallResult.FAILED
  }

  private fun remember(id: String) {
    handled.addLast(id)
    while (handled.size > 20) handled.removeFirst()
  }
}
