package com.linkwell.app.ui.auth

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.AppContainer
import com.linkwell.app.NewGooglePerson
import com.linkwell.app.app
import com.linkwell.app.ui.common.WorkModel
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

internal class GoogleNameForm(suggested: String) : WorkModel() {
  var username by mutableStateOf(cleanUsername(suggested))
    private set
  var problem by mutableStateOf<String?>(null)
    private set
  var pageProblem by mutableStateOf<String?>(null)
    private set
  /** The ticket ran out (15 minutes): only Google's dialog helps now. */
  var expired by mutableStateOf(false)
    private set

  fun type(v: String) { username = cleanUsername(v); problem = null; pageProblem = null }

  /** Success opens the app by itself. */
  fun submit(container: AppContainer, person: NewGooglePerson) {
    if (busy || expired) return
    pageProblem = null
    problem = usernameProblem(username)
    if (problem == null) work(failed = ::failed) { container.signUpWithGoogle(person, username) }
  }

  internal fun failed(e: Throwable) {
    val p = signUpProblems(e)
    when {
      googleExpired(e) -> { expired = true; pageProblem = "That took too long. Start again with Google." }
      p.username != null -> problem = p.username
      else -> pageProblem = googleProblem(e)
    }
  }
}

/** After Google, for somebody without an account: only the name is missing. */
@Composable
fun GoogleNameScreen(person: NewGooglePerson, usePassword: () -> Unit, back: () -> Unit) {
  val container = LocalContext.current.app.container
  val form = viewModel(key = "google-${System.identityHashCode(person)}") { GoogleNameForm(person.suggestedUsername) }
  GoogleNameContent(form, back, usePassword) { form.submit(container, person) }
}

@Composable
internal fun GoogleNameContent(form: GoogleNameForm, back: () -> Unit, usePassword: () -> Unit, submit: () -> Unit) =
  LwScreen(title = "Last step", back = back, bottom = {
    SlowNote(form.busy)
    if (form.expired) LwButton("Start again", back, Modifier.fillMaxWidth())
    else LwButton("Create account", submit, Modifier.fillMaxWidth(), busy = form.busy)
    LwButton("I already have a password", usePassword, Modifier.fillMaxWidth(), ButtonKind.Text, enabled = !form.busy)
  }) {
    PageIntro("Choose a username", "From now on you sign in with Google, without a password.")
    LwField(
      form.username, form::type, "Username", Modifier.padding(horizontal = Space.gutter).padding(top = Space.m).semantics { contentType = ContentType.NewUsername },
      help = "Your friends see this name.", error = form.problem, enabled = !form.busy && !form.expired, keyboardType = KeyboardType.Ascii, maxLength = 32, onDone = submit,
    )
    form.pageProblem?.let { Notice(it, Modifier.padding(top = Space.s), kind = NoticeKind.Danger, icon = LwIcons.Error) }
    Notice("Already on LinkWell with a password? Sign in with that instead. This makes a new, empty account.", Modifier.padding(top = Space.s), icon = LwIcons.Info)
  }
