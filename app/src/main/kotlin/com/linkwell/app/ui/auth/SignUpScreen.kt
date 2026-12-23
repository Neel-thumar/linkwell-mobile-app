package com.linkwell.app.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.SignInKey
import com.linkwell.app.app
import com.linkwell.app.ui.common.rememberPaste
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwField
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.NoticeKind
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.launch

/** "I'm new": 1. the sign-up link, 2. username and password. Success switches to the signed-in stack by itself. Spec 4.1. */
@Composable
fun SignUpScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val form = viewModel { SignUpForm() }
  val paste = rememberPaste { if (it.isEmpty()) scope.launch { snackbar.showSnackbar("Nothing to paste. Copy the link first.") } else form.typeLink(it) }
  BackHandler(form.step == 2) { form.backToLink() }
  SignUpContent(form, snackbar, back = { if (form.step == 2) form.backToLink() else back() }, paste, haveAccount = { open(SignInKey) }) { form.submit(container) }
}

@Composable
internal fun SignUpContent(form: SignUpForm, snackbar: SnackbarHostState?, back: () -> Unit, paste: () -> Unit, haveAccount: () -> Unit, submit: () -> Unit) {
  val fields = Modifier.padding(horizontal = Space.gutter).padding(top = Space.m)
  if (form.step == 1) LwScreen(title = "Step 1 of 2", back = back, snackbar = snackbar, bottom = {
    LwButton("Next", form::next, Modifier.fillMaxWidth(), enabled = form.link.isNotBlank())
    LwButton("I already have an account", haveAccount, Modifier.fillMaxWidth(), ButtonKind.Text)
  }) {
    PageIntro("Your sign-up link", "LinkWell is by invitation. Ask the person who told you about it for a sign-up link.")
    LwField(
      form.link, form::typeLink, "Sign-up link", fields, error = form.problems.link, keyboardType = KeyboardType.Uri,
      onDone = { if (form.link.isNotBlank()) form.next() }, trailing = { LwButton("Paste", paste, kind = ButtonKind.Text, icon = LwIcons.Paste) },
    )
  } else LwScreen(title = "Step 2 of 2", back = back, snackbar = snackbar, bottom = {
    SlowNote(form.busy)
    LwButton("Create account", submit, Modifier.fillMaxWidth().testTag("signIn"), enabled = form.ready, busy = form.busy)
  }) {
    PageIntro("Choose a username and password", form.otherServer?.let { "Your account will be at $it." })
    Column(fields, verticalArrangement = Arrangement.spacedBy(Space.l)) {
      LwField(
        form.username, form::typeUsername, "Username", Modifier.testTag("username").semantics { contentType = ContentType.NewUsername },
        help = "Your friends see this name.", error = form.problems.username, enabled = !form.busy, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next, maxLength = 32,
      )
      LwField(
        form.password, form::typePassword, "Password", Modifier.testTag("password").semantics { contentType = ContentType.NewPassword },
        help = PASSWORD_RULE, error = form.problems.password, password = true, enabled = !form.busy, onDone = { if (form.ready) submit() }, maxLength = 128,
      )
    }
    form.problems.page?.let { Notice(it, Modifier.padding(top = Space.s), kind = NoticeKind.Danger, icon = LwIcons.Error) }
    Notice("Write your password down. Only the person who runs LinkWell can reset it.", Modifier.padding(top = Space.s), icon = LwIcons.Edit)
  }
}
