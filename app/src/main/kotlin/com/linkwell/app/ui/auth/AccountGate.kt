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
    LwSheet(onDismiss = { waiting = null }, title = "Sign in once") {
      val identity = container.session.value?.identity
      val way = rememberGoogle(identity?.server)
      val proof = proofFor(identity, way)
      val focus = remember { FocusRequester() }
      // With Google above the fields, the keyboard would only cover them.
      LaunchedEffect(Unit) { if (proof == Proof.PASSWORD) runCatching { focus.requestFocus() } }
      val google = rememberGoogleProof(form, way, runner, onDone = { val action = waiting; waiting = null; action?.invoke() }) { container.addGoogle(it) }
      PasswordOnce(form, runner.busy, focus, proof, runner.isBusy(GOOGLE), google) {
        if (form.starting()) runner.run(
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
internal fun PasswordOnce(form: PasswordForm, busy: Boolean, focus: FocusRequester? = null, proof: Proof = Proof.PASSWORD, googleBusy: Boolean = false, google: () -> Unit = {}, onSubmit: () -> Unit) {
  Column(Modifier.padding(horizontal = Space.gutter)) {
    Text(
      "Then you can start new chats on this phone too. Your chats here stay as they are.",
      style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft,
    )
    ProofFields(form, proof, busy, googleBusy, google, onSubmit, Modifier.padding(vertical = Space.l), focus)
    if (form.showsPassword(proof)) LwButton("Continue", onSubmit, Modifier.fillMaxWidth(), enabled = !busy, busy = busy && !googleBusy)
    SlowNote(busy)
  }
}
