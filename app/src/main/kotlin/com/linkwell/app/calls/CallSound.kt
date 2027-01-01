package com.linkwell.app.calls

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class SoundKind { Bluetooth, Wired, Speaker, Phone;
  val headset get() = this == Bluetooth || this == Wired
}

/** Where a call can be heard. The name tells two headsets apart; Android's device ids change with every connection. */
data class SoundPlace(val kind: SoundKind, val name: String)

data class SoundState(val places: List<SoundPlace> = emptyList(), val at: SoundPlace? = null) {
  val speaker get() = at?.kind == SoundKind.Speaker
  /** More than phone and speaker, so one switch is not enough. */
  val choice get() = places.any { it.kind.headset }
}

/** Without a choice by the person: a headset when there is one, else the speaker for video (held away from the ear) and the ear for voice. */
internal fun automaticPlace(places: List<SoundPlace>, video: Boolean): SoundPlace? {
  val order = listOf(SoundKind.Bluetooth, SoundKind.Wired) + if (video) listOf(SoundKind.Speaker, SoundKind.Phone) else listOf(SoundKind.Phone, SoundKind.Speaker)
  return order.firstNotNullOfOrNull { kind -> places.firstOrNull { it.kind == kind } }
}

/** What stays chosen when the places change: a headset that just came wins, a place that is gone is forgotten. [before] null = the call begins. */
internal fun chosenAfter(before: List<SoundPlace>?, now: List<SoundPlace>, chosen: SoundPlace?): SoundPlace? =
  before?.let { old -> now.firstOrNull { it.kind.headset && it !in old } } ?: chosen?.takeIf { it in now }

/**
 * Sends the sound of a call (and takes the microphone) to buds, a wired headset, the speaker or the ear. Android does not use
 * Bluetooth for calls by itself: an app has to ask for it. Main thread only.
 */
class CallSound(context: Context, private val scope: CoroutineScope) {
  private val audio = context.getSystemService(AudioManager::class.java)
  private val modern = Build.VERSION.SDK_INT >= 31
  private val _state = MutableStateFlow(SoundState())
  val state: StateFlow<SoundState> = _state.asStateFlow()

  private var running = false
  private var video = false
  private var before: List<SoundPlace>? = null
  private var chosen: SoundPlace? = null
  private var devices: Map<SoundPlace, AudioDeviceInfo> = emptyMap()
  private var sent: Pair<SoundPlace, Int>? = null
  private var check: Job? = null
  private var look: Job? = null

  private val watcher = object : AudioDeviceCallback() {
    override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = changed()
    override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = changed()
  }

  /** Call after the audio mode is set to communication. */
  fun start(video: Boolean) {
    if (running) return
    running = true
    this.video = video
    refresh()
    audio.registerAudioDeviceCallback(watcher, Handler(Looper.getMainLooper()))
  }

  fun stop() {
    if (!running) return
    running = false
    audio.unregisterAudioDeviceCallback(watcher)
    check?.cancel(); look?.cancel()
    if (modern) audio.clearCommunicationDevice() else legacy(SoundKind.Phone)
    before = null; chosen = null; sent = null; devices = emptyMap()
    _state.value = SoundState()
  }

  fun choose(place: SoundPlace) {
    if (!running || place !in devices) return
    chosen = place
    sent = null // also when it is shown already: the person taps because it is not heard there
    send(place)
  }

  /** The plain switch without a headset. */
  fun toggleSpeaker() {
    val want = if (_state.value.speaker) SoundKind.Phone else SoundKind.Speaker
    _state.value.places.firstOrNull { it.kind == want }?.let(::choose)
  }

  private fun changed() {
    if (!running) return
    refresh()
    // The list of call devices can lag behind this message.
    look?.cancel()
    look = scope.launch { delay(1_000); if (running) refresh() }
  }

  private fun refresh() {
    devices = find()
    val now = devices.keys.toList()
    chosen = chosenAfter(before, now, chosen)
    before = now
    _state.value = _state.value.copy(places = now)
    (chosen ?: automaticPlace(now, video))?.let(::send)
  }

  private fun send(place: SoundPlace) {
    val device = devices[place] ?: return
    if (sent == place to device.id) return
    sent = place to device.id
    _state.value = _state.value.copy(at = place)
    if (!modern) { legacy(place.kind); return }
    runCatching { audio.setCommunicationDevice(device) }
    check?.cancel()
    check = scope.launch { confirm(place, device) }
  }

  /** Buds need a moment to switch from music to a call and sometimes refuse the first time. At the end the screen shows the truth. */
  @RequiresApi(31)
  private suspend fun confirm(place: SoundPlace, device: AudioDeviceInfo) {
    repeat(2) { round ->
      delay(CONFIRM_MS)
      if (audio.communicationDevice?.id == device.id) return
      if (round == 0) runCatching { audio.setCommunicationDevice(device) }
    }
    val real = audio.communicationDevice?.id
    devices.entries.firstOrNull { it.value.id == real }?.let { if (it.key != place) _state.value = _state.value.copy(at = it.key) }
  }

  @SuppressLint("InlinedApi") // the type numbers are constants, older phones just never report them
  private fun find(): Map<SoundPlace, AudioDeviceInfo> {
    val all = if (modern) audio.availableCommunicationDevices else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
    val found = LinkedHashMap<SoundPlace, AudioDeviceInfo>()
    for (d in all) {
      val kind = when (d.type) {
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID -> SoundKind.Bluetooth
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> SoundKind.Wired
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> SoundKind.Speaker
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> SoundKind.Phone
        else -> continue
      }
      val name = when (kind) {
        SoundKind.Bluetooth -> d.productName?.toString()?.ifBlank { null } ?: "Bluetooth"
        SoundKind.Wired -> "Headphones"
        SoundKind.Speaker -> "Speaker"
        SoundKind.Phone -> "Phone"
      }
      // The same buds can be listed twice, the newer Bluetooth way is the better one.
      val place = SoundPlace(kind, name)
      if (place !in found || d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) found[place] = d
    }
    // Before Android 12 a plugged-in headset takes the ear's place.
    if (!modern && found.keys.any { it.kind == SoundKind.Wired }) found.keys.removeAll { it.kind == SoundKind.Phone }
    return found
  }

  @Suppress("DEPRECATION")
  private fun legacy(kind: SoundKind) {
    runCatching {
      if (kind == SoundKind.Bluetooth) { audio.isSpeakerphoneOn = false; audio.startBluetoothSco(); audio.isBluetoothScoOn = true }
      else {
        if (audio.isBluetoothScoOn) { audio.isBluetoothScoOn = false; audio.stopBluetoothSco() }
        audio.isSpeakerphoneOn = kind == SoundKind.Speaker
      }
    }
  }

  private companion object { const val CONFIRM_MS = 3_000L }
}
