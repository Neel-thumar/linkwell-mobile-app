package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.Session
import com.linkwell.app.app
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.core.account.AccountFlows.ScriptSetup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The one-time code lives this long on the server. */
private const val CODE_LIFE_MS = 10 * 60_000L

/** Holds the secrets of one setup, in memory only: after Android ends the app the page starts at the name again. */
internal class ComputerSetup : ViewModel() {
  var setup by mutableStateOf<ScriptSetup?>(null)
    private set
  var codeEndsAt by mutableLongStateOf(0L)
    private set
  var working by mutableStateOf(false)
    private set
  var error by mutableStateOf<String?>(null)
    private set

  fun create(session: Session, name: String) {
    if (working) return
    working = true
    error = null
    // Counted from before the request, so the page never promises more time than there is.
    val asked = System.currentTimeMillis()
    AppScope.launch {
      val made = runCatching { session.flows.createScriptChat(name) }
      withContext(Dispatchers.Main) {
        working = false
        made.onSuccess { setup = it; codeEndsAt = asked + CODE_LIFE_MS }.onFailure { error = friendlyError(it) }
      }
      if (made.isSuccess) runCatching { session.engine.refreshChats() }
    }
  }

  fun startAgain() { setup = null; error = null }

  override fun onCleared() { setup = null }
}

/** "Connect a computer": a name, then the four things its script needs. */
@Composable
fun ComputerSetupScreen(back: () -> Unit, openChat: (chatId: String) -> Unit) {
  val container = LocalContext.current.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val model = viewModel { ComputerSetup() }
  val snackbar = remember { SnackbarHostState() }
  val withAccount = rememberAccountGate(snackbar)
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  val clipboard = LocalClipboard.current
  var name by rememberSaveable { mutableStateOf("My computer") }
  val setup = model.setup
  if (setup == null) {
    ComputerNameContent(name, { name = it }, model.working, model.error, snackbar, onNext = { withAccount { model.create(session, name) } }, back = back)
    return
  }
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(model.codeEndsAt) { while (now < model.codeEndsAt) { delay(1000); now = System.currentTimeMillis() } }
  // The computer's first message is its list of actions.
  val hello by remember(setup.chatId) { container.db.chats().latestHello(setup.chatId) }.collectAsStateWithLifecycle(null)
  ComputerStepsContent(
    setup, codeLeftMs = model.codeEndsAt - now, connected = hello != null, opening = runner.busy, snackbar = snackbar,
    onCopy = { label, value -> scope.launch { clipboard.setClipEntry(sensitiveClip(label, value)); snackbar.showSnackbar("$label copied") } },
    onOpen = {
      runner.run(onDone = { openChat(setup.chatId) }) { if (container.store.chat(setup.chatId) == null) session.engine.refreshChats() }
    },
    onStartAgain = model::startAgain, back = back,
  )
}

@Composable
internal fun ComputerNameContent(name: String, onName: (String) -> Unit, busy: Boolean, error: String?, snackbar: SnackbarHostState? = null, onNext: () -> Unit, back: () -> Unit) = LwScreen(
  title = "Connect a computer", back = back, snackbar = snackbar,
  bottom = { SlowNote(busy); LwButton("Continue", onNext, Modifier.fillMaxWidth(), enabled = name.isNotBlank(), busy = busy) },
) {
  PageIntro("Control your computer from a chat", "You need a script on the computer that works with LinkWell. It gets its own private chat.")
  LwField(
    name, onName, "Name of the computer", Modifier.padding(horizontal = Space.gutter, vertical = Space.m), help = "The chat gets this name.", error = error, enabled = !busy,
    maxLength = 60, onDone = { if (name.isNotBlank() && !busy) onNext() },
  )
}

/** "9:41" */
internal fun countdown(ms: Long): String = (ms.coerceAtLeast(0) / 1000).let { "%d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60) }

@Composable
internal fun ComputerStepsContent(
  setup: ScriptSetup, codeLeftMs: Long, connected: Boolean, opening: Boolean, snackbar: SnackbarHostState? = null,
  onCopy: (label: String, value: String) -> Unit, onOpen: () -> Unit, onStartAgain: () -> Unit, back: () -> Unit,
) = LwScreen(
  title = "Connect ${setup.title}", back = back, snackbar = snackbar,
  bottom = { LwButton("Open chat", onOpen, Modifier.fillMaxWidth(), if (connected) ButtonKind.Primary else ButtonKind.Secondary, LwIcons.ChatBubble, busy = opening) },
) {
  val expired = codeLeftMs <= 0
  if (connected) Notice("Its buttons are in the chat, above the message box.", title = "${setup.title} is connected", icon = LwIcons.CheckCircle)
  else PageIntro("Put these into your script", "Keep this page open until your computer is connected. The one-time code is shown only here.")
  NumberedSteps(
    listOf(
      Step("Server address") { Value(setup.server) { onCopy("Server address", setup.server) } },
      Step(
        "One-time code",
        when {
          connected -> "Used. You don't need it anymore."
          expired -> "This code is too old. If your computer isn't connected yet, start again. You can delete this chat in Chat info."
          else -> "Works once, for ${countdown(codeLeftMs)} more. Some scripts call it a pairing code."
        },
      ) {
        when {
          connected -> Unit
          expired -> LwButton("Start again", onStartAgain, kind = ButtonKind.Secondary, icon = LwIcons.Refresh)
          else -> Value(setup.pairingCode, big = true) { onCopy("One-time code", setup.pairingCode) }
        }
      },
      Step("Chat key", "Anyone with this key can read this chat. Take it from here, never from a message.") { SecretValue(setup.key) { onCopy("Chat key", setup.key) } },
      Step("This phone's id", "Add it to the script's list of allowed phones. Then only this phone can give it commands.") { Value(setup.phoneDeviceId) { onCopy("Phone id", setup.phoneDeviceId) } },
    ),
    Modifier.padding(vertical = Space.m), done = if (connected) 4 else 0,
  )
  Explain("You can see or change the chat key later: Chat info, then Privacy, then Advanced.", Modifier.padding(horizontal = Space.gutter, vertical = Space.s))
}

@Composable
private fun Mono(text: String, style: TextStyle = MonoStyle) = Text(text, style = style, color = LinkWellTheme.colors.ink)

@Composable
private fun Value(text: String, big: Boolean = false, onCopy: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
  Mono(text, if (big) MaterialTheme.typography.headlineSmall.copy(fontFamily = AtkinsonMono) else MonoStyle)
  LwButton("Copy", onCopy, kind = ButtonKind.Secondary, icon = LwIcons.Copy)
}

@Composable
private fun SecretValue(text: String, onCopy: () -> Unit) {
  var shown by remember { mutableStateOf(false) }
  Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
    if (shown) Mono(text)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
      LwButton("Copy", onCopy, kind = ButtonKind.Secondary, icon = LwIcons.Copy)
      LwButton(if (shown) "Hide" else "Show", { shown = !shown }, kind = ButtonKind.Text, icon = if (shown) LwIcons.VisibilityOff else LwIcons.Visibility)
    }
  }
}
