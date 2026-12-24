package com.linkwell.app.ui.lock

import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.AppPrefs
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LinkWellMark
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.calls.CallState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App lock state. Locked at process start when the lock is on, and again when the
 * app comes back after [AppPrefs.lockAfter] in the background. Unlocking uses the
 * phone's own biometrics or screen lock (platform BiometricPrompt, no extra library).
 */
class AppLock(private val prefs: AppPrefs) : DefaultLifecycleObserver {
  private val _locked = MutableStateFlow(prefs.appLock.value)
  val locked: StateFlow<Boolean> = _locked.asStateFlow()
  private var stoppedAt = 0L

  /** [screen]: the app without the call page, which can be open for long over the lock screen. */
  fun install(screen: Lifecycle) = screen.addObserver(this)

  private var asked = false

  fun unlock() { _locked.value = false; asked = false }

  /** True once per locking: turning the phone or closing the prompt must not bring it back; the Unlock button does. */
  internal fun mayAskByItself(): Boolean = !asked.also { asked = true }

  override fun onStop(owner: LifecycleOwner) { stoppedAt = SystemClock.elapsedRealtime() }

  override fun onStart(owner: LifecycleOwner) {
    if (!prefs.appLock.value || stoppedAt == 0L) return
    val away = (SystemClock.elapsedRealtime() - stoppedAt) / 1000
    if (away >= prefs.lockAfter.value.seconds) _locked.value = true
  }

  companion object {
    /** The lock needs a screen lock (PIN, pattern, password) on the phone. */
    fun canLock(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
  }
}

/**
 * Shows the lock screen instead of [content] while locked. The content really leaves (its dialogs and sheets would otherwise
 * show above the lock), but its place is kept, so unlocking returns to the same screen: saved state in [place] here, view models
 * in the store that AppContent keeps above this gate. An open dialog or sheet is closed.
 */
@Composable
fun LockGate(content: @Composable () -> Unit) {
  val context = LocalContext.current
  val lock = context.app.lock
  val locked by lock.locked.collectAsStateWithLifecycle()
  val place = rememberSaveableStateHolder()
  if (!locked) { place.SaveableStateProvider("app", content); return }
  // Phone lost its screen lock: the app lock can't work, so don't trap the user.
  if (!AppLock.canLock(context)) { LaunchedEffect(Unit) { lock.unlock() }; return }

  val ask = rememberLockQuestion { answer -> if (answer != LockAnswer.No) lock.unlock() }
  fun unlock() = ask("Unlock LinkWell", "Confirm it's you")
  LaunchedEffect(Unit) { if (lock.mayAskByItself()) unlock() }

  // A call goes on while the app is locked: it can be ended here, but not who it is with.
  val session by context.app.container.session.collectAsStateWithLifecycle()
  val calls = session?.calls
  val state = calls?.state?.collectAsStateWithLifecycle()?.value
  LockedContent(callBehindLock(state), end = { if (state is CallState.Incoming) calls.decline() else calls?.hangUp() }, unlock = ::unlock)
}

internal enum class LockedCall(val text: String, val action: String) {
  Ringing("Someone is calling. Unlock to answer.", "Decline"), On("A call is on. Others can hear you.", "End call")
}

internal fun callBehindLock(state: CallState?): LockedCall? = when (state) {
  is CallState.Incoming -> LockedCall.Ringing
  is CallState.Outgoing, is CallState.Connecting, is CallState.Connected -> LockedCall.On
  is CallState.Ended, CallState.Idle, null -> null
}

@Composable
internal fun LockedContent(call: LockedCall? = null, end: () -> Unit = {}, unlock: () -> Unit) = LwScreen(bottom = {
  call?.let {
    Text(it.text, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.ink, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    LwButton(it.action, end, Modifier.fillMaxWidth(), ButtonKind.Danger, LwIcons.CallEnd)
  }
  LwButton("Unlock", unlock, Modifier.fillMaxWidth(), icon = LwIcons.Fingerprint)
}) {
  Column(Modifier.padding(horizontal = Space.gutter).padding(top = 72.dp), verticalArrangement = Arrangement.spacedBy(Space.xl)) {
    LinkWellMark(88.dp)
    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
      Text("LinkWell is locked", style = MaterialTheme.typography.headlineLarge, color = LinkWellTheme.colors.ink, modifier = Modifier.semantics { heading() })
      Text("Use your fingerprint, face or PIN to open your chats.", style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft)
    }
  }
}

/**
 * After a prompt that ended with [code] (BiometricPrompt.BIOMETRIC_ERROR_*): is the phone's own PIN screen the next try? Not when
 * the person closed it, it timed out or the app went away; then the Unlock button waits. In every other case the prompt itself
 * has trouble (sensor busy or locked, nothing enrolled, vendor errors) and would fail again.
 */
internal fun needsScreenLockCheck(code: Int): Boolean = code !in setOf(3 /* timeout */, 5 /* cancelled */, 10 /* user cancelled */, 13 /* negative button */)

enum class LockAnswer {
  Yes,
  /** Refused, closed, or the question could not be shown this time. */
  No,
  /** This phone has nothing to ask with. */
  CannotAsk,
}

/**
 * Asks for the phone's fingerprint, face or screen lock: call the result with a title and a line of explanation. From Android 10 the
 * system prompt, and when that has trouble (vendor quirks) the phone's own "enter your PIN" page; before that only the page, because
 * the prompt could not offer the PIN. [onAnswer] belongs to the composition: Android may rebuild the screen while the page is open.
 */
@Composable
fun rememberLockQuestion(onAnswer: (LockAnswer) -> Unit): (title: String, detail: String) -> Unit {
  val context = LocalContext.current
  val answer by rememberUpdatedState(onAnswer)
  val page = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer(if (it.resultCode == Activity.RESULT_OK) LockAnswer.Yes else LockAnswer.No) }
  return remember(context, page) {
    fun askPage(title: String, detail: String) {
      @Suppress("DEPRECATION")
      val intent = context.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, detail)
      if (intent == null) answer(LockAnswer.CannotAsk) else lockAnswerOf { page.launch(intent) }?.let(answer)
    }
    { title, detail ->
      if (!AppLock.canLock(context)) answer(LockAnswer.CannotAsk)
      else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) askPage(title, detail)
      else runCatching { prompt(context, title, detail, onFailed = { if (needsScreenLockCheck(it)) askPage(title, detail) else answer(LockAnswer.No) }) { answer(LockAnswer.Yes) } }
        .onFailure { askPage(title, detail) }
    }
  }
}

/** The answer when opening the page fails; null when it opened. Only a phone without such a page cannot ask: any other failure is a No. */
internal fun lockAnswerOf(open: () -> Unit): LockAnswer? = try {
  open()
  null
} catch (_: ActivityNotFoundException) {
  LockAnswer.CannotAsk
} catch (_: Exception) {
  LockAnswer.No
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun prompt(context: Context, title: String, detail: String, onFailed: (code: Int) -> Unit, onSuccess: () -> Unit) {
  val builder = BiometricPrompt.Builder(context).setTitle(title).setSubtitle(detail)
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
    builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
  } else {
    @Suppress("DEPRECATION")
    builder.setDeviceCredentialAllowed(true)
  }
  builder.build().authenticate(
    CancellationSignal(), context.mainExecutor,
    object : BiometricPrompt.AuthenticationCallback() {
      override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onSuccess()
      override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = onFailed(errorCode)
    },
  )
}
