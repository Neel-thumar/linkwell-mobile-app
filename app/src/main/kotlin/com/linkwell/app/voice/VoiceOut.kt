package com.linkwell.app.voice

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import com.linkwell.app.data.AppPrefs
import com.linkwell.core.voice.VoiceText
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Speaks with the chosen voice, one text at a time. Falls back to the phone's own voice when that one is missing or breaks. */
class VoiceOut(private val context: Context, private val prefs: AppPrefs) {
  val files = VoiceFiles(File(context.filesDir, "voices"))
  private val audio = context.getSystemService(AudioManager::class.java)
  private val turn = Mutex()
  private var current: Pair<Voice, Speaker>? = null
  /** Beside [current]: a Hindi answer in between must not cost loading the offline voice again. */
  private var phone: PhoneSpeaker? = null
  private val _level = MutableStateFlow(0f)
  /** Loudness 0..1 of what is being said. Changes 25 times a second: read it only while drawing. */
  val level: StateFlow<Float> = _level.asStateFlow()

  /** Nothing would be heard. */
  fun silent(): Boolean = audio.getStreamVolume(speech.volumeControlStream) == 0

  private fun usable(v: Voice): Voice = if (v.pack == null || (Voice.offlineWorks && files.ready(v.pack))) v else Voice.Phone

  /** Call with [turn]. A model takes 100 to 300 MB of memory, so only one is loaded. */
  private fun speaker(wanted: Voice): Speaker {
    val v = usable(wanted)
    if (v.pack == null) return phone ?: PhoneSpeaker(context).also { phone = it }
    current?.let { (have, s) -> if (have == v) return s; s.close() }
    val s = OfflineSpeaker(v, files.folder(v.pack))
    current = v to s
    return s
  }

  suspend fun warmUp() = turn.withLock { quietly { speaker(prefs.voice.value).warmUp() } }

  /** False: nothing could be said, not even with the phone's voice. */
  suspend fun speak(text: String, voice: Voice = prefs.voice.value, onSound: () -> Unit = {}): Boolean = turn.withLock {
    val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
      .setAudioAttributes(speech).build()
    audio.requestAudioFocus(focus)
    try {
      var heard = false
      fun sound() { if (!heard) { heard = true; onSound() } }
      val ok = quietly { speaker(if (VoiceText.language(text) == null) voice else Voice.Phone).speak(text, prefs.voiceSpeed.value, ::sound) { _level.value = it } }
      // Not twice: when it broke in the middle, the words are on the screen.
      ok || heard || quietly { speaker(Voice.Phone).speak(text, prefs.voiceSpeed.value, ::sound) { _level.value = it } }
    } finally {
      _level.value = 0f
      audio.abandonAudioFocusRequest(focus)
    }
  }

  private suspend fun quietly(block: suspend () -> Unit): Boolean = try {
    block(); true
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    false
  } catch (e: LinkageError) {
    false // the engine is not in this build
  }

  /** Gives the memory back when voice mode is left. Waits for the sound to stop. */
  suspend fun rest() = turn.withLock { current?.second?.close(); current = null; phone?.close(); phone = null }

  suspend fun remove(pack: VoicePack) = turn.withLock {
    if (current?.first?.pack == pack) { current?.second?.close(); current = null }
    files.remove(pack)
  }
}
