package com.linkwell.app.ui.chat

import android.content.ClipData
import android.content.ClipDescription
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.dp
import com.linkwell.app.app
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.app.ui.components.SectionCard
import com.linkwell.app.ui.components.SettingRow
import com.linkwell.app.ui.components.TextInputDialog
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.crypto.Enc1Key
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The encryption key of one chat: see it, copy it, type or paste one in, or change it.
 * Why: a script or another person may need the key by hand, and a leaked key must be replaceable.
 * Old keys stay on this phone so past messages stay readable (see _context/friend-feedback-plan.md, A2/A3).
 */
@Composable
fun ChatKeyScreen(chatId: String, back: () -> Unit) {
  val container = LocalContext.current.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()
  val lw = LinkWellTheme.colors

  var version by remember { mutableIntStateOf(0) }
  var keys by remember { mutableStateOf<List<Enc1Key>>(emptyList()) }
  var reveal by remember { mutableStateOf(false) }
  var enterKey by remember { mutableStateOf(false) }
  var enterError by remember { mutableStateOf<String?>(null) }
  var confirmNew by remember { mutableStateOf(false) }
  LaunchedEffect(chatId, version) { keys = container.keys.history(chatId) }
  // The key id the hub shows for this chat (set by whoever changed the key last). Feature `key-id`.
  var hubKeyId by remember { mutableStateOf<String?>(null) }
  LaunchedEffect(chatId, version) {
    if (session.caps.keyId) hubKeyId = runCatching { withContext(Dispatchers.IO) { session.hub.session().channels.firstOrNull { it.id == chatId }?.keyId } }.getOrNull()
  }
  val current = keys.firstOrNull()

  Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
    Column(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding()).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
      ScreenHeader("Encryption key", back)
      Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionCard {
          Text(
            if (current == null) "This phone has no key for this chat." else "Key ${current.keyId}",
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp),
          )
          Text(
            when {
              current == null -> "Messages stay locked until you enter the key. Ask a member for it or scan the chat's QR code."
              keys.size > 1 -> "${keys.size} keys have been used. New messages use the newest; older ones stay readable."
              else -> "Everyone and every script in this chat needs the same key. Share it only in person or by QR, never in the chat itself."
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = if (hubKeyId != null && hubKeyId != current?.keyId) 4.dp else 12.dp),
          )
          if (hubKeyId != null && hubKeyId != current?.keyId) {
            Text(
              "The key was changed (now ${hubKeyId}). Ask a member for the new key and use Enter a key.",
              style = MaterialTheme.typography.bodyMedium, color = lw.danger,
              modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
          }
          if (current != null) {
            HorizontalDivider(color = lw.divider)
            SettingRow(
              if (reveal) "Hide key" else "Show key",
              if (reveal) current.encoded else "Tap to reveal. Anyone who sees it can read this chat.",
              if (reveal) LwIcons.VisibilityOff else LwIcons.Visibility,
              onClick = { reveal = !reveal },
            )
            HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
            SettingRow("Copy key", "Hidden from the clipboard preview. Clear it after use.", LwIcons.Copy, onClick = {
              scope.launch {
                val clip = ClipData.newPlainText("Chat key", current.encoded)
                clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                clipboard.setClipEntry(ClipEntry(clip))
                snackbar.showSnackbar("Key copied")
              }
            })
          }
        }

        SectionCard {
          SettingRow("Enter a key", "Type or paste a key someone gave you", LwIcons.Key, onClick = { enterError = null; enterKey = true })
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          SettingRow("Change the key", "Make a new key. Others must be given it to keep reading.", LwIcons.Lock, tint = lw.danger, titleColor = lw.danger, onClick = { confirmNew = true })
        }
        Spacer(Modifier.height(16.dp))
      }
    }
  }

  if (enterKey) {
    TextInputDialog(
      title = "Enter a key",
      body = (enterError?.let { "$it\n\n" }).orEmpty() + "The key is 43 letters and digits. It becomes this chat's key; older keys are kept so past messages still open.",
      label = "Key", initial = "", icon = LwIcons.Key, confirmText = "Use key", maxLength = 64,
      onDismiss = { enterKey = false },
    ) { text ->
      val key = Enc1Key.parse(text)
      if (key == null) {
        scope.launch { snackbar.showSnackbar("That isn't a valid key") }
      } else {
        runner.run(onDone = { snackbar.showSnackbar("Key set"); version++ }) { session.engine.changeKey(chatId, key) }
      }
    }
  }
  if (confirmNew) {
    AlertDialog(
      onDismissRequest = { confirmNew = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Change the key?") },
      text = {
        Text(
          "Messages you send from now on use a new key. Other people and scripts see \"Encrypted message\" until you give them the new key (Copy key). " +
            "Your old messages stay readable here.",
        )
      },
      confirmButton = {
        TextButton(onClick = {
          confirmNew = false
          runner.run(onDone = { reveal = true; snackbar.showSnackbar("New key is active"); version++ }) {
            val fresh = Enc1Key.generate()
            session.engine.changeKey(chatId, fresh)
            session.flows.publishKeyId(chatId, fresh.keyId)
          }
        }) { Text("Change key", color = lw.danger) }
      },
      dismissButton = { TextButton(onClick = { confirmNew = false }) { Text("Cancel") } },
    )
  }
}
