package com.linkwell.app.ui.auth

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.linkwell.app.app
import kotlinx.coroutines.launch

/**
 * STUB (package A), used by B, C, D and E: wrap every action that needs the account, so a phone added by QR asks for the password once
 * instead of failing (spec 4.8).
 *
 *   val withAccount = rememberAccountGate(snackbar)
 *   LwButton("New chat", { withAccount { open(MyCodeKey) } })
 *
 * To build: when identity.canManage is false, show a sheet "Enter your password once to start new chats on this phone", call
 * container.addPassword, then run the action without leaving the page.
 */
@Composable
fun rememberAccountGate(snackbar: SnackbarHostState): (action: () -> Unit) -> Unit {
  val container = LocalContext.current.app.container
  val scope = rememberCoroutineScope()
  return { action ->
    if (container.session.value?.identity?.canManage == true) action()
    else scope.launch { snackbar.showSnackbar("This phone can't do that yet. Use your main phone.") }
  }
}
