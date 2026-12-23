package com.linkwell.app.ui.chat

import android.content.ClipData
import android.content.ClipDescription
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.app.ui.components.SectionCard
import com.linkwell.app.ui.components.SettingRow
import com.linkwell.app.ui.theme.LinkWellTheme
import kotlinx.coroutines.launch

/**
 * Shown right after "My computer or script": the four values a script needs, each with a Copy button.
 * They are secrets (pairing code, chat key): kept only in memory, copied as sensitive clips, never shared as text.
 */
@Composable
fun ScriptSetupScreen(k: com.linkwell.core.account.AccountFlows.ScriptSetup, openChat: (String) -> Unit, back: () -> Unit) {
  val snackbar = remember { SnackbarHostState() }
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()
  val lw = LinkWellTheme.colors
  fun copy(label: String, value: String) = scope.launch {
    val clip = ClipData.newPlainText(label, value)
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    clipboard.setClipEntry(ClipEntry(clip))
    snackbar.showSnackbar("$label copied")
  }
  Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
    Column(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding()).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
      ScreenHeader("Connect ${k.title}", back)
      Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
          "Put these in your script's setup. The pairing code works once and expires in 10 minutes. The key never goes through the server: copy it here, not from anywhere else.",
          style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SectionCard {
          SettingRow("Server", k.server, LwIcons.Link, onClick = { copy("Server", k.server) })
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          SettingRow("Pairing code", k.pairingCode, LwIcons.Key, onClick = { copy("Pairing code", k.pairingCode) })
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          SettingRow("Chat key", "Tap to copy. Anyone with it can read this chat.", LwIcons.Lock, onClick = { copy("Chat key", k.key) })
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          SettingRow("This phone's device id", k.phoneDeviceId + "\nAdd it to the script's allow-list so only this phone can give commands.", LwIcons.Devices, onClick = { copy("Device id", k.phoneDeviceId) })
        }
        Text(
          "Later you can see, copy or change the key in the chat: Chat info › Encryption key. When the script starts it sends its command list and buttons appear above the message box.",
          style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GradientButton("Open the chat", { openChat(k.chatId) }, icon = LwIcons.ChatBubble, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(24.dp))
      }
    }
  }
}
