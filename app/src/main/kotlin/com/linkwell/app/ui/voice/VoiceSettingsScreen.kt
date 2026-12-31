package com.linkwell.app.ui.voice

import android.text.format.Formatter
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.db.ChatRow
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.app.voice.Ear
import com.linkwell.app.voice.Hearing
import com.linkwell.app.voice.PackState
import com.linkwell.app.voice.Voice
import com.linkwell.app.voice.VoiceGroup
import com.linkwell.app.voice.VoiceIcon
import com.linkwell.app.voice.TinyAsr
import com.linkwell.app.voice.VoicePack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LAST = "The last one I talked to"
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
  val hearing by prefs.hearing.collectAsStateWithLifecycle()
  val ears by container.earFiles.state.collectAsStateWithLifecycle()
  val button by prefs.voiceButton.collectAsStateWithLifecycle()
  val homeId by prefs.voiceHome.collectAsStateWithLifecycle()
  var choosingHome by rememberSaveable { mutableStateOf(false) }
  val chats by produceState(emptyList<ChatRow>()) { value = withContext(Dispatchers.IO) { container.db.chats().chatRows().first() }.filter { !it.gone && !it.readOnly } }
  val look by prefs.voiceLook.collectAsStateWithLifecycle()
  val times by prefs.voiceTimes.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var playing by remember { mutableStateOf<Voice?>(null) }
  var sample by remember { mutableStateOf<Job?>(null) }
  /** Chosen while it was not here yet: becomes the voice when the download ends. */
  var wanted by rememberSaveable { mutableStateOf<String?>(null) }
  var asking by rememberSaveable { mutableStateOf(false) }
  var removing by remember { mutableStateOf<VoicePack?>(null) }
  var earWanted by rememberSaveable { mutableStateOf<String?>(null) }
  var earRemoving by remember { mutableStateOf<Hearing?>(null) }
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
  LaunchedEffect(ears, earWanted) {
    val h = earWanted?.let(Hearing::of) ?: return@LaunchedEffect
    when (ears[h]) { PackState.Ready -> { earWanted = null; prefs.setHearing(h) }; is PackState.Failed, PackState.Missing -> earWanted = null; else -> Unit }
  }
  DisposableEffect(Unit) { onDispose { sample?.cancel() } }

  VoiceSettingsContent(
    voice, playing, packs, offline = Voice.offlineWorks, sizeText = { Formatter.formatShortFileSize(context, it) }, speed, handsFree, onPhone.takeIf { Ear.offlinePossible(context) }, times, icon, snackbar,
    onVoice = { v -> if (v.pack == null || packs[v.pack] == PackState.Ready) choose(v) else { out.files.download(v.pack); wanted = v.id } },
    onCancel = { out.files.cancel(it) }, onRemove = { removing = it }, onSpeed = { asking = true }, onHandsFree = prefs::setHandsFree, onHearOnPhone = prefs::setHearOnPhone, onTimes = prefs::setVoiceTimes,
    onIcon = { VoiceIcon.show(context, it); icon = it }, back = back,
    ears = if (TinyAsr.there) Ears(hearing, ears, container.earFiles::missing,
      onPick = { h -> if (ears[h] == PackState.Ready) prefs.setHearing(h) else { container.earFiles.download(h); earWanted = h.id } },
      onCancel = container.earFiles::cancel, onRemove = { earRemoving = it }) else null,
    look = look, onLook = prefs::setVoiceLook, button = button, onButton = prefs::setVoiceButton,
    home = chats.firstOrNull { it.id == homeId }?.title ?: LAST, onHome = { choosingHome = true },
  )
  if (asking) ChoiceDialog("Speaking speed", Speeds.map { it.first }, speed, ::speedName, { asking = false }, onPick = prefs::setVoiceSpeed)
  if (choosingHome) ChoiceDialog("Chat to open", listOf<String?>(null) + chats.map { it.id }, homeId?.takeIf { h -> chats.any { it.id == h } }, { id -> chats.firstOrNull { it.id == id }?.title ?: LAST }, { choosingHome = false }, onPick = prefs::setVoiceHome)
  earRemoving?.let { h ->
    ConfirmDialog("Remove ${h.title}?", "This frees space on this phone. You can download it again at any time.", "Remove", { earRemoving = null }) {
      if (h.languages.keys.any { it in hearing.languages }) prefs.setHearing(Hearing.Phone)
      container.ownEar.rest(); container.earFiles.remove(h)
    }
  }
  removing?.let { p ->
    val several = Voice.entries.count { it.pack == p } > 1
    ConfirmDialog(if (several) "Remove the ${p.name} voices?" else "Remove ${p.name}?", (if (several) "They share one download and go together. " else "") + "This frees space on this phone. You can download again at any time.", "Remove", { removing = null }) {
      sample?.cancel()
      if (voice.pack == p) prefs.setVoice(Voice.Phone)
      scope.launch { out.remove(p) }
    }
  }
}

/** The choices for listening; not there when this build or phone has no TinyASR. */
internal class Ears(
  val chosen: Hearing, val states: Map<Hearing, PackState>, val missing: (Hearing) -> Long, val onPick: (Hearing) -> Unit, val onCancel: () -> Unit, val onRemove: (Hearing) -> Unit,
)

@Composable
internal fun VoiceSettingsContent(
  voice: Voice, playing: Voice?, packs: Map<VoicePack, PackState>, offline: Boolean, sizeText: (Long) -> String, speed: Float, handsFree: Boolean, onPhone: Boolean?, times: Boolean, icon: Boolean,
  snackbar: SnackbarHostState?, onVoice: (Voice) -> Unit, onCancel: (VoicePack) -> Unit, onRemove: (VoicePack) -> Unit, onSpeed: () -> Unit, onHandsFree: (Boolean) -> Unit,
  onHearOnPhone: (Boolean) -> Unit, onTimes: (Boolean) -> Unit, onIcon: (Boolean) -> Unit, back: () -> Unit, ears: Ears? = null, look: VoiceLook = VoiceLook.Galaxy, onLook: (VoiceLook) -> Unit = {}, button: Boolean = true, onButton: (Boolean) -> Unit = {},
  home: String = LAST, onHome: () -> Unit = {},
) = LwScreen(title = "Voice settings", back = back, snackbar = snackbar) {
  SettingSection("Theme") { Looks(look, onLook) }
  Text(
    if (offline) "Tap a voice to hear it and use it. The voices are made on this phone, so what they say goes nowhere." else "This phone can only use its own voice.",
    style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft, modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.s),
  )
  VoiceGroup.entries.filter { offline || it == VoiceGroup.Phone }.forEach { g ->
    SettingSection(g.title) {
      Voice.entries.filter { it.group == g }.forEach { v ->
        val s = v.pack?.let { packs[it] } ?: PackState.Ready
        PackRow(
          v.title, v.detail, v.pack?.let { sizeText(it.bytes) }, s, selected = v == voice && s == PackState.Ready, playing = v == playing,
          { onVoice(v) }, { v.pack?.let(onCancel) }, v.pack?.let { { onRemove(it) } },
        )
      }
    }
  }
  ears?.let { e ->
    val busy = e.states.values.any { it is PackState.Downloading }
    SettingSection("Listening") {
      Hearing.entries.forEach { h ->
        val s = e.states[h] ?: PackState.Missing
        PackRow(
          h.title, h.detail, sizeText(e.missing(h)), s, selected = h == e.chosen && s == PackState.Ready, playing = false,
          { if (s == PackState.Ready || !busy) e.onPick(h) }, e.onCancel, if (h.languages.size == 1) ({ e.onRemove(h) }) else null,
        )
      }
    }
  }
  SettingSection("Talking") {
    SettingItem("Speaking speed", LwIcons.Timer, value = speedName(speed), onClick = onSpeed)
    SettingSwitch("Hands-free", LwIcons.Refresh, handsFree, onHandsFree, detail = "Listens again after each answer")
    onPhone?.takeIf { ears == null || ears.chosen == Hearing.Phone }?.let { SettingSwitch("Understand me on this phone only", LwIcons.LockOutline, it, onHearOnPhone, detail = "Off: Android may send your speech to Google to turn it into text") }
    SettingSwitch("Show how long answers take", LwIcons.Schedule, times, onTimes)
  }
  SettingSection("Opening") {
    SettingItem("Chat to open", LwIcons.Forum, value = home, onClick = onHome)
    SettingSwitch("Button on the Chats page", LwIcons.MicFill, button, onButton, detail = "Across from New chat")
    SettingSwitch("Own icon in the app list", LwIcons.Home, icon, onIcon, detail = "“LinkWell Voice” opens voice mode directly")
  }
}

/** The looks of the voice page as small resting circles. */
@Composable
private fun Looks(chosen: VoiceLook, pick: (VoiceLook) -> Unit) = Row(
  Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.m, vertical = Space.s).selectableGroup(), horizontalArrangement = Arrangement.SpaceEvenly,
) {
  val c = LinkWellTheme.colors
  val rest = remember { Pulse(7f) }
  VoiceLook.entries.forEach { l ->
    val scene = remember(l) { sceneOf(l) }
    Column(Modifier.clip(Corners.control).selectable(l == chosen, role = Role.RadioButton) { pick(l) }.padding(horizontal = 6.dp, vertical = Space.s), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Canvas(Modifier.size(54.dp).border(if (l == chosen) 3.dp else 1.dp, if (l == chosen) c.ink else c.line, Corners.round).clip(Corners.round)) {
        drawRect(Brush.verticalGradient(listOf(l.top, l.bottom))); with(scene) { orb(rest, size.minDimension * 0.42f) }
      }
      Text(l.title, style = MaterialTheme.typography.labelMedium, color = if (l == chosen) c.ink else c.inkSoft, maxLines = 1)
    }
  }
}

@Composable
private fun PackRow(title: String, detail: String, size: String?, s: PackState, selected: Boolean, playing: Boolean, onClick: () -> Unit, onCancel: () -> Unit, onRemove: (() -> Unit)?) {
  val state = when (s) {
    PackState.Ready -> if (playing) "Playing a sample" else if (selected) "In use" else null
    PackState.Missing -> size?.let { "Tap to download, $it" }
    is PackState.Downloading -> "Downloading, ${(s.progress * 100).toInt()}% of $size"
    PackState.Unpacking -> "Getting it ready. This takes a minute or two"
    is PackState.Failed -> s.message
  }
  LwRow(
    title, listOfNotNull(detail, state).joinToString("\n"), subtitleLines = 4,
    leading = { androidx.compose.material3.RadioButton(selected, null) },
    trailing = when {
      s is PackState.Downloading -> ({ LwIconButton(LwIcons.Close, "Stop the download", onCancel) })
      s == PackState.Unpacking || playing -> ({ Spinner() })
      s == PackState.Ready && onRemove != null -> ({ LwIconButton(LwIcons.Delete, "Remove $title", onRemove, tint = LinkWellTheme.colors.inkSoft) })
      else -> null
    },
    onClick = if (s is PackState.Downloading || s == PackState.Unpacking) null else onClick,
  )
}
