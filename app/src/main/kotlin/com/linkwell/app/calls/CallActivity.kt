package com.linkwell.app.calls

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.linkwell.app.app
import com.linkwell.app.push.PushEvent
import com.linkwell.app.ui.calls.CallOverlay
import com.linkwell.app.ui.calls.CallOver
import com.linkwell.app.ui.calls.OwnCallPage
import com.linkwell.app.ui.theme.CallColors
import com.linkwell.core.calls.CallState
import com.linkwell.core.hub.IncomingCallDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One call and nothing else: opened by [RingNotification], also over the phone's lock screen. It has no way into the app, so the
 * chats stay behind the phone's lock and the app lock; it closes with the call. Its intents carry ids only, from which a new
 * process can pick the call up again.
 */
class CallActivity : ComponentActivity() {
  /** Answer was tapped on the notification. */
  private var answerNow by mutableStateOf(false)
  /** The call of the intent was over before this page could show it. */
  private var tooLate by mutableStateOf(false)
  private var ready by mutableStateOf(false)
  private var watch: Job? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
    else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    enableEdgeToEdge()
    take(intent)
    setContent {
      val lock by app.container.prefs.appLock.collectAsStateWithLifecycle()
      val hidden by app.container.prefs.secureScreen.collectAsStateWithLifecycle()
      LaunchedEffect(hidden) { if (hidden) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
      Box(Modifier.fillMaxSize().background(CallColors.background)) {
        if (tooLate) CallOver()
        // The session may still be loading; reading it before that would hold up the page.
        else if (ready) CallOverlay(OwnCallPage(hideName = lock || hidden, answerNow = answerNow, answerTaken = { answerNow = false }, unlock = ::unlock))
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    take(intent)
  }

  private fun take(intent: Intent) {
    val event = eventOf(intent)
    val answer = intent.getBooleanExtra(ANSWER, false)
    // Turning the phone must not answer again.
    intent.removeExtra(ANSWER)
    watch?.cancel()
    tooLate = false
    watch = lifecycleScope.launch {
      val calls = withContext(Dispatchers.IO) { app.container.session.value }?.calls ?: return@launch finishAndRemoveTask()
      if (event != null && (calls.state.value as? CallState.Incoming)?.call?.id != event.callId && calls.state.value.isOver) {
        // A new process, or the call ended just now; the hub knows.
        app.calls.pushed(event)
        if (calls.state.value.isOver) { tooLate = true; delay(TOO_LATE_MS); return@launch finishAndRemoveTask() }
      }
      // Only now: in a new process the controller first settles the idle state, which clears it.
      app.calls.ownPage = true
      ready = true
      if (answer) lifecycle.withResumed { answerNow = true }
      calls.state.first { it is CallState.Idle }
      finishAndRemoveTask()
    }
  }

  private val CallState.isOver get() = this is CallState.Idle || this is CallState.Ended

  /** Android's permission question cannot be answered over the lock screen: the phone is unlocked first. */
  private fun unlock(then: (Boolean) -> Unit) {
    val guard = getSystemService(KeyguardManager::class.java)
    if (!guard.isKeyguardLocked) return then(true)
    guard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
      override fun onDismissSucceeded() = then(true)
      override fun onDismissCancelled() = then(false)
      override fun onDismissError() = then(false)
    })
  }

  companion object {
    private const val CALL = "call"
    private const val CHAT = "chat"
    private const val FROM = "from"
    private const val VIDEO = "video"
    private const val EXPIRES = "expires"
    private const val ANSWER = "answer"
    private const val TOO_LATE_MS = 2_500L

    fun intent(context: Context, call: IncomingCallDto, answer: Boolean): Intent = Intent(context, CallActivity::class.java)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(CALL, call.id).putExtra(CHAT, call.channelId).putExtra(FROM, call.from.deviceId)
      .putExtra(VIDEO, call.video).putExtra(EXPIRES, System.currentTimeMillis() + call.expiresInSeconds * 1000L).putExtra(ANSWER, answer)

    /** Null when the notification of the running call was tapped: then the page just shows what is on. */
    private fun eventOf(i: Intent): PushEvent.Call? {
      val id = i.getStringExtra(CALL) ?: return null
      return PushEvent.Call(id, i.getStringExtra(CHAT) ?: return null, i.getStringExtra(FROM).orEmpty(), i.getBooleanExtra(VIDEO, false), i.getLongExtra(EXPIRES, 0))
    }
  }
}
