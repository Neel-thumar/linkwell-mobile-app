package com.linkwell.app.ui.chat

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the voice-message player is doing. [id] = the message's local id. */
data class PlayState(val id: String? = null, val playing: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0)

/** One voice message plays at a time, app-wide. Call it from the main thread. */
object VoicePlayer {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  private var player: MediaPlayer? = null
  private var ticker: Job? = null
  private var opening: Job? = null
  private val _state = MutableStateFlow(PlayState())
  /** Changes five times a second while playing: collect it only in the row that plays. */
  val state: StateFlow<PlayState> = _state.asStateFlow()

  /** Plays [path] for message [id], or pauses/resumes it if it is the current one. [onError]: the file cannot be played. */
  fun toggle(id: String, path: String, onError: () -> Unit = {}) {
    if (_state.value.id == id) {
      val p = player ?: return stop() // still opening: the second tap means "no"
      if (p.isPlaying) { p.pause(); ticker?.cancel(); _state.value = _state.value.copy(playing = false) }
      else { p.start(); _state.value = _state.value.copy(playing = true); tick() }
      return
    }
    stop()
    _state.value = PlayState(id, playing = true)
    opening = scope.launch {
      // Opening reads the file: not on the main thread. Not cancellable, so a player that was made is always released.
      val mp = withContext(NonCancellable + Dispatchers.IO) {
        val m = MediaPlayer()
        runCatching { m.setDataSource(path); m.prepare() }.fold({ m }, { m.release(); null })
      }
      if (!isActive) { mp?.release(); return@launch }
      if (mp == null) { stop(); onError(); return@launch }
      mp.setOnCompletionListener { stop() }
      mp.start()
      player = mp
      _state.value = PlayState(id, true, 0, mp.duration.toLong())
      tick()
    }
  }

  fun stop() {
    val p = player
    player = null
    ticker?.cancel()
    _state.value = PlayState()
    p?.let { runCatching { it.stop() }; it.release() }
    opening?.cancel()
  }

  private fun tick() {
    ticker?.cancel()
    ticker = scope.launch {
      while (isActive) {
        val p = player ?: break
        _state.value = _state.value.copy(positionMs = runCatching { p.currentPosition.toLong() }.getOrDefault(0))
        delay(200)
      }
    }
  }
}

/** A finished recording that is not sent yet: still a file. */
class Recorded(private val file: File, val ms: Long) {
  /** The sound, once; the file is gone afterwards. */
  suspend fun take(): ByteArray = withContext(Dispatchers.IO) { file.readBytes().also { file.delete() } }
  fun drop() { file.delete() }
  val path: String get() = file.path
}

/**
 * Records a voice message to an AAC (.m4a) file in the cache: mono, 24 kHz, 32 kbps,
 * so a minute is about 240 KB. The caller asks for RECORD_AUDIO first.
 */
class VoiceRecorder(private val context: Context) {
  private var recorder: MediaRecorder? = null
  private var file: File? = null
  private var startedAt = 0L

  fun start() {
    val out = File(context.cacheDir, "voice-${System.currentTimeMillis()}.m4a")
    @Suppress("DEPRECATION")
    val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
    try {
      r.setAudioSource(MediaRecorder.AudioSource.MIC)
      r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
      r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
      r.setAudioChannels(1)
      r.setAudioSamplingRate(24_000)
      r.setAudioEncodingBitRate(32_000)
      r.setOutputFile(out.absolutePath)
      r.prepare()
      r.start()
    } catch (e: Exception) {
      r.release()
      out.delete()
      throw e
    }
    recorder = r; file = out; startedAt = System.currentTimeMillis()
  }

  val elapsedMs: Long get() = if (recorder == null) 0 else System.currentTimeMillis() - startedAt

  /** Stops and returns the recording; null if it was too short or failed. */
  fun finish(): Recorded? {
    val r = recorder ?: return null
    val f = file
    val ms = elapsedMs
    recorder = null; file = null
    val ok = runCatching { r.stop() }.isSuccess
    r.release()
    if (f != null && ok && ms >= 700) return Recorded(f, ms)
    f?.delete()
    return null
  }

  fun cancel() {
    val r = recorder ?: return
    runCatching { r.stop() }
    r.release()
    file?.delete()
    recorder = null; file = null
  }
}
