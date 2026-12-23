package com.linkwell.app.ui.lock

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.AppPrefs
import com.linkwell.app.ui.components.LinkWellMark
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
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

  fun install() = ProcessLifecycleOwner.get().lifecycle.addObserver(this)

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

  // The phone's own "enter your PIN" screen: for Android 8, which has no BiometricPrompt, and whenever the prompt fails.
  val screenLock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
    if (it.resultCode == Activity.RESULT_OK) lock.unlock()
  }
  fun screenLockCheck() {
    @Suppress("DEPRECATION")
    val intent = context.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Unlock LinkWell", null)
    // This phone can ask in neither way: opening is better than losing one's chats, and the phone has its own lock.
    if (intent == null || runCatching { screenLock.launch(intent) }.isFailure) lock.unlock()
  }
  fun ask() {
    // If the biometric prompt can't start (missing permission, vendor quirk), fall back to the
    // phone's own screen-lock check instead of crashing: a crash here would lock the user out.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      runCatching { prompt(context, onFailed = { if (needsScreenLockCheck(it)) screenLockCheck() }) { lock.unlock() } }.onFailure { screenLockCheck() }
    } else {
      screenLockCheck()
    }
  }
  LaunchedEffect(Unit) { if (lock.mayAskByItself()) ask() }
  LockedContent(::ask)
}

@Composable
internal fun LockedContent(unlock: () -> Unit) = LwScreen(bottom = { LwButton("Unlock", unlock, Modifier.fillMaxWidth(), icon = LwIcons.Fingerprint) }) {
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

@Suppress("DEPRECATION")
private fun prompt(
  context: Context, title: String = "Unlock LinkWell", subtitle: String = "Confirm it's you",
  onFailed: (code: Int) -> Unit = {}, onSuccess: () -> Unit,
) {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
  val builder = BiometricPrompt.Builder(context)
    .setTitle(title)
    .setSubtitle(subtitle)
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
    builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
  } else {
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

/**
 * Asks for the phone's fingerprint, face or screen lock before something risky (a dangerous script command).
 * [onResult] gets true when confirmed. A phone without a screen lock, or Android before 9, cannot ask:
 * it answers true (there is nothing to protect with). If the prompt itself fails to start, it answers false: a dangerous command is not sent.
 */
fun confirmWithDeviceLock(context: Context, title: String, subtitle: String, onResult: (Boolean) -> Unit) {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !AppLock.canLock(context)) { onResult(true); return }
  runCatching { prompt(context, title, subtitle, onFailed = { onResult(false) }) { onResult(true) } }.onFailure { onResult(false) }
}
