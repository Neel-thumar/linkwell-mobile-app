package com.linkwell.app.ui.terminal

import android.app.Activity
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.R
import com.linkwell.app.app
import com.linkwell.app.ui.common.rememberPaste
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.lock.LockAnswer
import com.linkwell.app.ui.lock.rememberLockQuestion
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.SystemBarIcons
import com.linkwell.core.terminal.TerminalInfo
import kotlinx.coroutines.launch
import org.connectbot.terminal.ModifierManager
import org.connectbot.terminal.Terminal

private const val ASK_AGAIN_MS = 5 * 60_000L

/** "vim" is more telling than "Terminal 2", a name given by the user more than both. */
internal fun titleOf(t: TerminalInfo, index: Int): String = t.name.ifBlank { "${index + 1}: ${t.running.ifBlank { "shell" }}" }

/** The terminals of one computer. Asks for the phone's lock first: whoever holds the phone could otherwise use the computer. */
@Composable
fun TerminalScreen(id: String, back: () -> Unit) {
  var open by rememberSaveable { mutableStateOf(false) }
  var refused by rememberSaveable { mutableStateOf<String?>(null) }
  val ask = rememberLockQuestion { a ->
    when (a) {
      LockAnswer.Yes -> open = true
      LockAnswer.No -> refused = "Unlock to use your computer's terminal."
      LockAnswer.CannotAsk -> refused = "Set a screen lock on this phone first. Without one, anyone holding it could use your computer."
    }
  }
  // Away for long: ask again. The shells go on meanwhile.
  var left by rememberSaveable { mutableLongStateOf(0L) }
  LifecycleStartEffect(Unit) {
    if (left != 0L && SystemClock.elapsedRealtime() - left > ASK_AGAIN_MS) { open = false; refused = null }
    onStopOrDispose { left = SystemClock.elapsedRealtime() }
  }
  if (open) {
    val container = LocalContext.current.app.container
    SecureWindow()
    Terminals(viewModel(key = "terminal-$id") { TerminalModel(TerminalModel.Paired(container, id)) }, back)
    return
  }
  val question = { ask("Open the terminal", "It gives full control of your computer") }
  LaunchedEffect(Unit) { if (refused == null) question() }
  LwScreen(title = "Terminal", back = back) {
    refused?.let { why -> EmptyState("Locked", why, actions = { ButtonStack { LwButton("Unlock", question, Modifier.fillMaxWidth()) } }) }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Terminals(model: TerminalModel, back: () -> Unit) {
  val context = LocalContext.current
  val owner = LocalLifecycleOwner.current
  LaunchedEffect(model) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.stay() } }
  SystemBarIcons(dark = false)

  val name by model.name.collectAsStateWithLifecycle()
  val state by model.state.collectAsStateWithLifecycle()
  val all by model.terminals.collectAsStateWithLifecycle()
  val front by model.front.collectAsStateWithLifecycle()
  val mods = remember { StickyKeys() }
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  var menuFor by remember { mutableStateOf<TerminalInfo?>(null) }
  var renaming by remember { mutableStateOf<TerminalInfo?>(null) }
  var killing by remember { mutableStateOf<TerminalInfo?>(null) }
  // The phone's own "monospace" is not one on every phone (OPPO draws its proportional font).
  val font = remember { ResourcesCompat.getFont(context, R.font.atkinson_mono) }
  val paste = rememberPaste { model.send(it) }

  val cramped = LocalConfiguration.current.screenHeightDp < 480 && WindowInsets.isImeVisible

  Box(Modifier.fillMaxSize().background(TerminalPaper)) {
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
      // On its side the keyboard leaves about four lines: they belong to the terminal.
      if (!cramped) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          LwIconButton(LwIcons.ArrowBack, "Back", back, tint = TerminalInk)
          Text(name, color = TerminalInk, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
          LwIconButton(LwIcons.Add, "New terminal", {
            if (all.size < TerminalModel.MOST) model.new() else scope.launch { snackbar.showSnackbar("${TerminalModel.MOST} terminals are open. End one first.") }
          }, tint = TerminalInk, enabled = state == LineState.Ready)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
          all.forEachIndexed { i, t ->
            val on = t.id == front
            Row(Modifier.background(if (on) KeyPaper else TerminalPaper), verticalAlignment = Alignment.CenterVertically) {
              Text(
                titleOf(t, i), color = if (on) Amber else TerminalInk, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp).clickable(role = Role.Tab) { if (on) menuFor = t else model.pick(t.id) }.padding(start = 14.dp, end = if (on) 2.dp else 14.dp, top = 14.dp, bottom = 14.dp),
              )
              if (on) LwIconButton(LwIcons.Close, "End ${titleOf(t, i)}", { killing = t }, tint = TerminalInk)
            }
          }
        }
      }
      when (val s = state) {
        LineState.Ready -> Unit
        LineState.Connecting -> Line("Connecting…")
        is LineState.Waiting -> Line(s.why)
        is LineState.Stopped -> Line(s.why)
      }
      Box(Modifier.weight(1f).fillMaxWidth()) {
        model.screen?.let { em ->
          key(em) {
            val face = font ?: android.graphics.Typeface.MONOSPACE
            val whole = model.computerSize.takeIf { model.following }
            ZoomedScreen(whole, face) { modifier, biggest ->
              Terminal(
                em, modifier, typeface = face, initialFontSize = 12.sp,
                minFontSize = if (whole != null) SMALLEST_SP.sp else 6.sp, maxFontSize = biggest,
                backgroundColor = TerminalPaper, foregroundColor = TerminalInk, keyboardEnabled = state == LineState.Ready, modifierManager = mods,
                forcedSize = whole?.let { it.rows to it.cols },
              )
            }
          }
        }
      }
      // Two sizes to choose from: the computer has a window on it, or started it.
      val twoSizes = model.sized && (model.following || all.any { it.id == front && (it.computer || it.open) })
      KeyRow(model, mods, paste, twoSizes)
    }
    LwSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).imePadding())
  }

  menuFor?.let { t ->
    LwSheet({ menuFor = null }, title = titleOf(t, all.indexOf(t).coerceAtLeast(0))) {
      SheetRow("Rename", LwIcons.Edit, detail = t.folder.ifBlank { null }) { menuFor = null; renaming = t }
      SheetRow("End this terminal", LwIcons.Close, danger = true) { menuFor = null; killing = t }
    }
  }
  renaming?.let { t ->
    InputDialog("Rename terminal", "Name", "Save", { renaming = null }, initial = t.name, allowEmpty = true, maxLength = 40) { name -> runner.run { model.rename(t.id, name.trim()) } }
  }
  killing?.let { t ->
    ConfirmDialog("End this terminal?", "“${t.running.ifBlank { "The shell" }}” is stopped on your computer. What is not saved there is lost.", "End", { killing = null }) {
      runner.run { model.kill(t.id) }
    }
  }
}

private val KeyPaper = Color(0xFF26241E)
private val Amber = Color(0xFFF2B33D)

@Composable
private fun Line(text: String) = Text(text, color = Amber, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp))

/** The keys a phone keyboard does not have. Numbers as libvterm has them. */
@Composable
private fun KeyRow(model: TerminalModel, mods: StickyKeys, paste: () -> Unit, twoSizes: Boolean) {
  fun press(key: Int) { model.screen?.dispatchKey(mods.mask(), key); mods.clearTransients() }
  Row(Modifier.fillMaxWidth().background(KeyPaper).horizontalScroll(rememberScrollState())) {
    // Says what is shown now; a tap changes to the other.
    if (twoSizes) Key(if (model.following) "Computer size" else "Phone size", model.following) { model.otherSize() }
    Key("Esc") { press(4) }
    Key("Tab") { press(2) }
    Key("Ctrl", mods.ctrl) { mods.ctrl = !mods.ctrl }
    Key("Alt", mods.alt) { mods.alt = !mods.alt }
    Key("←") { press(7) }
    Key("↓") { press(6) }
    Key("↑") { press(5) }
    Key("→") { press(8) }
    for (c in "/-|~") Key(c.toString()) { model.screen?.dispatchCharacter(mods.mask(), c.code); mods.clearTransients() }
    Key("Paste") { paste() }
  }
}

@Composable
private fun Key(label: String, on: Boolean = false, tap: () -> Unit) = Box(
  Modifier.background(if (on) Amber else KeyPaper).clickable(role = Role.Button, onClick = tap).defaultMinSize(44.dp, 48.dp).padding(horizontal = 6.dp),
  contentAlignment = Alignment.Center,
) { Text(label, color = if (on) TerminalPaper else TerminalInk, fontSize = 15.sp) }

/** Ctrl and Alt of the key row hold for one key. Bits: 2 = Alt, 4 = Ctrl. */
private class StickyKeys : ModifierManager {
  var ctrl by mutableStateOf(false)
  var alt by mutableStateOf(false)
  fun mask() = (if (alt) 2 else 0) or (if (ctrl) 4 else 0)
  override fun isCtrlActive() = ctrl
  override fun isAltActive() = alt
  override fun isShiftActive() = false
  override fun clearTransients() { ctrl = false; alt = false }
}

/** Passwords and keys appear in terminals: no screenshots, nothing in the list of recent apps. */
@Composable
private fun SecureWindow() {
  val window = (LocalView.current.context as? Activity)?.window ?: return
  DisposableEffect(window) {
    val before = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    onDispose { if (!before) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
  }
}
