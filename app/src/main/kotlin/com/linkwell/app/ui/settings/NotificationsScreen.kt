package com.linkwell.app.ui.settings

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.push.MuteFor
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.*
import kotlinx.coroutines.launch

/** Whether this phone shows LinkWell's notifications, a test, and the ways to Android's own switches that can be in the way. */
@Composable
fun NotificationsScreen(back: () -> Unit) {
  val context = LocalContext.current
  val push = context.app.push
  val available by push.available.collectAsStateWithLifecycle()
  val allowed by push.allowed.collectAsStateWithLifecycle()
  val session by context.app.container.session.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val runner = rememberRunner(snackbar)
  // Changed on Android's own page: looked at again on the way back.
  var fullScreen by remember { mutableStateOf(fullScreenCalls(context)) }
  LifecycleResumeEffect(Unit) { push.look(); fullScreen = fullScreenCalls(context); onPauseOrDispose {} }
  fun open(vararg pages: Intent) { if (!context.openFirst(*pages)) scope.launch { snackbar.showSnackbar("This phone has no such page.") } }

  NotificationsContent(
    available, allowed, calls = session?.caps?.pushCalls == true, fullScreen = fullScreen, testing = runner.busy, snackbar = snackbar, back = back,
    turnOn = rememberTurnOnNotifications {},
    test = {
      var sent = false
      runner.run(onDone = { snackbar.showSnackbar(if (sent) "Test sent. It can take a few seconds." else "The test couldn't be sent. Try again in a minute.") }) { sent = push.test() }
    },
    phoneSettings = { open(alertSettings(context), appPage(context)) },
    fullScreenSettings = { if (Build.VERSION.SDK_INT >= 34) open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri(context)), appPage(context)) },
    battery = { open(appPage(context)) },
  )
}

@Composable
internal fun NotificationsContent(
  available: Boolean, allowed: Boolean, calls: Boolean, fullScreen: Boolean, testing: Boolean = false, snackbar: SnackbarHostState? = null, back: () -> Unit = {},
  turnOn: () -> Unit = {}, test: () -> Unit = {}, phoneSettings: () -> Unit = {}, fullScreenSettings: () -> Unit = {}, battery: () -> Unit = {},
) = LwScreen(title = "Notifications", back = back, snackbar = snackbar) {
  when {
    !available -> {
      PageIntro("Open LinkWell to get messages", "It can't alert you yet. Nothing is lost: your messages wait until you open it.")
      return@LwScreen
    }
    !allowed -> Notice(
      "You won't notice new messages${if (calls) " and calls" else ""} when LinkWell is closed.", title = "Notifications are off", icon = LwIcons.AlertsOff, action = "Turn on", onAction = turnOn,
    )
    else -> PageIntro("Notifications are on", "A message shows only as “New message”. Who wrote and what stays inside LinkWell.")
  }
  if (allowed) SettingSection {
    SettingItem("Send a test", LwIcons.Alerts, detail = "This phone should alert you within a few seconds", busy = testing, onClick = test)
    SettingItem("Sound and vibration", LwIcons.VolumeUp, detail = "In your phone's settings", opens = true, onClick = phoneSettings)
  }
  if (allowed && calls && !fullScreen) SettingSection("Calls") {
    SettingItem("Show calls on the locked screen", LwIcons.Call, detail = "Off. Calls ring, but show only as a small notification.", opens = true, onClick = fullScreenSettings)
  }
  if (allowed) SettingSection("If they come late") {
    SettingItem("Let LinkWell run in the background", LwIcons.Phone, detail = "Some phones stop apps to save battery. Look for “Battery” on the next page.", opens = true, onClick = battery)
  }
}

@Composable
internal fun MuteDialog(onDismiss: () -> Unit, onPick: (MuteFor) -> Unit) =
  ChoiceDialog("Mute notifications", MuteFor.entries, null, { it?.label.orEmpty() }, onDismiss) { it?.let(onPick) }

/**
 * Asks Android's question, or opens its page when the phone no longer asks (refused twice, or before Android 13). Say why before
 * calling it. [onAnswered] comes after either.
 */
@Composable
internal fun rememberTurnOnNotifications(onAnswered: () -> Unit): () -> Unit {
  val context = LocalContext.current
  val activity = LocalActivity.current
  val answered by rememberUpdatedState(onAnswered)
  var askedAt by rememberSaveable { mutableLongStateOf(0L) }
  val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
    context.app.push.look()
    // A "no" faster than anybody can tap: Android did not ask.
    if (!yes && SystemClock.elapsedRealtime() - askedAt < NOT_ASKED_MS && activity?.mayExplain() != true) context.openFirst(alertSettings(context), appPage(context))
    answered()
  }
  return {
    if (Build.VERSION.SDK_INT >= 33 && ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      askedAt = SystemClock.elapsedRealtime()
      ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else { context.openFirst(alertSettings(context), appPage(context)); answered() }
  }
}

private const val NOT_ASKED_MS = 400L

private fun Activity.mayExplain() = Build.VERSION.SDK_INT >= 33 && ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.POST_NOTIFICATIONS)

/** From Android 14 the person can take this away; without it a call is only a banner. */
private fun fullScreenCalls(context: Context) = Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

private fun packageUri(context: Context) = Uri.fromParts("package", context.packageName, null)
private fun alertSettings(context: Context) = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
private fun appPage(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context))

/** Opens the first page this phone has. */
private fun Context.openFirst(vararg pages: Intent): Boolean = pages.any { page ->
  try { startActivity(page); true } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
}
