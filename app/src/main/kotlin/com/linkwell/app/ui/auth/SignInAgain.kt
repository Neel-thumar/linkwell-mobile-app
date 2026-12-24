package com.linkwell.app.ui.auth

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.linkwell.app.app
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.DialogText
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwDialog
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.theme.Space

internal const val SIGN_IN_AGAIN = "Please sign in again"

/**
 * Drawn over the app when the server signed this phone out (container.signedOutByHub). Asks for the password in place and calls
 * container.signInAgain, which keeps everything; after any failure nothing has changed and the question stays (spec 4.11).
 * Nothing here deletes anything: [useAnotherAccount] only opens the sign-out page, which says what would be lost. While that page
 * is on top [hidden] is true and this draws nothing.
 *
 * NEVER call container.signOut from here: it erases the messages, and the old app did that at this very moment.
 */
@Composable
fun SignInAgainGate(useAnotherAccount: () -> Unit, hidden: Boolean) {
  val container = LocalContext.current.app.container
  // Outside the "hidden" branch, so an attempt that is still running stays visible after a look at the sign-out page.
  val runner = rememberRunner(remember { SnackbarHostState() })
  val form = remember { PasswordForm(container.session.value?.identity) }
  val identity = container.session.value?.identity
  val way = rememberGoogle(identity?.server)
  val proof = proofFor(identity, way)
  val google = rememberGoogleProof(form, way, runner) { container.signInAgainWithGoogle(it) }
  if (hidden) return
  fun submit() {
    if (!form.starting()) return
    // Success clears signedOutByHub, which takes this away.
    runner.run(onError = { form.failed(it); true }) { container.signInAgain(form.password, form.otherName) }
  }
  LwDialog(SIGN_IN_AGAIN, onDismiss = {}, dismissable = false, buttons = { SignInAgainButtons(form, runner.busy, ::submit, useAnotherAccount, proof, runner.isBusy(GOOGLE)) }) {
    SignInAgainFields(form, runner.busy, ::submit, proof, runner.isBusy(GOOGLE), google)
  }
}

@Composable
internal fun ColumnScope.SignInAgainFields(
  form: PasswordForm, busy: Boolean, onSubmit: () -> Unit, proof: Proof = Proof.PASSWORD, googleBusy: Boolean = false, google: () -> Unit = {},
) {
  DialogText("Your chats are safe on this phone.")
  ProofFields(form, proof, busy, googleBusy, google, onSubmit, Modifier.padding(horizontal = Space.xl).padding(top = Space.l))
}

@Composable
internal fun ColumnScope.SignInAgainButtons(form: PasswordForm, busy: Boolean, onSubmit: () -> Unit, useAnotherAccount: () -> Unit, proof: Proof = Proof.PASSWORD, googleBusy: Boolean = false) {
  // Beside the button, not among the fields: those may be scrolled away.
  SlowNote(busy)
  if (form.showsPassword(proof)) LwButton("Sign in", onSubmit, Modifier.fillMaxWidth(), enabled = !busy, busy = busy && !googleBusy)
  LwButton("Use another account", useAnotherAccount, Modifier.fillMaxWidth(), ButtonKind.Text, enabled = !busy)
}
