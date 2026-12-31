package com.linkwell.app.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/** Why nothing was understood. [words] is for the user. */
enum class EarProblem(val words: String) {
  Nothing("I didn't hear anything."),
  Offline("Understanding speech needs the internet on this phone."),
  Language("English isn't set up for speech on this phone. Add it in Google's voice settings, or turn off “Understand me on this phone only”."),
  Permission("LinkWell needs the microphone to hear you."),
  Service("This phone's speech service may not use the microphone. Allow it in Android's settings: Apps, Speech Recognition and Synthesis from Google, Permissions."),
  Missing("This phone has no speech service. Install or update the Google app."),
  Other("That didn't work. Please try again."),
}

/** Android's speech recognition, one sentence at a time. Main thread only. */
class Ear(private val context: Context) {
  interface Events {
    /** The circle is held: a pause does not end the sentence. */
    val goOn: Boolean
    fun onWords(soFar: String)
    /** Loudness 0..1. */
    fun onLevel(level: Float)
    /** The person stopped talking; the final words follow. */
    fun onSilence()
    fun onDone(text: String)
    fun onProblem(problem: EarProblem)
  }

  private val main = Handler(Looper.getMainLooper())
  private var recognizer: SpeechRecognizer? = null
  private var finishNow: () -> Unit = {}

  /** [onPhone]: only with this phone's own recognition; nothing goes to Google's servers. */
  fun start(onPhone: Boolean, events: Events) {
    cancel()
    begin(onPhone, events)
  }

  private fun begin(onPhone: Boolean, events: Events) {
    val local = (onPhone || refused) && offlinePossible(context)
    if (!local && !SpeechRecognizer.isRecognitionAvailable(context)) return events.onProblem(EarProblem.Missing)
    val r = if (local && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
    recognizer = r
    val listener = object : RecognitionListener, Runnable {
      private var last = ""
      /** What was said before a pause: Android gives each part once and starts again from nothing. */
      private var kept = ""
      /** Nobody speaks: the microphone does not stay open. */
      override fun run() = live { if (events.goOn || all(last).isNotEmpty()) main.postDelayed(this, QUIET_MS) else end("") }
      private fun all(part: String) = "$kept $part".trim()
      /** An old recognizer may still answer after it was given up. */
      private inline fun live(block: () -> Unit) { if (recognizer === r) block() }
      private fun words(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
      override fun onPartialResults(b: Bundle?) = live { words(b).takeIf { it.isNotEmpty() }?.let { last = it; events.onWords(all(it)) } }
      override fun onRmsChanged(db: Float) = live { events.onLevel(((db + 2f) / 12f).coerceIn(0f, 1f)) }
      override fun onEndOfSpeech() = live { events.onSilence() }
      override fun onResults(b: Bundle?) = live { end(words(b)) }
      override fun onSegmentResults(b: Bundle) = live {
        kept = all(words(b).ifEmpty { last }); last = ""
        if (events.goOn) events.onWords(kept) else if (kept.isNotEmpty()) end("")
      }
      override fun onEndOfSegmentedSession() = live { end("") }
      fun end(words: String) {
        finish()
        val text = all(words.ifEmpty { last })
        if (text.isEmpty()) events.onProblem(EarProblem.Nothing) else events.onDone(text)
      }
      override fun onError(code: Int) = live {
        finish()
        if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS && mayRecord()) {
          if (!refused && !local && offlinePossible(context)) { refused = true; return@live begin(onPhone, events) }
          return@live events.onProblem(EarProblem.Service)
        }
        // Some phones end with "no match" although words were shown.
        if (all(last).isNotEmpty() && code in setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_CLIENT)) events.onDone(all(last)) else events.onProblem(problem(code))
      }
      override fun onReadyForSpeech(b: Bundle?) = Unit
      override fun onBeginningOfSpeech() = Unit
      override fun onBufferReceived(b: ByteArray?) = Unit
      override fun onEvent(type: Int, b: Bundle?) = Unit
    }
    r.setRecognitionListener(listener)
    main.postDelayed(listener, QUIET_MS)
    finishNow = { if (recognizer === r) { r.stopListening(); main.postDelayed({ if (recognizer === r) listener.end("") }, TAIL_MS * 4) } }
    val ask = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, englishFor(Locale.getDefault()))
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
    if (local && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ask.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 60_000)
    }
    r.startListening(ask)
  }

  /** The person says they are finished: what was heard is still delivered. */
  fun stop() {
    val r = recognizer ?: return
    // It forgets the last word when it is stopped right behind it.
    val finish = finishNow
    main.postDelayed({ if (recognizer === r) finish() }, TAIL_MS)
  }

  fun cancel() { recognizer?.let { recognizer = null; it.cancel(); it.destroy() } }

  private fun mayRecord() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

  private fun finish() { recognizer?.destroy(); recognizer = null }

  companion object {
    /** The usual speech service has no microphone permission of its own on this phone; it refuses every app then. Until the app is closed. */
    private var refused = false
    private const val TAIL_MS = 600L
    private const val QUIET_MS = 8_000L

    fun offlinePossible(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    /** English as spoken where the phone is from: an Indian phone understands Indian English best. */
    internal fun englishFor(phone: Locale): String = if (phone.country in setOf("IN", "GB", "US", "AU", "CA", "NZ", "ZA", "SG", "IE")) "en-${phone.country}" else "en-US"

    internal fun problem(code: Int): EarProblem = when (code) {
      SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> EarProblem.Nothing
      SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER, 11 -> EarProblem.Offline // 11: server disconnected
      12, 13 -> EarProblem.Language // not supported, not downloaded (Android 12)
      SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> EarProblem.Permission
      else -> EarProblem.Other
    }
  }
}
