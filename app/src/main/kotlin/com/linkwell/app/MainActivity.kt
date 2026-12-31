package com.linkwell.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.data.ThemeMode
import com.linkwell.app.ui.auth.isSignUpLink
import com.linkwell.app.ui.intro.IntroGate
import com.linkwell.app.ui.share.ChatShortcuts
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.voice.VoiceIcon
import com.linkwell.core.agent.AgentLinks

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    // System splash (brand colour + ring mark), handed over to the Compose LaunchAnimation.
    installSplashScreen()
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    if (savedInstanceState == null) handle(intent)
    val prefs = app.container.prefs
    setContent {
      val theme by prefs.theme.collectAsStateWithLifecycle()
      val secure by prefs.secureScreen.collectAsStateWithLifecycle()
      LaunchedEffect(secure) { applySecure(secure) }
      val dark = when (theme) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
      LinkWellTheme(darkTheme = dark) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          IntroGate { AppContent() }
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    handle(intent)
  }

  /** Text shared from another app, a direct-share target, or a launcher shortcut to a chat. */
  private fun handle(intent: Intent?) {
    intent ?: return
    val c = app.container
    val chatId = intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)?.let(ChatShortcuts::chatIdOf)
      ?: intent.getStringExtra(ChatShortcuts.EXTRA_CHAT_ID)
    if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
      val text = listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT))
        .filter { it.isNotBlank() }.distinct().joinToString("\n")
      if (text.isNotBlank()) c.pendingShare.value = text
    }
    if (chatId != null) c.pendingOpenChat.value = chatId
    if (VoiceIcon.openedBy(intent)) c.pendingVoice.value = true
    // Agent room phone link (App Link https://<hub>/agent-connect/phone#lwl_..., or linkwell://agent-connect?...).
    intent.dataString?.let(AgentLinks::parse)?.let { c.pendingAgentLink.value = it }
    // Sign-up link (App Link https://<hub>/signup#hubi_...): somebody was invited.
    intent.dataString?.takeIf(::isSignUpLink)?.let { c.pendingSignUp.value = it }
    // The link is a one-time secret: don't keep it in the intent (it would come back on recreation).
    intent.data = null
  }

  /** Blocks screenshots and blanks the Recents preview while on. */
  private fun applySecure(on: Boolean) {
    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!on)
  }
}
