package com.linkwell.app.ui.common

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.linkwell.app.sync.Connection
import com.linkwell.app.ui.components.ConnectionState
import com.linkwell.core.account.NeedsAccountException
import com.linkwell.core.hub.HubException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Work that must finish even if the user leaves the screen (sending, creating a chat). */
val AppScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** What the home line shows for the sync state. */
val Connection.line: ConnectionState
  get() = when (this) {
    Connection.CONNECTED, Connection.QUIET -> ConnectionState.Fine
    Connection.CONNECTING -> ConnectionState.Connecting
    Connection.WAKING -> ConnectionState.WakingUp
    Connection.CANT_CONNECT -> ConnectionState.CannotConnect
    Connection.NO_INTERNET -> ConnectionState.NoInternet
  }

/**
 * Words a person understands, for any failure (spec: redesign-behaviour.md, sections 5 and 6). Never the exception's own text.
 * A screen that knows more (sign-in, a scanned code, a file) says it itself and uses this for the rest.
 */
fun friendlyError(e: Throwable): String = when (e) {
  is HubException.Network -> "Couldn't connect. Check your internet, or try again in a minute."
  is HubException.Server -> "LinkWell has a problem right now. Try again in a minute."
  is HubException.RateLimited -> "Too many tries. Wait ${plural(e.retryAfterSeconds.toInt().coerceAtLeast(1), "second")} and try again."
  is HubException.Unauthorized -> "Please sign in again."
  is HubException.NotFound -> "This isn't available anymore."
  is HubException.Forbidden -> "You're not allowed to do that here."
  is NeedsAccountException -> "This phone needs your password for that."
  else -> "Something went wrong. Please try again."
}

/**
 * Runs one piece of work at a time in [AppScope], so it finishes even if the screen is left. While it runs [busy] is true:
 * give it to the button (`busy = runner.busy`) so a second tap is visibly impossible, never silently ignored.
 * With several buttons on a page pass a [run] `tag` and use `busy = runner.isBusy("leave")`, `enabled = !runner.busy`.
 * Failures go to `onError` when given and it returns true (shown in a field or on the page), else to the snackbar.
 */
class Runner(private val snackbar: SnackbarHostState, private val ui: CoroutineScope) {
  var busy by mutableStateOf(false)
    private set
  private var tag by mutableStateOf<Any?>(null)
  fun isBusy(tag: Any): Boolean = busy && this.tag == tag

  fun run(onDone: suspend () -> Unit = {}, tag: Any? = null, onError: ((Throwable) -> Boolean)? = null, block: suspend () -> Unit) {
    if (busy) return
    busy = true
    this.tag = tag
    AppScope.launch {
      val result = runCatching { block() }
      withContext(Dispatchers.Main) {
        busy = false
        result.onSuccess { onDone() }.onFailure { e -> if (onError?.invoke(e) != true) ui.launch { snackbar.showSnackbar(friendlyError(e)) } }
      }
    }
  }
}

@Composable
fun rememberRunner(snackbar: SnackbarHostState): Runner {
  val scope = rememberCoroutineScope()
  return remember(snackbar) { Runner(snackbar, scope) }
}

/** "14:05" today, "Mon" this week, else "12 Dec". */
fun shortTime(iso: String?): String {
  val t = iso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return ""
  val z = t.atZone(ZoneId.systemDefault())
  val now = Instant.now().atZone(ZoneId.systemDefault())
  val days = ChronoUnit.DAYS.between(z.toLocalDate(), now.toLocalDate())
  return when {
    days == 0L -> z.format(DateTimeFormatter.ofPattern("HH:mm"))
    days < 7 -> z.format(DateTimeFormatter.ofPattern("EEE"))
    else -> z.format(DateTimeFormatter.ofPattern("d MMM"))
  }
}

fun clockTime(iso: String): String =
  runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm")) }.getOrDefault("")

/** "1 message", "3 messages". */
fun plural(n: Int, word: String): String = "$n $word" + if (n == 1) "" else "s"
