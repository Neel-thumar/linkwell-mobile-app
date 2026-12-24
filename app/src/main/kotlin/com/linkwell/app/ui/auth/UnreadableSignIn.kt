package com.linkwell.app.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.linkwell.app.app
import com.linkwell.app.data.UnreadableSignIn
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.settings.SignOutScreen
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space

internal const val STILL_UNREADABLE = "It still doesn't open. Wait a minute and try again. Restarting your phone may help."

/**
 * In place of the start page while container.unreadableSignIn is set: Android's key store does not give the sign-in back, but the
 * chats are here. Nobody is signed out. No sign-up and no phone code here: both are refused while the phone holds chats. Any
 * success sets the session, which takes this page away; container also looks again by itself.
 */
@Composable
fun UnreadableSignInScreen(lost: UnreadableSignIn) {
  val container = LocalContext.current.app.container
  var leaving by rememberSaveable { mutableStateOf(false) }
  if (leaving) {
    BackHandler { leaving = false }
    SignOutScreen(open = {}, back = { leaving = false })
    return
  }
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val form = remember(lost.username) { PasswordForm(lost.username) }
  val way = rememberGoogle(lost.server)
  val google = rememberGoogleProof(form, way, runner) { container.signInAgainWithGoogle(it) }
  var still by remember { mutableStateOf(false) }
  UnreadableContent(
    form, lost.canSignIn, still, trying = runner.isBusy("try"), signingIn = runner.isBusy("sign-in"), snackbar = snackbar,
    proof = proofFor(null, way), googleBusy = runner.isBusy(GOOGLE), google = google,
    onTry = {
      var opened = false
      runner.run(tag = "try", onDone = { still = !opened }) { opened = container.readSignInAgain() }
    },
    onSignIn = {
      if (form.starting()) runner.run(tag = "sign-in", onError = { form.failed(it); true }) { container.signInAgain(form.password, form.nameToSend, lost.server) }
    },
    onOther = { leaving = true },
  )
}

@Composable
internal fun UnreadableContent(
  form: PasswordForm, canSignIn: Boolean, still: Boolean, trying: Boolean, signingIn: Boolean, snackbar: SnackbarHostState? = null,
  proof: Proof = Proof.PASSWORD, googleBusy: Boolean = false, google: () -> Unit = {},
  onTry: () -> Unit, onSignIn: () -> Unit, onOther: () -> Unit,
) = LwScreen(snackbar = snackbar) {
  val busy = trying || signingIn || googleBusy
  val beside = Modifier.fillMaxWidth().padding(horizontal = Space.gutter)
  PageIntro("Your chats are still on this phone", "LinkWell can't open your sign-in right now.", Modifier.padding(top = Space.huge))
  if (still) Notice(STILL_UNREADABLE, icon = LwIcons.Info)
  LwButton("Try again", onTry, beside.padding(top = Space.s), icon = LwIcons.Refresh, enabled = !busy, busy = trying)
  if (canSignIn) {
    HorizontalDivider(beside.padding(vertical = Space.xl), color = LinkWellTheme.colors.line)
    Column(beside, verticalArrangement = Arrangement.spacedBy(Space.l)) {
      Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Text(if (proof == Proof.PASSWORD) "Or use your password" else "Or sign in again", style = MaterialTheme.typography.titleLarge, color = LinkWellTheme.colors.ink, modifier = Modifier.semantics { heading() })
        Text("Nothing is deleted.", style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft)
      }
      ProofFields(form, proof, busy, googleBusy, google, onSignIn)
      LwButton("Sign in", onSignIn, Modifier.fillMaxWidth(), ButtonKind.Secondary, enabled = !busy, busy = signingIn)
    }
  }
  SlowNote(busy, Modifier.padding(horizontal = Space.gutter))
  LwButton("Use another account", onOther, beside.padding(top = Space.xl), ButtonKind.Text, enabled = !busy)
}
