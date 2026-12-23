package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.linkwell.app.app
import com.linkwell.app.ui.chat.ScriptSetupScreen
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwField
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.account.AccountFlows

/**
 * STUB (package E): "Connect a computer": a name, then numbered steps with server address, one-time code (10 minutes), chat key and this
 * phone's id, each with a sensitive Copy. The result holds secrets: memory only, so after Android ends the app the page starts at the
 * name again. Replaces ui/chat/ScriptSetupScreen.kt, which is deleted then.
 */
@Composable
fun ComputerSetupScreen(back: () -> Unit, openChat: (chatId: String) -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  var name by remember { mutableStateOf("My computer") }
  var setup by remember { mutableStateOf<AccountFlows.ScriptSetup?>(null) }
  setup?.let { ScriptSetupScreen(it, openChat, back); return }
  LwScreen(title = "Connect a computer", back = back, snackbar = snackbar, bottom = {
    LwButton("Continue", {
      runner.run {
        val s = requireNotNull(container.session.value)
        setup = s.flows.createScriptChat(name); s.engine.refreshChats()
      }
    }, Modifier.fillMaxWidth(), enabled = name.isNotBlank(), busy = runner.busy)
  }) { LwField(name, { name = it }, "Name", Modifier.padding(Space.gutter), maxLength = 60) }
}
