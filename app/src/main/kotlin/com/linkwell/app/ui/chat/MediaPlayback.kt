package com.linkwell.app.ui.chat

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the voice-message player is doing. [id] = the message's local id. */
data class PlayState(val id: String? = null, val playing: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0)

/** One voice message plays at a time, app-wide. */
object VoicePlayer {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  private var player: MediaPlayer? = null
  private var ticker: Job? = null
  private val _state = MutableStateFlow(PlayState())
  val state: StateFlow<PlayState> = _state.asStateFlow()

  /** Plays [path] for message [id], or pauses/resumes it if it is the current one. */
  fun toggle(id: String, path: String) {
    val p = player
    if (_state.value.id == id && p != null) {
      if (p.isPlaying) { p.pause(); _state.value = _state.value.copy(playing = false) } else { p.start(); _state.value = _state.value.copy(playing = true); tick() }
      return
    }
    stop()
    val mp = MediaPlayer()
    runCatching {
      mp.setDataSource(path)
      mp.prepare()
    }.onFailure { mp.release(); return }
    mp.setOnCompletionListener { stop() }
    mp.start()
    player = mp
    _state.value = PlayState(id, true, 0, mp.duration.toLong())
    tick()
  }

  fun stop() {
    ticker?.cancel()
    player?.let { runCatching { it.stop() }; it.release() }
    player = null
    _state.value = PlayState()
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
    r.setAudioSource(MediaRecorder.AudioSource.MIC)
    r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
    r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
    r.setAudioChannels(1)
    r.setAudioSamplingRate(24_000)
    r.setAudioEncodingBitRate(32_000)
    r.setOutputFile(out.absolutePath)
    r.prepare()
    r.start()
    recorder = r; file = out; startedAt = System.currentTimeMillis()
  }

  val elapsedMs: Long get() = if (recorder == null) 0 else System.currentTimeMillis() - startedAt

  /** Stops and returns the recording and its length; null if it was too short or failed. */
  fun finish(): Pair<ByteArray, Long>? {
    val r = recorder ?: return null
    val f = file
    val ms = elapsedMs
    recorder = null; file = null
    val ok = runCatching { r.stop() }.isSuccess
    r.release()
    val bytes = f?.takeIf { ok && ms >= 700 }?.readBytes()
    f?.delete()
    return bytes?.let { it to ms }
  }

  fun cancel() {
    val r = recorder ?: return
    runCatching { r.stop() }
    r.release()
    file?.delete()
    recorder = null; file = null
  }
}

/** "0:07", "12:30". */
fun clock(ms: Long): String {
  val s = (ms / 1000).coerceAtLeast(0)
  return "%d:%02d".format(s / 60, s % 60)
}
