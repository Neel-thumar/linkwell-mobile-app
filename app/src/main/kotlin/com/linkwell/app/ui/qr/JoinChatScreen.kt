package com.linkwell.app.ui.qr

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.SignInKey
import com.linkwell.app.SignUpKey
import com.linkwell.app.app
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.core.links.QrLink

/**
 * STUB (package B): "Chat with Priya?" for a scanned chat code. Signed in: container.previewChatCode, then **Start chat** →
 * container.joinChat → [joined]. Signed out: "Priya wants to chat with you. First, set up your account" with the two ways in;
 * the code stays in container.pendingChatCode and this screen returns after signing in. [back] forgets the code. Spec 4.1, 4.3.
 */
@Composable
fun JoinChatScreen(link: QrLink.Join, open: (NavKey) -> Unit, back: () -> Unit, joined: (chatId: String) -> Unit) {
  val container = LocalContext.current.app.container
  val session = container.session.value
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  LwScreen(title = "", back = back, closes = true, snackbar = snackbar, bottom = {
    if (session == null) {
      LwButton("I'm new", { open(SignUpKey) }, Modifier.fillMaxWidth())
      LwButton("I already use LinkWell", { open(SignInKey) }, Modifier.fillMaxWidth(), ButtonKind.Secondary)
    } else {
      val done = remember { arrayOf("") }
      LwButton("Start chat", {
        runner.run(onDone = { joined(done[0]) }) {
          val id = session.flows.join(link)
          session.engine.refreshChats(); session.engine.sync(id); done[0] = id
        }
      }, Modifier.fillMaxWidth(), busy = runner.busy)
    }
  }) { PageIntro("Someone wants to chat with you", if (session == null) "First, set up your account." else null) }
}
