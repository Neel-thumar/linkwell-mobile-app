package com.linkwell.app.ui.terminal

import android.os.Build
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.TerminalKey
import com.linkwell.app.ui.common.clipOf
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.lock.LockAnswer
import com.linkwell.app.ui.lock.rememberLockQuestion
import com.linkwell.app.ui.qr.rememberCodeScanner
import com.linkwell.core.hub.HubException
import com.linkwell.core.links.QrLink
import com.linkwell.core.terminal.PairedComputer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val INSTALL = "curl -fsSL https://github.com/Neel-thumar/linkwell-terminal/releases/latest/download/install.sh | sh"

/** The computers whose terminal this phone may open, and adding one by scanning the code it shows. */
@Composable
fun ComputersScreen(openTerminal: (String) -> Unit, back: () -> Unit) {
  val container = LocalContext.current.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val all by container.computers.all.collectAsStateWithLifecycle()
  val waiting by container.pendingComputer.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  val clipboard = LocalClipboard.current
  val scan = rememberCodeScanner(snackbar)
  var notice by rememberSaveable { mutableStateOf<String?>(null) }
  var removing by remember { mutableStateOf<PairedComputer?>(null) }
  LaunchedEffect(container) { withContext(Dispatchers.IO) { container.computers.load() } }

  fun connect(link: QrLink.Computer) = runner.run(
    onError = { e -> if (e is HubException.NotFound) { notice = "This code ran out. Run “linkwell pair” on the computer again and scan the new one."; true } else false },
  ) {
    withContext(Dispatchers.IO) { container.computers.add(session.flows.connectComputer(link, TerminalKey(), "${Build.MANUFACTURER} ${Build.MODEL}")) }
  }
  val ask = rememberLockQuestion { a ->
    val link = container.confirmedComputer
    container.confirmedComputer = null
    when {
      link == null -> Unit
      a == LockAnswer.Yes -> connect(link)
      a == LockAnswer.CannotAsk -> notice = "Set a screen lock on this phone first. Without one, anyone holding it could use your computer."
    }
  }

  LwScreen(title = "Terminal", back = back, snackbar = snackbar, bottom = if (session.caps.terminal) ({ LwButton("Scan the computer's code", scan, Modifier.fillMaxWidth(), icon = LwIcons.Scan, busy = runner.busy) }) else null) {
    if (!session.caps.terminal) Notice("Your server doesn't offer the terminal yet.")
    notice?.let { Notice(it, kind = NoticeKind.Danger, onClose = { notice = null }) }
    all?.forEach { c ->
      SettingItem(c.name, LwIcons.Terminal, detail = "Open its terminal", trailing = { LwIconButton(LwIcons.Delete, "Remove ${c.name}", { removing = c }) }) { openTerminal(c.id) }
    }
    if (all?.isEmpty() == true) {
      PageIntro("Use your computer from here", "A real terminal of your Linux computer. It opens no port, and only this phone's key can get in.")
      Notice(INSTALL, title = "Run this line on the computer, then scan the code it shows", icon = LwIcons.Terminal, action = "Copy", onAction = {
        scope.launch { clipboard.setClipEntry(clipOf("Install command", INSTALL)); snackbar.showSnackbar("Copied") }
      })
    }
  }

  waiting?.takeIf { session.caps.terminal }?.let { link ->
    ConfirmDialog(
      "Connect to ${link.name}?", "This phone will be able to run anything on that computer, as you. Only go on if you see this code on your own computer right now.",
      "Connect", { container.pendingComputer.value = null }, danger = false,
    ) {
      container.confirmedComputer = link
      ask("Connect to ${link.name}", "It gives this phone full control of that computer")
    }
  }
  removing?.let { c ->
    ConfirmDialog("Remove ${c.name}?", "This phone can no longer open its terminal, and the computer is signed out of LinkWell. Other phones that use it lose it too.", "Remove", { removing = null }) {
      runner.run { session.hub.disableDevice(c.id); withContext(Dispatchers.IO) { container.computers.remove(c.id) } }
    }
  }
}
