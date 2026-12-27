package com.linkwell.app.ui.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.linkwell.app.AppContainer
import com.linkwell.app.data.TerminalKey
import com.linkwell.core.terminal.TerminalInfo
import com.linkwell.core.terminal.TerminalLine
import com.linkwell.core.terminal.TerminalProblem
import com.linkwell.core.terminal.TerminalShell
import com.linkwell.core.terminal.TerminalSize
import com.linkwell.core.terminal.wake
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory

internal val TerminalInk = Color(0xFFE8E6E3)
internal val TerminalPaper = Color.Black

internal sealed interface LineState {
  data object Connecting : LineState
  data object Ready : LineState
  /** Trying again by itself. */
  data class Waiting(val why: String) : LineState
  /** Trying again makes no sense until the user does something. */
  data class Stopped(val why: String) : LineState
}

/**
 * The terminals of one computer: one line, one shell of it in front. Shells live on the computer; leaving the screen only
 * lets go of them. The one in front is replayed by the computer when we return to it.
 */
internal class TerminalModel(private val way: Way) : ViewModel() {
  /** How to reach the computer. */
  interface Way {
    /** Its name, or null when this phone no longer has it. */
    suspend fun name(): String?
    suspend fun connect(): TerminalLine
  }

  val name = MutableStateFlow("")
  val state = MutableStateFlow<LineState>(LineState.Connecting)
  val terminals = MutableStateFlow<List<TerminalInfo>>(emptyList())
  private val _front = MutableStateFlow<String?>(null)
  val front: StateFlow<String?> = _front
  /** One screen per terminal: what one program did to it (colours, alternate screen) must not reach the next. */
  var screen by mutableStateOf<TerminalEmulator?>(null)
    private set

  private var line: TerminalLine? = null
  private var shell: TerminalShell? = null
  private var typed = Channel<ByteArray>(Channel.UNLIMITED)
  private var size = 80 to 24

  /** The terminal's size as the computer says it; null until then, or from a computer that does not. */
  var computerSize by mutableStateOf<TerminalSize?>(null)
    private set
  /** Shown at the computer's size, not the phone's. */
  var following by mutableStateOf(false)
    private set
  /** The computer says sizes, so this phone can follow them. */
  var sized by mutableStateOf(false)
    private set
  private val chosen = mutableMapOf<String, Boolean>()

  /** Between the computer's size and the phone's. */
  fun otherSize() {
    val t = _front.value ?: return
    val s = shell ?: return
    following = !following
    chosen[t] = following
    // Back to the phone's size: the screen takes the phone's size by itself and says so through onResize.
    if (following) viewModelScope.launch { runCatching { s.follow() } }
  }

  /** Runs while the screen is visible and unlocked. */
  suspend fun stay() {
    val called = withContext(Dispatchers.IO) { way.name() }
    name.value = called.orEmpty()
    if (called == null) { state.value = LineState.Stopped("This computer is no longer on this phone."); return }
    var wait = 1_000L
    while (true) {
      state.value = LineState.Connecting
      try {
        connected { wait = 1_000L }
        state.value = LineState.Waiting("The connection was lost. Trying again…")
      } catch (e: CancellationException) {
        throw e
      } catch (e: TerminalProblem.OtherComputer) {
        state.value = LineState.Stopped("This is not the computer you connected. If you set it up again, remove it here and scan its new code.")
        return
      } catch (e: TerminalProblem.NotTrusted) {
        state.value = LineState.Stopped("The computer has removed this phone. Run “linkwell pair” on it and scan the code.")
        return
      } catch (e: Exception) {
        state.value = LineState.Waiting("The computer doesn't answer. Is it on and online? Trying again…")
      }
      delay(wait)
      wait = (wait * 2).coerceAtMost(15_000)
    }
  }

  private suspend fun connected(onReady: () -> Unit) = coroutineScope {
    val l = withContext(Dispatchers.IO) { way.connect() }
    try {
      line = l
      terminals.value = l.list()
      if (terminals.value.none { it.id == _front.value }) _front.value = terminals.value.lastOrNull()?.id ?: newId()
      onReady()
      // Ends (by exception) with the line: the list is asked every few seconds, and a dead line answers with an error.
      val watch = async { while (true) { delay(4_000); terminals.value = l.list() } }
      val show = async { _front.collectLatest { t -> if (t != null) show(l, t) } }
      kotlinx.coroutines.selects.select<Unit> { watch.onAwait {}; show.onAwait {} }
    } finally {
      line = null
      withContext(NonCancellable) { runCatching { l.close() } }
    }
  }

  private suspend fun show(l: TerminalLine, t: String) = coroutineScope {
    // What was typed into another terminal, or while there was no line, must not arrive in this one.
    val keys = Channel<ByteArray>(Channel.UNLIMITED)
    typed = keys
    val info = terminals.value.firstOrNull { it.id == t }
    val wantsFollow = info != null && info.cols > 0 && (chosen[t] ?: info.computer)
    following = false
    sized = false
    computerSize = null
    val s = l.open(t, size.first, size.second, wantsFollow)
    try {
      shell = s
      following = wantsFollow && s.sized
      if (s.sized && info != null) computerSize = TerminalSize(info.cols, info.rows).takeIf { info.cols > 0 }
      sized = s.sized
      val start = computerSize.takeIf { following }
      val em = TerminalEmulatorFactory.create(
        initialRows = start?.rows ?: size.second,
        initialCols = start?.cols ?: size.first,
        defaultForeground = TerminalInk, defaultBackground = TerminalPaper,
        onKeyboardInput = { keys.trySend(it) },
        // While following, the screen has the computer's size: that is not this phone's, so it is not sent back.
        onResize = { d -> if (!following) { size = d.columns to d.rows; viewModelScope.launch { runCatching { shell?.resize(d.columns, d.rows) } } } },
      )
      screen = em
      state.value = LineState.Ready
      terminals.value = l.list()
      val writer = launch { for (b in keys) s.write(b) }
      // The screen takes a new size at once, before the program's output for that size arrives.
      val sizes = if (s.sized) launch { s.sizes.collect { computerSize = it; if (following) em.resize(it.rows, it.cols) } } else null
      for (b in s.output) em.writeInput(b)
      writer.cancel()
      sizes?.cancel()
      // Null: the line broke, and the watch in [connected] notices it.
      if (s.exitCode() != null) after(t, l.list())
      else throw TerminalProblem.NotReachable(null)
    } finally {
      shell = null
      withContext(NonCancellable) { runCatching { s.close() } }
    }
  }

  /** [gone] ended: another one comes to the front, or a new one, so that there is always a prompt. */
  private fun after(gone: String, left: List<TerminalInfo>) {
    val rest = left.filter { it.id != gone }
    terminals.value = rest
    if (_front.value == gone) _front.value = rest.lastOrNull()?.id ?: newId()
  }

  fun pick(t: String) { _front.value = t }
  /** The computer allows [MOST]; one more would only be refused. */
  fun new() { if (terminals.value.size < MOST) _front.value = newId() }
  fun send(text: String) { typed.trySend(text.replace("\r\n", "\r").replace('\n', '\r').toByteArray()) }

  suspend fun kill(t: String) { val l = line ?: throw TerminalProblem.NotReachable(null); after(t, l.kill(t)) }
  suspend fun rename(t: String, name: String) { val l = line ?: throw TerminalProblem.NotReachable(null); terminals.value = l.rename(t, name) }

  private fun newId() = "t" + UUID.randomUUID().toString().replace("-", "").take(12)

  /** A paired computer, over the hub. */
  class Paired(private val container: AppContainer, private val id: String) : Way {
    private fun computer() = container.computers.load().firstOrNull { it.id == id }
    override suspend fun name() = computer()?.name
    override suspend fun connect(): TerminalLine = coroutineScope {
      val c = computer() ?: throw TerminalProblem.Broken("Removed")
      val token = container.session.value?.identity?.token ?: throw TerminalProblem.Broken("Signed out")
      launch { wake(http, c) }
      TerminalLine.connect(http, c.at(token), TerminalKey())
    }
  }

  companion object {
    const val MOST = 16
    /** Pings: a phone that changed networks must notice that the old line is dead. */
    val http: OkHttpClient by lazy { OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build() }
  }
}
