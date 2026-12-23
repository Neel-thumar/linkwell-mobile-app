package com.linkwell.app.ui.common

import android.content.ActivityNotFoundException
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.lifecycle.ViewModel
import com.linkwell.app.sync.Connection
import com.linkwell.app.ui.components.ConnectionState
import com.linkwell.core.account.ApprovalNeededException
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.NeedsAccountException
import com.linkwell.core.account.OtherServerException
import com.linkwell.core.hub.HubException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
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
fun friendlyError(e: Throwable): String {
  // A known failure may be wrapped in one or more others.
  var cause: Throwable? = e
  repeat(5) {
    cause?.let { c -> known(c)?.let { return it } }
    cause = cause?.cause
  }
  return "Something went wrong. Please try again."
}

private const val NO_CONNECTION = "Couldn't connect. Check your internet, or try again in a minute."

private fun known(e: Throwable): String? = when (e) {
  is HubException.Network -> NO_CONNECTION
  is HubException.Server -> "LinkWell has a problem right now. Try again in a minute."
  is HubException.RateLimited -> "Too many tries. Wait ${waitTime(e.retryAfterSeconds)} and try again."
  is HubException.Unauthorized -> "Please sign in again."
  is HubException.NotFound, is HubException.Gone -> "This isn't available anymore."
  is HubException.Forbidden -> "You're not allowed to do that here."
  is NeedsAccountException -> "This phone needs your password for that."
  is DifferentAccountException -> "That belongs to a different account. Nothing was changed."
  is OtherServerException -> "This code belongs to a different LinkWell. It doesn't work with your account."
  is ApprovalNeededException -> "Your request was sent. The group's owner has to say yes first."
  is UnknownHostException, is ConnectException, is SocketTimeoutException -> NO_CONNECTION
  is ActivityNotFoundException -> "No app on this phone can do that."
  else -> when {
    // Only looked at, never shown.
    e is IOException && e.message?.contains("ENOSPC") == true -> "This phone is full. Make some room and try again."
    // Google's code scanner, for example while Play services still downloads it.
    e.javaClass.simpleName == "MlKitException" -> "The scanner couldn't open. Try again in a minute."
    else -> null
  }
}

private fun waitTime(seconds: Long): String {
  val s = seconds.coerceIn(1, 86_400).toInt()
  return if (s < 90) plural(s, "second") else plural((s + 59) / 60, "minute")
}

/**
 * Runs one piece of work at a time in [AppScope], so it finishes even if the screen is left. While it runs [busy] is true:
 * give it to the button (`busy = runner.busy`) so a second tap is visibly impossible, never silently ignored.
 * With several buttons on a page pass a [run] `tag` and use `busy = runner.isBusy("leave")`, `enabled = !runner.busy`.
 * Failures go to `onError` when given and it returns true (shown in a field or on the page), else to the snackbar.
 * `onDone` is for the screen (go on, say it worked) and is skipped when the person has left it, so finished work never pulls
 * them away from where they are now. What must happen in any case belongs in `block`.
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
        // In the screen's scope: does nothing once the screen is gone.
        ui.launch { result.onSuccess { onDone() }.onFailure { e -> if (onError?.invoke(e) != true) snackbar.showSnackbar(friendlyError(e)) } }
      }
    }
  }
}

@Composable
fun rememberRunner(snackbar: SnackbarHostState): Runner {
  val scope = rememberCoroutineScope()
  return remember(snackbar, scope) { Runner(snackbar, scope) }
}

/**
 * For pages whose input or work must survive turning the phone, but must not reach Android's saved state (passwords, links with
 * secrets): keep them in a subclass. One piece of work at a time, in [AppScope]; [work]'s `done` and `failed` run on the main
 * thread, and not at all once the page was left for good.
 */
abstract class WorkModel : ViewModel() {
  var busy by mutableStateOf(false)
    private set
  private var left = false

  protected fun work(failed: (Throwable) -> Unit, done: () -> Unit = {}, block: suspend () -> Unit) {
    if (busy) return
    busy = true
    AppScope.launch {
      val result = runCatching { block() }
      withContext(Dispatchers.Main) {
        busy = false
        if (!left) result.onSuccess { done() }.onFailure(failed)
      }
    }
  }

  override fun onCleared() { left = true }
}

/** For a Paste button: reads the clipboard only when called, and hands over its text ("" when there is none). */
@Composable
fun rememberPaste(onText: (String) -> Unit): () -> Unit {
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()
  val give by rememberUpdatedState(onText)
  return remember(clipboard, scope) {
    { scope.launch { give(runCatching { clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() }.getOrNull().orEmpty().trim()) } }
  }
}

/** Patterns are slow to build and times are drawn in every list row; made again only when the phone's language changes. */
private class TimeFormats(val locale: Locale) {
  val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", locale)
  val weekday: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", locale)
  val day: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", locale)
}

@Volatile private var lastFormats: TimeFormats? = null
private fun formats(): TimeFormats {
  val locale = Locale.getDefault()
  return lastFormats?.takeIf { it.locale == locale } ?: TimeFormats(locale).also { lastFormats = it }
}

private fun local(iso: String?): ZonedDateTime? = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }?.atZone(ZoneId.systemDefault())

/** "14:05" today, "Mon" this week, else "12 Dec". */
fun shortTime(iso: String?): String {
  val z = local(iso) ?: return ""
  val f = formats()
  val days = ChronoUnit.DAYS.between(z.toLocalDate(), LocalDate.now(z.zone))
  return z.format(when { days == 0L -> f.clock; days in -6..6 -> f.weekday; else -> f.day })
}

/** "14:05". */
fun clockTime(iso: String): String = local(iso)?.format(formats().clock).orEmpty()

/** "today at 14:05", "tomorrow at 14:05", "25 Dec at 14:05"; empty when [iso] is no time. */
fun dayAndTime(iso: String, now: Instant = Instant.now()): String {
  val z = local(iso) ?: return ""
  val f = formats()
  val day = when (ChronoUnit.DAYS.between(now.atZone(z.zone).toLocalDate(), z.toLocalDate())) { 0L -> "today"; 1L -> "tomorrow"; -1L -> "yesterday"; else -> z.format(f.day) }
  return "$day at ${z.format(f.clock)}"
}

/** "1 message", "3 messages". */
fun plural(n: Int, word: String): String = "$n $word" + if (n == 1) "" else "s"
