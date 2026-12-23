package com.linkwell.app.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.app
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwField
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.NoticeKind
import com.linkwell.app.ui.components.SettingItem
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.components.WorkingPane
import com.linkwell.app.ui.qr.rememberCodeScanner
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.launch

/**
 * "I already use LinkWell": scanning from the other phone first, because only that brings the chat keys; the password second,
 * with the locked-chats warning before the button. Success switches to the signed-in stack by itself. Spec 4.1.
 */
@Composable
fun SignInScreen(@Suppress("UNUSED_PARAMETER") open: (NavKey) -> Unit, back: () -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val form = viewModel { SignInForm() }
  val scan = rememberCodeScanner(
    snackbar, onPhone = { form.pair(container, it, form.server) },
    onChat = { code ->
      // When its question is already waiting under this page nothing would seem to happen, so say it.
      container.pendingChatCode.value = code
      scope.launch { snackbar.showSnackbar("That is a friend's code. It is kept until you have signed in.") }
    },
  )
  SignInContent(form, snackbar, back, scan) { form.submit(container) }
}

@Composable
internal fun SignInContent(form: SignInForm, snackbar: SnackbarHostState?, back: () -> Unit, scan: () -> Unit, submit: () -> Unit) {
  val c = LinkWellTheme.colors
  val signingIn = form.busy && !form.pairing
  LwScreen(title = "I already use LinkWell", back = back, snackbar = snackbar) {
    if (form.pairing) { WorkingPane(OPENING); return@LwScreen }
    Column(Modifier.padding(horizontal = Space.gutter).padding(top = Space.m, bottom = Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
      LwButton("Scan from my other phone", scan, Modifier.fillMaxWidth(), icon = LwIcons.Scan, enabled = !form.busy)
      Text("Best: your chats open right away.", style = MaterialTheme.typography.bodyLarge, color = c.ink)
      Text("On your other phone, tap your photo, then Add another phone.", style = MaterialTheme.typography.bodyMedium, color = c.inkSoft)
    }
    form.pairProblem?.let { Notice(it, kind = NoticeKind.Danger, icon = LwIcons.Error) }
    HorizontalDivider(Modifier.padding(horizontal = Space.gutter, vertical = Space.s), color = c.line)
    Column(Modifier.padding(horizontal = Space.gutter).padding(top = Space.l), verticalArrangement = Arrangement.spacedBy(Space.l)) {
      Text("Use my password", style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.semantics { heading() })
      LwField(
        form.username, form::typeUsername, "Username", Modifier.testTag("username").semantics { contentType = ContentType.Username },
        enabled = !form.busy, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next, maxLength = 64,
      )
      LwField(
        form.password, form::typePassword, "Password", Modifier.testTag("password").semantics { contentType = ContentType.Password },
        password = true, enabled = !form.busy, error = form.problem, onDone = submit,
      )
      Text("Your chats appear, but stay locked until you scan a code.", style = MaterialTheme.typography.bodyLarge, color = c.ink)
      LwButton("Sign in", submit, Modifier.fillMaxWidth().testTag("signIn"), ButtonKind.Secondary, enabled = form.ready && !form.busy, busy = signingIn)
    }
    SlowNote(signingIn, Modifier.padding(horizontal = Space.gutter))
    if (!form.advanced) SettingItem("Advanced", LwIcons.Advanced, Modifier.padding(top = Space.s), opens = true) { form.advanced = true }
    AnimatedVisibility(form.advanced, enter = Motion.expand(), exit = Motion.collapse()) {
      LwField(
        form.server, form::typeServer, "Server address", Modifier.padding(horizontal = Space.gutter).padding(top = Space.xl),
        help = "Only change this if someone gave you another address.", error = form.serverProblem, enabled = !form.busy,
        keyboardType = KeyboardType.Uri, onDone = submit,
      )
    }
  }
}
