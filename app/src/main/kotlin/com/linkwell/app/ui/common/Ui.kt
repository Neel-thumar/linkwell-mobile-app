package com.linkwell.app.ui.common

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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

/** Words a person understands, for any failure. */
fun friendlyError(e: Throwable): String = when (e) {
  is HubException.Network -> "Can't reach the server. It may be waking up (up to a minute) or you're offline."
  is HubException.Unauthorized -> "Signed out or wrong username/password."
  is HubException.RateLimited -> "Too many tries. Wait ${e.retryAfterSeconds} seconds."
  is HubException.NotFound -> "Not found, or you no longer have access."
  is HubException.BadRequest -> e.message?.takeIf { it != "Bad request." } ?: "That link or input isn't valid (it may be used up or expired)."
  is HubException.Forbidden -> e.message ?: "Not allowed."
  is HubException.Server -> "Server problem (${e.status}). Try again shortly."
  is NeedsAccountException -> e.message!!
  else -> e.message ?: "Something went wrong."
}

/** Runs [block] in [AppScope]; shows failures in [snackbar]. [busy] is true while it runs. */
class Runner(private val snackbar: SnackbarHostState, private val ui: CoroutineScope) {
  var busy by mutableStateOf(false)
    private set

  fun run(onDone: suspend () -> Unit = {}, block: suspend () -> Unit) {
    if (busy) return
    busy = true
    AppScope.launch {
      val result = runCatching { block() }
      withContext(Dispatchers.Main) {
        busy = false
        result.onSuccess { onDone() }.onFailure { e -> ui.launch { snackbar.showSnackbar(friendlyError(e)) } }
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
