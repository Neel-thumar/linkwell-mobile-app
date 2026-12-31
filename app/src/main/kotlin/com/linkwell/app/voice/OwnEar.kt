package com.linkwell.app.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.linkwell.core.voice.Heard
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Listens with TinyASR instead of Android's speech recognition: records itself, needs no speech service and no internet.
 * start, stop and cancel on the main thread, as with [Ear]; the work is on one thread of its own.
 */
class OwnEar(private val files: EarFiles) {
  private class Turn(val events: Ear.Events) { @Volatile var stopping = false; @Volatile var dead = false }

  private val main = Handler(Looper.getMainLooper())
  private val worker = Executors.newSingleThreadExecutor { Thread(it, "own-ear") }
  private var turn: Turn? = null

  // Only on the worker:
  private val models = HashMap<EarPack, Long>()
  private var lid = 0L
  private val threads by lazy { TinyAsr.pin().coerceIn(1, 4) }

  /** Loads the models, so that the first sentence does not wait for them. */
  fun warmUp(h: Hearing) = worker.execute { runCatching { ready(h) } }

  /** Gives the memory back (about 75 MB for each language). */
  fun rest() = worker.execute {
    models.values.forEach(TinyAsr::free); models.clear()
    if (lid != 0L) TinyAsr.lidFree(lid)
    lid = 0L
  }

  fun start(h: Hearing, events: Ear.Events) {
    cancel()
    val t = Turn(events); turn = t
    worker.execute {
      try {
        if (!t.dead) hear(t, h)
      } catch (e: Exception) {
        tell(t) { turn = null; events.onProblem(EarProblem.Other) }
      }
    }
  }

  /** The person says they are finished: what was heard is still delivered. */
  fun stop() { turn?.stopping = true }

  fun cancel() { turn?.dead = true; turn = null }

  private fun tell(t: Turn, block: () -> Unit) { main.post { if (turn === t) block() } }

  private fun model(p: EarPack): Long = models.getOrPut(p) {
    TinyAsr.load(files.file(p).path, files.file(EarPack.Vad).path, threads).also { if (it == 0L) error("model") }
  }

  private fun ready(h: Hearing) {
    if (lid == 0L) lid = TinyAsr.lidLoad(files.file(EarPack.Languages).path, files.file(EarPack.Vad).path, threads)
    if (lid == 0L) error("languages")
    h.languages.values.forEach(::model)
  }

  // The caller has asked for the permission.
  @SuppressLint("MissingPermission")
  private fun hear(t: Turn, h: Hearing) {
    // The buffer holds what is said while the models load or a sentence is worked on.
    val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, RATE * 4 * 10)
    var file = 0L
    try {
      if (record.state != AudioRecord.STATE_INITIALIZED) error("microphone")
      record.startRecording()
      val began = SystemClock.elapsedRealtime()
      ready(h)

      var pcm = FloatArray(RATE * 20); var size = 0
      var language: String? = h.languages.keys.singleOrNull()
      var pushed = 0; var kept = ""
      /** Where the sentence that is still open starts. */
      var openFrom = 0
      var top = 0f
      var spoke = false; var nextLook = 0; var nextGuess = RATE * 3; var nextWords = 0L; var tail = -1

      fun open(sure: Boolean) {
        val l = language ?: TinyAsr.detect(lid, pcm, size, h.languages.keys.joinToString(","))?.decodeToString() ?: return
        // English is clear after 3 s. Hindi and Gujarati are often swapped until the whole sentence was heard.
        if (language == null && !sure && l != "en") { nextGuess = size + RATE * 2; return }
        language = l
        file = TinyAsr.open(model(h.languages.getValue(l)), l).also { if (it == 0L) error("language") }
      }
      fun feed() {
        if (file == 0L) return
        if (size > pushed) TinyAsr.push(file, pcm, pushed, size - pushed)
        pushed = size
        while (true) {
          val piece = Heard.piece((TinyAsr.next(file) ?: break).decodeToString())
          kept = "$kept ${piece.text}".trim(); openFrom = (piece.end * RATE).toInt().coerceIn(openFrom, size)
        }
      }

      while (!t.dead) {
        if (size + STEP > pcm.size) pcm = pcm.copyOf(pcm.size * 2)
        val n = record.read(pcm, size, STEP, AudioRecord.READ_BLOCKING)
        if (n <= 0) error("microphone $n")
        val level = (loudness(pcm, size, n) * 2f).coerceAtMost(1f)
        // Phones record this source quietly (peaks of 0.1 to 0.2), and TinyASR then misses the soft words.
        for (i in size until size + n) top = maxOf(top, abs(pcm[i]))
        val louder = (LOUD / maxOf(top, 1e-6f)).coerceIn(1f, 5f)
        for (i in size until size + n) pcm[i] *= louder
        size += n
        tell(t) { t.events.onLevel(level) }

        if (size >= nextLook) {
          nextLook = size + RATE * 3 / 10
          val from = maxOf(0, size - PAUSE)
          val talk = TinyAsr.speech(lid, pcm, from, size - from)
          if (talk >= RATE / 4) spoke = true
          if (!t.events.goOn && !t.stopping) {
            if (spoke && talk == 0) { t.stopping = true; tail = 0; tell(t) { t.events.onSilence() } }
            else if (!spoke && size > QUIET) break
          }
        }
        if (file == 0L && (language != null || (spoke && size >= nextGuess))) open(sure = size > RATE * 15)
        val before = kept
        feed()
        if (kept != before) { val words = kept; tell(t) { t.events.onWords(words) } }

        // A little more than the last word: people let go while they still speak.
        if (t.stopping) { if (tail < 0) tail = RATE * 3 / 10; tail -= n; if (tail <= 0) break }
        if (size >= LONGEST) break

        // Words for the screen while the sentence is open; only as often as this phone can afford, and never late for the end.
        val now = SystemClock.elapsedRealtime()
        val late = now - began - size * 1000L / RATE
        if (file != 0L && spoke && !t.stopping && late < 300 && now >= nextWords) {
          val words = "$kept ${whole(h, language!!, pcm, openFrom, size)}".trim()
          val took = SystemClock.elapsedRealtime() - now
          nextWords = now + took + maxOf(500L, took * 3)
          if (words.isNotEmpty()) tell(t) { t.events.onWords(words) }
        }
      }
      runCatching { record.stop() }
      if (t.dead) return
      if (file == 0L) open(sure = true)
      // Fed first: TinyASR takes nothing more after finish.
      if (file != 0L) { feed(); TinyAsr.finish(file); feed() }
      val text = kept
      tell(t) { turn = null; if (text.isEmpty()) t.events.onProblem(EarProblem.Nothing) else t.events.onDone(text) }
    } finally {
      TinyAsr.close(file)
      record.release()
    }
  }

  private fun whole(h: Hearing, language: String, pcm: FloatArray, from: Int, to: Int): String {
    val f = TinyAsr.open(model(h.languages.getValue(language)), language)
    try {
      TinyAsr.push(f, pcm, from, to - from); TinyAsr.finish(f)
      return generateSequence { TinyAsr.next(f) }.joinToString(" ") { Heard.piece(it.decodeToString()).text }
    } finally {
      TinyAsr.close(f)
    }
  }

  private companion object {
    const val RATE = 16_000
    const val STEP = RATE / 10
    /** This long without speech ends the sentence after a tap. */
    const val PAUSE = RATE * 13 / 10
    const val QUIET = RATE * 8
    /** The loudest sound of a turn is brought up to this. */
    const val LOUD = 0.6f
    /** Nobody holds the circle this long on purpose. */
    const val LONGEST = RATE * 300
  }
}
