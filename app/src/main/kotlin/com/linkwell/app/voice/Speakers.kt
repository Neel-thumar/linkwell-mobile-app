package com.linkwell.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.linkwell.core.voice.VoiceText
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Turns text into sound. Cancelling [speak] stops the sound at once. */
interface Speaker {
  /** Returns when everything was heard. [onSound]: the first sound is out. [onLevel]: loudness 0..1 while speaking. */
  suspend fun speak(text: String, speed: Float, onSound: () -> Unit, onLevel: (Float) -> Unit)
  /** Loads what takes long, so that the first answer does not wait for it. */
  suspend fun warmUp() {}
  fun close()
}

internal val speech: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

/** The engine is not safe to use from two threads; loading and making sound for every voice happens on this one. */
private val engineThread = Executors.newSingleThreadExecutor { Thread(it, "voice-engine") }.asCoroutineDispatcher()

/** An offline voice from [folder]. */
class OfflineSpeaker(private val voice: Voice, private val folder: File) : Speaker {
  /** Only on [engineThread]. */
  private var tts: OfflineTts? = null
  private var closed = false

  private fun engine(): OfflineTts = tts ?: run {
    check(!closed)
    // Only the fast cores: one more thread on a slow core made every voice 30 to 60 % slower (MT6835, 2 fast and 6 slow ones).
    val threads = fastCores(List(Runtime.getRuntime().availableProcessors()) { i ->
      runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
    })
    fun f(name: String) = File(folder, name).path
    val model = when (voice.pack!!) {
      VoicePack.Kristin, VoicePack.John -> OfflineTtsModelConfig(
        vits = OfflineTtsVitsModelConfig(model = folder.listFiles { x -> x.name.endsWith(".onnx") }!!.first().path, tokens = f("tokens.txt"), dataDir = f("espeak-ng-data")), numThreads = threads,
      )
      VoicePack.Supertonic -> OfflineTtsModelConfig(
        supertonic = OfflineTtsSupertonicModelConfig(
          durationPredictor = f("duration_predictor.int8.onnx"), textEncoder = f("text_encoder.int8.onnx"), vectorEstimator = f("vector_estimator.int8.onnx"),
          vocoder = f("vocoder.int8.onnx"), ttsJson = f("tts.json"), unicodeIndexer = f("unicode_indexer.bin"), voiceStyle = f("voice.bin"),
        ), numThreads = threads,
      )
    }
    OfflineTts(null, OfflineTtsConfig(model = model, maxNumSentences = 1)).also { tts = it }
  }

  private fun make(text: String, speed: Float): GeneratedAudio {
    val config = if (voice.steps > 0) GenerationConfig(sid = voice.speaker, speed = speed, numSteps = voice.steps, extra = mapOf("lang" to "en")) else GenerationConfig(sid = voice.speaker, speed = speed)
    return engine().generateWithConfig(text, config)
  }

  /** The first sentence of a fresh engine is much slower than the later ones: that one is not for the user. */
  override suspend fun warmUp() = withContext(engineThread) { if (tts == null) make("Hello.", 1f); Unit }

  override suspend fun speak(text: String, speed: Float, onSound: () -> Unit, onLevel: (Float) -> Unit) = coroutineScope {
    // The next sentence is made while this one sounds.
    val ready = Channel<GeneratedAudio>(2)
    launch(engineThread) {
      try {
        for (s in VoiceText.sentences(text)) { ensureActive(); make(s, speed).takeIf { it.samples.isNotEmpty() }?.let { ready.send(it) } }
        ready.close()
      } catch (e: Exception) {
        ready.close(e); throw e
      }
    }
    withContext(Dispatchers.IO) { play(ready, onSound, onLevel) }
  }

  private suspend fun play(ready: Channel<GeneratedAudio>, onSound: () -> Unit, onLevel: (Float) -> Unit) {
    var track: AudioTrack? = null
    var written = 0L
    try {
      for (audio in ready) {
        val t = track ?: newTrack(audio.sampleRate).also { track = it; it.play() }
        val step = audio.sampleRate / 25
        var at = 0
        while (at < audio.samples.size) {
          currentCoroutineContext().ensureActive()
          val n = t.write(audio.samples, at, minOf(step, audio.samples.size - at), AudioTrack.WRITE_BLOCKING)
          if (n <= 0) error("audio $n")
          if (written == 0L) onSound()
          onLevel(loudness(audio.samples, at, n))
          at += n; written += n
        }
      }
      // stop() lets the rest play out; the head tells when it has.
      track?.let { t ->
        t.stop()
        withTimeoutOrNull(2_000) { while (currentCoroutineContext().isActive && (t.playbackHeadPosition.toLong() and 0xffffffffL) < written) { onLevel(0f); delay(20) } }
      }
    } finally {
      onLevel(0f)
      track?.let { t -> runCatching { t.pause(); t.flush() }; t.release() }
    }
  }

  private fun newTrack(rate: Int): AudioTrack {
    val least = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
    return AudioTrack.Builder().setAudioAttributes(speech)
      .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
      // A tenth of a second: longer would delay the first sound and the picture would run ahead of the voice.
      .setBufferSizeInBytes(maxOf(least, rate / 10 * 4)).setTransferMode(AudioTrack.MODE_STREAM).build()
  }

  override fun close() { engineThread.executor.execute { closed = true; tts?.release(); tts = null } }
}

/** Android's own text-to-speech, as set up on the phone. */
class PhoneSpeaker(context: Context) : Speaker {
  private val started = CompletableDeferred<Boolean>()
  private val tts = TextToSpeech(context.applicationContext) { started.complete(it == TextToSpeech.SUCCESS) }

  override suspend fun warmUp() { started.await() }

  override suspend fun speak(text: String, speed: Float, onSound: () -> Unit, onLevel: (Float) -> Unit) {
    if (withTimeoutOrNull(10_000) { started.await() } != true) error("no text-to-speech")
    val parts = VoiceText.sentences(text).ifEmpty { return }
    val done = CompletableDeferred<Unit>()
    val lastId = "p${parts.lastIndex}"
    tts.setAudioAttributes(speech); tts.setSpeechRate(speed)
    val wanted = VoiceText.language(text) ?: "en"
    if (tts.voice?.locale?.language != wanted && tts.setLanguage(if (wanted == "en") Locale.US else Locale.forLanguageTag("$wanted-IN")) < TextToSpeech.LANG_AVAILABLE) error("no voice for $wanted")
    var talking = false
    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(id: String) { if (!talking) { talking = true; onSound() } }
      override fun onDone(id: String) { if (id == lastId) done.complete(Unit) }
      @Deprecated("Deprecated in Java") override fun onError(id: String) { done.completeExceptionally(IllegalStateException("text-to-speech")) }
      override fun onError(id: String, code: Int) { done.completeExceptionally(IllegalStateException("text-to-speech $code")) }
    })
    try {
      parts.forEachIndexed { i, p -> if (tts.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, Bundle(), "p$i") != TextToSpeech.SUCCESS) error("text-to-speech") }
      coroutineScope {
        // Android does not say how loud it is: a calm movement instead.
        val wave = launch { var n = 0; while (true) { if (talking) onLevel(0.3f + 0.2f * kotlin.math.sin(n++ * 0.6f)); delay(50) } }
        done.await(); wave.cancel()
      }
    } finally {
      onLevel(0f); tts.stop()
    }
  }

  override fun close() { tts.shutdown() }
}
