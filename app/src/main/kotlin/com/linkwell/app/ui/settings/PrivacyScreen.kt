package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.LockAfter
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.lock.AppLock
import com.linkwell.app.ui.share.ChatShortcuts
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.launch

/** App lock, hiding chats in screenshots, and in plain words what LinkWell's server can and cannot see. */
@Composable
fun PrivacyScreen(back: () -> Unit) {
  val context = LocalContext.current
  val prefs = context.app.container.prefs
  val lock by prefs.appLock.collectAsStateWithLifecycle()
  val after by prefs.lockAfter.collectAsStateWithLifecycle()
  val hide by prefs.secureScreen.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var picking by rememberSaveable { mutableStateOf(false) }
  PrivacyContent(
    lock, after, hide, snackbar,
    onLock = { on ->
      if (on && !AppLock.canLock(context)) scope.launch { snackbar.showSnackbar("First set a PIN, pattern or password in your phone's own settings.") }
      else { prefs.setAppLock(on); if (on) ChatShortcuts.clear(context) }
    },
    onAfter = { picking = true }, onHide = { on -> prefs.setSecureScreen(on); if (on) ChatShortcuts.clear(context) }, back = back,
  )
  if (picking) ChoiceDialog("Ask again after I leave LinkWell", LockAfter.entries, after, { it.label }, { picking = false }, onPick = prefs::setLockAfter)
}

@Composable
internal fun PrivacyContent(
  lock: Boolean, after: LockAfter, hide: Boolean, snackbar: SnackbarHostState? = null,
  onLock: (Boolean) -> Unit, onAfter: () -> Unit, onHide: (Boolean) -> Unit, back: () -> Unit,
) = LwScreen(title = "Privacy and lock", back = back, snackbar = snackbar) {
  SettingSection("This phone") {
    SettingSwitch("Ask for my fingerprint, face or PIN", LwIcons.Fingerprint, lock, onLock, detail = "When LinkWell opens")
    if (lock) SettingItem("Ask again after I leave LinkWell", LwIcons.Timer, value = after.label, onClick = onAfter)
    SettingSwitch("Hide my chats in screenshots and recent apps", LwIcons.ScreenPrivacy, hide, onHide)
  }
  SettingSection("What LinkWell can't see") {
    Points(
      "What you write, and your photos, voice messages and files. Only people in the chat can open them.",
      "What you say in calls.",
    )
  }
  SettingSection("What LinkWell can see") {
    Points(
      "Your username and your photo.",
      "Who is in a chat with you, and the name a group got when it was made.",
      "When you send something and how big it is, and when you have LinkWell open.",
      "Everything in AI chats, and in chats marked “Not private”.",
    )
  }
}

@Composable
private fun Points(vararg texts: String) = Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.m)) {
  texts.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.ink) }
}
