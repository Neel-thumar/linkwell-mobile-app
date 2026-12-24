package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ComputerSetupKey
import com.linkwell.app.ComputersKey
import com.linkwell.app.app
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.Space

/** Things only some people need: the server, a computer, how the encryption works. */
@Composable
fun AdvancedScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val session = LocalContext.current.app.container.session.collectAsStateWithLifecycle().value ?: return
  AdvancedContent(session.identity.server.removePrefix("https://"), onComputer = { open(ComputerSetupKey()) }, onTerminal = if (session.caps.terminal) ({ open(ComputersKey) }) else null, back = back)
}

@Composable
internal fun AdvancedContent(server: String, onComputer: () -> Unit, back: () -> Unit, onTerminal: (() -> Unit)? = null) = LwScreen(title = "Advanced", back = back) {
  SettingSection {
    SettingItem("Connect a computer", LwIcons.Computer, detail = "Give your own scripts commands from a chat", opens = true, onClick = onComputer)
    onTerminal?.let { SettingItem("Terminal", LwIcons.Terminal, detail = "The real terminal of your Linux computer", opens = true, onClick = it) }
    SettingItem("Server address", LwIcons.Link, value = server)
  }
  SettingSection("Encryption") {
    Explain(
      "Private chats are end-to-end encrypted with AES-256-GCM. Each chat has its own key, made on a phone. " +
        "The key travels inside the code you show, never through the server. Each file has its own key too.\n\n" +
        "To see or change a chat's key, open Chat info, then Privacy, then Advanced.",
      Modifier.padding(horizontal = Space.gutter),
    )
  }
}
