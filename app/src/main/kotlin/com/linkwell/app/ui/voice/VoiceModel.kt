package com.linkwell.app.ui.voice

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linkwell.app.LinkWellApp
import com.linkwell.app.Session
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.voice.Ear
import com.linkwell.app.voice.EarProblem
import com.linkwell.app.voice.Hearing
import com.linkwell.app.voice.Times
import com.linkwell.app.voice.TinyAsr
import com.linkwell.app.voice.Turns
import com.linkwell.core.chat.ChatMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class VoicePhase { Idle, Listening, Sending, Thinking, Speaking }

/** [heard]: my words, [answer]: what is or was read aloud. [note]: one sentence about what went wrong or what to do. */
data class VoiceView(
  val phase: VoicePhase = VoicePhase.Idle, val heard: String = "", val answer: String = "", val note: String? = null,
  val times: Times = Times(), val slow: Boolean = false, val inChat: Boolean = false, val needsMic: Boolean = false,
  /** The circle is held down: letting go sends. */
  val held: Boolean = false,
)

/**
 * One spoken conversation: listen, send, wait, read aloud (spec: _context/voice-mode.md). It only ever sends text:
 * buttons on cards stay in the chat, so nothing risky can be confirmed by a misheard word. Main thread.
 */
class VoiceModel(private val app: LinkWellApp, private val session: Session, private val chatId: String) : ViewModel() {
  private val container = app.container
  private val prefs = container.prefs
  private val out = container.voiceOut
  private val dao = container.db.chats()
  private val ear = Ear(app)
  /** TinyASR listens instead of Android. */
  private val own get() = prefs.hearing.value.let { it != Hearing.Phone && TinyAsr.there && container.earFiles.ready(it) }
  private val turns = Turns()
  private val waiting = ArrayDeque<String>()
  private var here: Job? = null
  private var speaking: Job? = null
  private var again: Job? = null
  private var patience: Job? = null
  /** What was said before a pause while the circle is held; Android ends its recognition at every pause. */
  private var earlier = ""
  /** The circle was let go: the time counts from there. */
  private var released = false
  /** I asked something that has no answer yet. */
  private var asked = false

  private val _view = MutableStateFlow(VoiceView())
  val view: StateFlow<VoiceView> = _view.asStateFlow()
  private val _hearing = MutableStateFlow(0f)
  /** Loudness of my voice, 0..1. */
  val hearing: StateFlow<Float> = _hearing.asStateFlow()
  /** Loudness of the answer, 0..1. */
  val sounding: StateFlow<Float> = out.level
  private val phase get() = _view.value.phase
  private fun now() = SystemClock.elapsedRealtime()

  /** The page is on screen. */
  fun arrive() {
    here?.cancel()
    here = viewModelScope.launch {
      withContext(Dispatchers.IO) { container.enterChat(chatId) }
      if (own) container.ownEar.warmUp(prefs.hearing.value)
      launch(Dispatchers.Default) { out.warmUp() }
      if (!asked) {
        // What was written before voice mode opened is not read out, also when it is only fetched now.
        val sync = AppScope.async { runCatching { session.engine.sync(chatId) } }
        withTimeoutOrNull(4_000) { sync.await() }
        val newest = withContext(Dispatchers.IO) { dao.newest(chatId)?.cursor } ?: 0
        // Meanwhile something may have been asked: then the answer counts from there.
        if (!asked) turns.startAfter(newest)
      }
      follow()
    }
  }

  private suspend fun follow() {
    // Null only when I asked before the chat was known; send() sets it.
    while (turns.after == null) delay(50)
    dao.messagesFrom(chatId, turns.after!! + 1).collectLatest { rows ->
      val list = withContext(Dispatchers.Default) { rows.map { it.toModel() } }
      answers(turns.news(list))
      AppScope.launch { runCatching { session.engine.markRead(chatId) } }
    }
  }

  /** The page left the screen: silent at once. An answer that is still missing is read when the person returns. */
  fun leave() {
    here?.cancel(); again?.cancel()
    cancelEar(); hush()
    if (phase == VoicePhase.Listening || phase == VoicePhase.Speaking) _view.update { it.copy(held = false, phase = VoicePhase.Idle) }
    container.leaveChat(chatId)
  }

  override fun onCleared() {
    patience?.cancel(); cancelEar()
    container.ownEar.rest()
    AppScope.launch { out.rest() }
  }

  private fun hush() { waiting.clear(); speaking?.cancel(); speaking = null }

  /** The big circle. */
  fun tap() = when (phase) {
    VoicePhase.Listening -> stopEar()
    VoicePhase.Sending -> Unit
    else -> listen()
  }

  /** Stops listening or speaking, and does not go on by itself. */
  fun stop() {
    again?.cancel(); cancelEar(); hush()
    _hearing.value = 0f
    _view.update { it.copy(held = false, phase = if (asked && phase == VoicePhase.Listening) VoicePhase.Thinking else VoicePhase.Idle, note = null) }
  }

  fun micRefused() = _view.update { it.copy(phase = VoicePhase.Idle, note = EarProblem.Permission.words, needsMic = true) }

  /** The finger stays on the circle: a pause does not end the sentence, only [letGo] does. */
  fun hold() { if (phase == VoicePhase.Listening) _view.update { it.copy(held = true) } }

  fun letGo() {
    if (!_view.value.held) return
    released = true
    _view.update { it.copy(held = false, times = Times(silence = now())) }
    stopEar()
  }

  fun listen() {
    again?.cancel(); hush()
    earlier = ""; released = false
    _view.update { VoiceView(VoicePhase.Listening) }
    hear()
  }

  private fun stopEar() { ear.stop(); container.ownEar.stop() }
  private fun cancelEar() { ear.cancel(); container.ownEar.cancel() }

  private fun joined(text: String) = "$earlier $text".trim()

  private fun hear() {
    val events = object : Ear.Events {
      override val goOn get() = _view.value.held
      override fun onWords(soFar: String) = _view.update { it.copy(heard = joined(soFar)) }
      override fun onLevel(level: Float) { _hearing.value = level }
      override fun onSilence() { if (!_view.value.held) { _hearing.value = 0f; if (!released) _view.update { it.copy(times = Times(silence = now())) } } }
      override fun onDone(text: String) {
        earlier = joined(text)
        if (_view.value.held) return hear()
        _hearing.value = 0f; send(earlier)
      }
      override fun onProblem(problem: EarProblem) {
        if (problem == EarProblem.Nothing) {
          if (_view.value.held) return hear()
          if (earlier.isNotEmpty()) { _hearing.value = 0f; return send(earlier) }
        }
        _hearing.value = 0f
        _view.update { it.copy(held = false, phase = if (asked) VoicePhase.Thinking else VoicePhase.Idle, note = problem.words, needsMic = problem == EarProblem.Permission) }
        // An answer came while the microphone was open.
        speakNext()
      }
    }
    if (own) container.ownEar.start(prefs.hearing.value, events) else ear.start(prefs.hearOnPhone.value, events)
  }

  private fun send(text: String) {
    val understood = now()
    _view.update { it.copy(phase = VoicePhase.Sending, heard = text, note = null, times = it.times.copy(understood = understood)) }
    asked = true
    viewModelScope.launch {
      try {
        // Goes on when the page is left.
        val sent = AppScope.async { runCatching { session.engine.send(chatId, text, spoken = true) } }.await().getOrThrow()
        if (turns.after == null) turns.startAfter(sent.cursor ?: 0)
        _view.update { it.copy(phase = if (it.phase == VoicePhase.Sending) VoicePhase.Thinking else it.phase, times = it.times.copy(sent = now()), note = if (sent.queued) "No connection. It goes out by itself." else it.note) }
        waitPatiently()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        asked = false
        if (turns.after == null) turns.startAfter(withContext(Dispatchers.IO) { dao.newest(chatId)?.cursor } ?: 0)
        _view.update { it.copy(phase = VoicePhase.Idle, note = "This wasn't sent. You can send it again in the chat.", inChat = true) }
      }
      speakNext()
    }
  }

  private fun waitPatiently() {
    patience?.cancel()
    patience = viewModelScope.launch { delay(SLOW_MS); if (asked) _view.update { it.copy(slow = true) } }
  }

  private fun answers(news: List<Pair<ChatMessage, String>>) {
    if (news.isEmpty()) return
    asked = false
    patience?.cancel()
    _view.update { it.copy(slow = false, times = if (it.times.answer == 0L && it.times.understood > 0) it.times.copy(answer = now()) else it.times) }
    news.forEach { (_, words) -> waiting.addLast(words) }
    // Hands-free listens already, but nobody has said anything: the answer goes first.
    if (phase == VoicePhase.Listening && _view.value.heard.isEmpty() && prefs.handsFree.value) { cancelEar(); _hearing.value = 0f; _view.update { it.copy(phase = VoicePhase.Idle) } }
    speakNext()
  }

  private fun speakNext() {
    if (waiting.isEmpty() || speaking?.isActive == true || phase == VoicePhase.Listening || phase == VoicePhase.Sending) return
    again?.cancel()
    speaking = viewModelScope.launch {
      while (true) {
        val words = waiting.removeFirstOrNull() ?: break
        _view.update { it.copy(phase = VoicePhase.Speaking, answer = words, note = if (out.silent()) "The sound is off. Turn up the volume to hear the answer." else null) }
        val ok = out.speak(words) { _view.update { v -> if (v.times.answer > 0 && v.times.sound == 0L) v.copy(times = v.times.copy(sound = now())) else v } }
        if (!ok) _view.update { it.copy(note = "The answer couldn't be read aloud. Try another voice in the settings.") }
      }
      _view.update { it.copy(phase = VoicePhase.Idle) }
      speaking = null
      if (prefs.handsFree.value) again = viewModelScope.launch { delay(PAUSE_MS); if (phase == VoicePhase.Idle) listen() }
    }
  }

  private companion object {
    /** After this long without an answer the page says that it still waits. */
    const val SLOW_MS = 20_000L
    /** Between the end of the answer and the open microphone, so that it does not hear the voice's echo. */
    const val PAUSE_MS = 350L
  }
}
