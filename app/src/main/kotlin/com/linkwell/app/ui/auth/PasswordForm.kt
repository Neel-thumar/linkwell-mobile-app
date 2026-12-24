package com.linkwell.app.ui.auth

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.common.Runner
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwField
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.Identity
import com.linkwell.core.hub.HubException

internal const val NO_USERNAME = "Type your username first."
internal const val NO_PASSWORD = "Type your password first."
internal const val WRONG_PASSWORD = "That username or password isn't right."

/**
 * The password of the account this phone already belongs to (sign in again, password once). Kept in `remember` only: a password
 * must not reach saved state.
 */
internal class PasswordForm(/** Whose chats are on this phone. Null when unknown. */ val owner: String?) {
  /** A phone added from a web link stores its own name as the username: that is nobody's. */
  constructor(identity: Identity?) : this(identity?.username?.takeIf { it.isNotBlank() && it != identity.deviceName })

  /** Asked for only when we don't know it, or the stored one may be the reason for a refusal. */
  var askName by mutableStateOf(owner == null)
    private set
  var username by mutableStateOf(owner.orEmpty())
    private set
  var password by mutableStateOf("")
    private set
  var problem by mutableStateOf<String?>(null)
    private set

  var nameProblem by mutableStateOf<String?>(null)
    private set
  /** Of the Google button beside the fields. */
  var googleProblem by mutableStateOf<String?>(null)
    private set

  /** What to give to the container: null = the stored name. */
  val otherName: String? get() = username.trim().takeIf { askName && it.isNotEmpty() && it != owner }

  /** The same where nothing is stored: whenever the field was shown, what is in it. */
  val nameToSend: String? get() = username.trim().takeIf { askName && it.isNotEmpty() }

  fun typeName(v: String) { username = v; nameProblem = null; problem = null }
  fun typePassword(v: String) { password = v; problem = null }
  /** Call before sending: false when something is still empty, which is then marked. */
  fun starting(): Boolean {
    nameProblem = NO_USERNAME.takeIf { askName && username.isBlank() }
    googleProblem = null
    problem = NO_PASSWORD.takeIf { password.isEmpty() }
    return nameProblem == null && problem == null
  }
  private var wantsPassword by mutableStateOf(false)
  fun usePassword() { wantsPassword = true }
  fun showsPassword(proof: Proof) = proof != Proof.GOOGLE || wantsPassword

  fun startingGoogle() { googleProblem = null; problem = null; nameProblem = null }
  fun googleFailed(e: Throwable) { googleProblem = googleAgainProblem(e, owner) }
  fun failed(e: Throwable) {
    problem = passwordProblem(e, owner)
    if (e is HubException.Unauthorized) askName = true
  }
}

/** Why signing in to this phone's own account did not work. */
internal fun passwordProblem(e: Throwable, owner: String?): String = when (e) {
  is HubException.Unauthorized -> WRONG_PASSWORD
  is DifferentAccountException ->
    if (owner != null) "That is a different account. The chats on this phone belong to $owner." else "That is a different account. The chats on this phone belong to another one."
  is HubException.Forbidden -> "LinkWell didn't allow this. Ask the person who runs LinkWell."
  else -> friendlyError(e)
}

/** The fields of [PasswordForm], with what went wrong under them. */
@Composable
internal fun PasswordFields(form: PasswordForm, busy: Boolean, onDone: () -> Unit, modifier: Modifier = Modifier, focus: FocusRequester? = null) {
  Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.l)) {
    if (form.askName) LwField(
      form.username, form::typeName, "Username", Modifier.semantics { contentType = ContentType.Username },
      enabled = !busy, error = form.nameProblem, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next, maxLength = 64,
    )
    LwField(
      form.password, form::typePassword, if (form.askName || form.owner == null) "Password" else "Password for ${form.owner}",
      Modifier.semantics { contentType = ContentType.Password }, password = true, enabled = !busy, error = form.problem,
      onDone = onDone, focus = focus,
    )
  }
}

/**
 * Signs in to this phone's own account: with Google, with the password, or either ([proofFor]). After Google a password may exist
 * too (an admin can set one), so the other way stays one tap away.
 */
@Composable
internal fun ProofFields(
  form: PasswordForm, proof: Proof, busy: Boolean, googleBusy: Boolean, google: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier, focus: FocusRequester? = null,
) = Column(modifier) {
  if (proof != Proof.PASSWORD) {
    GoogleButton(google, Modifier.fillMaxWidth(), enabled = !busy, busy = googleBusy)
    form.googleProblem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.danger, modifier = Modifier.padding(top = Space.s)) }
  }
  if (form.showsPassword(proof)) PasswordFields(form, busy, onDone, Modifier.padding(top = if (proof == Proof.PASSWORD) 0.dp else Space.l), focus)
  else LwButton("Use a password instead", form::usePassword, Modifier.fillMaxWidth().padding(top = Space.s), ButtonKind.Text, enabled = !busy)
}

/** Runs Google's dialog and then [signIn] with its token. [onDone] only when somebody was chosen. */
@Composable
internal fun rememberGoogleProof(form: PasswordForm, way: GoogleWay?, runner: Runner, onDone: () -> Unit = {}, signIn: suspend (String) -> Unit): () -> Unit {
  val activity = LocalActivity.current
  return {
    if (activity != null && way != null) {
      form.startingGoogle()
      var chosen = false
      runner.run(tag = GOOGLE, onDone = { if (chosen) onDone() }, onError = { form.googleFailed(it); true }) {
        askGoogle(activity, way.clientId)?.let { signIn(it); chosen = true }
      }
    }
  }
}

/** Tag of the [Runner] while Google is used. */
internal const val GOOGLE = "google"
