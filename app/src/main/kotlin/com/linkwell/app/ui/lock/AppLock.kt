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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.AppPrefs
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.theme.HeroGradient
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

  fun unlock() { _locked.value = false }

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

/** Covers [content] with the lock screen while locked. */
@Composable
fun LockGate(content: @Composable () -> Unit) {
  val context = LocalContext.current
  val lock = context.app.lock
  val locked by lock.locked.collectAsStateWithLifecycle()
  if (!locked) { content(); return }
  // Phone lost its screen lock: the app lock can't work, so don't trap the user.
  if (!AppLock.canLock(context)) { LaunchedEffect(Unit) { lock.unlock() }; return }

  // Android 8.x has no BiometricPrompt: use the screen-lock confirmation screen.
  val legacy = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
    if (it.resultCode == Activity.RESULT_OK) lock.unlock()
  }
  fun screenLockCheck() {
    @Suppress("DEPRECATION")
    context.getSystemService(KeyguardManager::class.java)
      .createConfirmDeviceCredentialIntent("Unlock LinkWell", null)?.let { legacy.launch(it) } ?: lock.unlock()
  }
  fun ask() {
    // If the biometric prompt can't start (missing permission, vendor quirk), fall back to the
    // phone's own screen-lock check instead of crashing: a crash here would lock the user out.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      runCatching { prompt(context) { lock.unlock() } }.onFailure { screenLockCheck() }
    } else {
      screenLockCheck()
    }
  }
  LaunchedEffect(Unit) { ask() }

  Box(Modifier.fillMaxSize().background(HeroGradient), contentAlignment = Alignment.Center) {
    Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
      Box(Modifier.size(84.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(LwIcons.Lock, null, Modifier.size(38.dp), tint = Color.White)
      }
      Spacer(Modifier.height(20.dp))
      Text("LinkWell is locked", style = MaterialTheme.typography.headlineSmall, color = Color.White)
      Spacer(Modifier.height(8.dp))
      Text(
        "Use your fingerprint, face or screen lock to open your chats.",
        style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(28.dp))
      GradientButton("Unlock", ::ask, icon = LwIcons.Key)
    }
  }
}

@Suppress("DEPRECATION")
private fun prompt(
  context: Context, title: String = "Unlock LinkWell", subtitle: String = "Confirm it's you",
  onFailed: () -> Unit = {}, onSuccess: () -> Unit,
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
      override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = onFailed()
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
