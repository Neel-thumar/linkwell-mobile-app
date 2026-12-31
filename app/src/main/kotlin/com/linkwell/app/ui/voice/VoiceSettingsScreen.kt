package com.linkwell.app.ui.voice

import android.text.format.Formatter
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.app.voice.Ear
import com.linkwell.app.voice.PackState
import com.linkwell.app.voice.Voice
import com.linkwell.app.voice.VoiceGroup
import com.linkwell.app.voice.VoiceIcon
import com.linkwell.app.voice.VoicePack
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val SAMPLE = "Hi, this is how I sound. The deploy is finished, and everything looks good."
private val Speeds = listOf(0.85f to "Slower", 1f to "Normal", 1.15f to "Faster", 1.3f to "Fast")
private fun speedName(v: Float) = Speeds.firstOrNull { it.first == v }?.second ?: "Normal"

/** Which voice reads the answers (each with a sample), and how voice mode behaves. */
@Composable
fun VoiceSettingsScreen(back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val prefs = container.prefs
  val out = container.voiceOut
  val voice by prefs.voice.collectAsStateWithLifecycle()
  val packs by out.files.state.collectAsStateWithLifecycle()
  val speed by prefs.voiceSpeed.collectAsStateWithLifecycle()
  val handsFree by prefs.handsFree.collectAsStateWithLifecycle()
  val onPhone by prefs.hearOnPhone.collectAsStateWithLifecycle()
  val times by prefs.voiceTimes.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var playing by remember { mutableStateOf<Voice?>(null) }
  var sample by remember { mutableStateOf<Job?>(null) }
  /** Chosen while it was not here yet: becomes the voice when the download ends. */
  var wanted by rememberSaveable { mutableStateOf<String?>(null) }
  var asking by rememberSaveable { mutableStateOf(false) }
  var removing by remember { mutableStateOf<VoicePack?>(null) }
  var icon by remember { mutableStateOf(VoiceIcon.shown(context)) }

  fun choose(v: Voice) {
    prefs.setVoice(v)
    sample?.cancel()
    sample = scope.launch {
      playing = v
      try { if (!out.speak(SAMPLE, v)) snackbar.showSnackbar("This voice can't be played on this phone.") } finally { if (playing == v) playing = null }
    }
  }
  LaunchedEffect(packs, wanted) {
    val v = wanted?.let(Voice::of) ?: return@LaunchedEffect
    when (packs[v.pack]) { PackState.Ready -> { wanted = null; choose(v) }; is PackState.Failed, PackState.Missing -> wanted = null; else -> Unit }
  }
  DisposableEffect(Unit) { onDispose { sample?.cancel() } }

  VoiceSettingsContent(
    voice, playing, packs, offline = Voice.offlineWorks, sizeText = { Formatter.formatShortFileSize(context, it) }, speed, handsFree, onPhone.takeIf { Ear.offlinePossible(context) }, times, icon, snackbar,
    onVoice = { v -> if (v.pack == null || packs[v.pack] == PackState.Ready) choose(v) else { out.files.download(v.pack); wanted = v.id } },
    onCancel = { out.files.cancel(it) }, onRemove = { removing = it }, onSpeed = { asking = true }, onHandsFree = prefs::setHandsFree, onHearOnPhone = prefs::setHearOnPhone, onTimes = prefs::setVoiceTimes,
    onIcon = { VoiceIcon.show(context, it); icon = it }, back = back,
  )
  if (asking) ChoiceDialog("Speaking speed", Speeds.map { it.first }, speed, ::speedName, { asking = false }, onPick = prefs::setVoiceSpeed)
  removing?.let { p ->
    val several = Voice.entries.count { it.pack == p } > 1
    ConfirmDialog(if (several) "Remove the ${p.name} voices?" else "Remove ${p.name}?", (if (several) "They share one download and go together. " else "") + "This frees space on this phone. You can download again at any time.", "Remove", { removing = null }) {
      sample?.cancel()
      if (voice.pack == p) prefs.setVoice(Voice.Phone)
      scope.launch { out.remove(p) }
    }
  }
}

@Composable
internal fun VoiceSettingsContent(
  voice: Voice, playing: Voice?, packs: Map<VoicePack, PackState>, offline: Boolean, sizeText: (Long) -> String, speed: Float, handsFree: Boolean, onPhone: Boolean?, times: Boolean, icon: Boolean,
  snackbar: SnackbarHostState?, onVoice: (Voice) -> Unit, onCancel: (VoicePack) -> Unit, onRemove: (VoicePack) -> Unit, onSpeed: () -> Unit, onHandsFree: (Boolean) -> Unit,
  onHearOnPhone: (Boolean) -> Unit, onTimes: (Boolean) -> Unit, onIcon: (Boolean) -> Unit, back: () -> Unit,
) = LwScreen(title = "Voice settings", back = back, snackbar = snackbar) {
  Text(
    if (offline) "Tap a voice to hear it and use it. The voices are made on this phone, so what they say goes nowhere." else "This phone can only use its own voice.",
    style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft, modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.s),
  )
  VoiceGroup.entries.filter { offline || it == VoiceGroup.Phone }.forEach { g ->
    SettingSection(g.title) {
      Voice.entries.filter { it.group == g }.forEach { v ->
        val s = v.pack?.let { packs[it] } ?: PackState.Ready
        VoiceRow(v, s, selected = v == voice && s == PackState.Ready, playing = v == playing, sizeText, { onVoice(v) }, { v.pack?.let(onCancel) }, { v.pack?.let(onRemove) })
      }
    }
  }
  SettingSection("Talking") {
    SettingItem("Speaking speed", LwIcons.Timer, value = speedName(speed), onClick = onSpeed)
    SettingSwitch("Hands-free", LwIcons.Refresh, handsFree, onHandsFree, detail = "Listens again after each answer")
    onPhone?.let { SettingSwitch("Understand me on this phone only", LwIcons.LockOutline, it, onHearOnPhone, detail = "Off: Android may send your speech to Google to turn it into text") }
    SettingSwitch("Show how long answers take", LwIcons.Schedule, times, onTimes)
  }
  SettingSection("Opening") {
    SettingSwitch("Own icon in the app list", LwIcons.Home, icon, onIcon, detail = "“LinkWell Voice” opens voice mode directly")
  }
}

@Composable
private fun VoiceRow(v: Voice, s: PackState, selected: Boolean, playing: Boolean, sizeText: (Long) -> String, onClick: () -> Unit, onCancel: () -> Unit, onRemove: () -> Unit) {
  val size = v.pack?.let { sizeText(it.bytes) }
  val state = when (s) {
    PackState.Ready -> if (playing) "Playing a sample" else if (selected) "In use" else null
    PackState.Missing -> size?.let { "Tap to download, $it" }
    is PackState.Downloading -> "Downloading, ${(s.progress * 100).toInt()}% of $size"
    PackState.Unpacking -> "Getting it ready. This takes a minute or two"
    is PackState.Failed -> s.message
  }
  LwRow(
    v.title, listOfNotNull(v.detail, state).joinToString("\n"), subtitleLines = 4,
    leading = { androidx.compose.material3.RadioButton(selected, null) },
    trailing = when {
      s is PackState.Downloading -> ({ LwIconButton(LwIcons.Close, "Stop the download", onCancel) })
      s == PackState.Unpacking || playing -> ({ Spinner() })
      s == PackState.Ready && v.pack != null -> ({ LwIconButton(LwIcons.Delete, "Remove ${v.title}", onRemove, tint = LinkWellTheme.colors.inkSoft) })
      else -> null
    },
    onClick = if (s is PackState.Downloading || s == PackState.Unpacking) null else onClick,
  )
}
