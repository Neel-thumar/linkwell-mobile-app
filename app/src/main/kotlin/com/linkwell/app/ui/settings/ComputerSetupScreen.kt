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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.AppContainer
import com.linkwell.app.Session
import com.linkwell.app.app
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.WorkModel
import com.linkwell.app.ui.common.clipOf
import com.linkwell.app.ui.common.clock
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.components.NoticeKind
import com.linkwell.app.ui.theme.*
import com.linkwell.core.account.AccountFlows.ScriptSetup
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds the secrets of one setup, in memory only: after Android ends the app the page starts from the beginning. */
internal class ComputerSetup : WorkModel() {
  var setup by mutableStateOf<ScriptSetup?>(null)
    private set
  /** The newest message there was before the first code: only a list of actions after it says that the computer is connected. */
  var from by mutableLongStateOf(0)
    private set
  var error by mutableStateOf<String?>(null)
    private set

  fun create(session: Session, name: String) = make(::friendlyError, after = { session.engine.refreshChats() }) { session.flows.createScriptChat(name) }

  /** Another code for the computer of [chatId]; chat and key stay. */
  fun renew(container: AppContainer, session: Session, chatId: String) = make {
    if (setup == null) from = container.db.chats().newest(chatId)?.cursor ?: 0
    val chat = container.store.chat(chatId) ?: run { session.engine.refreshChats(); container.store.chat(chatId) } ?: throw HubException.NotFound("chat")
    session.flows.newScriptCode(chat)
  }

  private fun make(problem: (Throwable) -> String = ::codeProblem, after: suspend () -> Unit = {}, block: suspend () -> ScriptSetup) {
    if (busy) return
    error = null
    val made = arrayOfNulls<ScriptSetup>(1)
    work(failed = { error = problem(it) }, done = { setup = made[0] }) {
      made[0] = block()
      AppScope.launch { runCatching { after() } }
    }
  }

  override fun onCleared() { super.onCleared(); setup = null }
}

/** A new code for a known computer: the hub allows three unused ones at a time. */
internal fun codeProblem(e: Throwable): String =
  if (e is HubException.BadRequest) "There are already three unused codes. Wait ten minutes, then make a new one." else friendlyError(e)

/** "Connect a computer": a name, then the four things its script needs. [chatId]: the same for the computer of this chat, again. */
@Composable
fun ComputerSetupScreen(chatId: String?, back: () -> Unit, openChat: (chatId: String) -> Unit) {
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
    if (chatId == null) ComputerNameContent(name, { name = it }, model.busy, model.error, snackbar, onNext = { withAccount { model.create(session, name) } }, back = back)
    else ComputerAgainContent(model.busy, model.error, snackbar, onNext = { withAccount { model.renew(container, session, chatId) } }, back = back)
    return
  }
  var now by remember(setup) { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(setup) { while (now < setup.expiresAt) { delay(1000); now = System.currentTimeMillis() } }
  // The computer's first message is its list of actions.
  val connected by remember(setup.chatId, model.from) {
    container.db.chats().messagesFrom(setup.chatId, model.from + 1).map { list -> list.any { !it.mine && it.raw?.startsWith("{\"k\":\"hello\"") == true } }.distinctUntilChanged()
  }.collectAsStateWithLifecycle(false)
  ComputerStepsContent(
    setup, codeLeftMs = setup.expiresAt - now, connected = connected, opening = runner.busy, making = model.busy, problem = model.error, snackbar = snackbar,
    onCopy = { label, value -> scope.launch { clipboard.setClipEntry(clipOf(label, value, secret = true)); snackbar.showSnackbar("$label copied") } },
    onOpen = {
      runner.run(onDone = { openChat(setup.chatId) }) { if (container.store.chat(setup.chatId) == null) session.engine.refreshChats() }
    },
    onNewCode = { withAccount { model.renew(container, session, setup.chatId) } }, back = back,
  )
}

/** Before a new code for a known computer: making it switches the computer on again, so not without a tap. */
@Composable
internal fun ComputerAgainContent(busy: Boolean, error: String?, snackbar: SnackbarHostState? = null, onNext: () -> Unit, back: () -> Unit) = LwScreen(
  title = "Set up the computer again", back = back, snackbar = snackbar,
  bottom = { SlowNote(busy); LwButton("Make a new code", onNext, Modifier.fillMaxWidth(), busy = busy) },
) {
  PageIntro("Connect it to the same chat", "You get a new one-time code for the script on your computer. The chat, its messages and its key stay the same.")
  error?.let { Notice(it, icon = LwIcons.Error, kind = NoticeKind.Danger) }
}

@Composable
internal fun ComputerNameContent(name: String, onName: (String) -> Unit, busy: Boolean, error: String?, snackbar: SnackbarHostState? = null, onNext: () -> Unit, back: () -> Unit) {
  var asked by remember { mutableStateOf(false) }
  fun next() { asked = true; if (name.isNotBlank() && !busy) onNext() }
  LwScreen(
    title = "Connect a computer", back = back, snackbar = snackbar,
    bottom = { SlowNote(busy); LwButton("Continue", ::next, Modifier.fillMaxWidth(), busy = busy) },
  ) {
    PageIntro("Control your computer from a chat", "You need a script on the computer that works with LinkWell. It gets its own private chat.")
    LwField(
      name, onName, "Name of the computer", Modifier.padding(horizontal = Space.gutter, vertical = Space.m), help = "The chat gets this name.",
      error = error ?: "Type a name first.".takeIf { asked && name.isBlank() }, enabled = !busy, maxLength = 60, onDone = ::next,
    )
  }
}

@Composable
internal fun ComputerStepsContent(
  setup: ScriptSetup, codeLeftMs: Long, connected: Boolean, opening: Boolean, making: Boolean = false, problem: String? = null, snackbar: SnackbarHostState? = null,
  onCopy: (label: String, value: String) -> Unit, onOpen: () -> Unit, onNewCode: () -> Unit, back: () -> Unit,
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
          expired -> "This code is too old. If your computer isn't connected yet, make a new one. The rest stays the same."
          else -> "Works once. Time left: ${clock(codeLeftMs)}. Some scripts call it a pairing code."
        },
      ) {
        when {
          connected -> Unit
          expired -> Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
            LwButton("Make a new code", onNewCode, kind = ButtonKind.Secondary, icon = LwIcons.Refresh, busy = making)
            SlowNote(making)
            problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.danger, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
          }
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
