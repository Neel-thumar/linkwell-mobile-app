package com.linkwell.app.ui.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import com.linkwell.app.app
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwSheet
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.launch

/**
 * Wrap every action that needs the account, so a phone added by QR asks for the password once instead of failing (spec 4.8).
 *
 *   val withAccount = rememberAccountGate(snackbar)
 *   LwButton("New chat", { withAccount { open(MyCodeKey) } })
 *
 * With the account the action runs at once. Without it a sheet asks for the password, adds the account to this phone and then
 * runs the action; closing the sheet forgets the action.
 */
@Composable
fun rememberAccountGate(snackbar: SnackbarHostState): (action: () -> Unit) -> Unit {
  val container = LocalContext.current.app.container
  val scope = rememberCoroutineScope()
  val runner = rememberRunner(snackbar)
  var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }

  if (waiting != null) {
    val form = remember { PasswordForm(container.session.value?.identity) }
    LwSheet(onDismiss = { waiting = null }, title = "Enter your password once") {
      val focus = remember { FocusRequester() }
      LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
      PasswordOnce(form, runner.busy, focus) {
        form.starting()
        runner.run(
          onDone = { val action = waiting; waiting = null; action?.invoke() },
          onError = { e -> form.failed(e); if (waiting == null) scope.launch { snackbar.showSnackbar(passwordProblem(e, form.owner)) }; true },
        ) { container.addPassword(form.password, form.otherName) }
      }
    }
  }

  return remember(container, snackbar) {
    { action ->
      // Read at the tap: the account may have been added since this screen was drawn.
      val identity = container.session.value?.identity
      when {
        identity == null -> scope.launch { snackbar.showSnackbar("Please sign in first.") }
        identity.canManage -> action()
        else -> waiting = action
      }
    }
  }
}

/** The inside of the sheet. */
@Composable
internal fun PasswordOnce(form: PasswordForm, busy: Boolean, focus: FocusRequester? = null, onSubmit: () -> Unit) {
  Column(Modifier.padding(horizontal = Space.gutter)) {
    Text(
      "Then you can start new chats on this phone too. Your chats here stay as they are.",
      style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft,
    )
    PasswordFields(form, busy, onSubmit, Modifier.padding(vertical = Space.l), focus)
    LwButton("Continue", onSubmit, Modifier.fillMaxWidth(), enabled = form.ready, busy = busy)
    SlowNote(busy)
  }
}
