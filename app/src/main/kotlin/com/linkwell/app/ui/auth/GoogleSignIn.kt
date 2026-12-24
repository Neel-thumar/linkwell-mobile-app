package com.linkwell.app.ui.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.linkwell.app.app
import com.linkwell.app.ui.common.WorkModel
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.Identity
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// "Continue with Google" (hub feature `google-app-login`): the phone's own account dialog gives an ID token, the hub says who that is.
// The token and the hub's ticket are secrets: memory only, never logged.

/** Google sign-in as the server offers it. [clientId]: whom the token is for. [signUp]: new people may come in this way. */
data class GoogleWay(val clientId: String, val signUp: Boolean)

/** Google's dialog did not give an account; [say] is for the person. */
internal class GoogleProblem(val say: String) : Exception(say)

/**
 * Opens Google's dialog and returns the ID token; null when the person closed it.
 * Google's answer names only its own error codes, so its message may be logged.
 */
internal suspend fun askGoogle(activity: Activity, clientId: String): String? = withContext(Dispatchers.Main) {
  try {
    val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build()).build()
    val got = CredentialManager.create(activity).getCredential(activity, request).credential
    if (got !is CustomCredential || got.type !in GOOGLE_TYPES) throw GoogleProblem(GOOGLE_FAILED)
    GoogleIdTokenCredential.createFrom(got.data).idToken
  } catch (e: GetCredentialException) {
    Log.w("LinkWell", "Google sign-in: ${e.type} ${e.message}")
    dialogProblem(e)?.let { throw GoogleProblem(it) }
  }
}

private val GOOGLE_TYPES = setOf(GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL, GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL)
internal const val GOOGLE_FAILED = "Google sign-in isn't working right now. Try again later, or use another way."
internal const val GOOGLE_NO_ACCOUNT = "There is no Google account on this phone yet. Add one in your phone's settings, then try again."

/** Null: the person closed the dialog, which is no problem. */
internal fun dialogProblem(e: GetCredentialException): String? = when (e) {
  // Google also reports its own failures as "cancelled", for example "[16] Account reauth failed." when this build has no OAuth
  // client in the Google Cloud project. Those carry a number, but so does a person closing the dialog: "[16] Cancelled by user."
  is GetCredentialCancellationException -> e.message.orEmpty().let { m ->
    GOOGLE_FAILED.takeIf { m.trimStart().startsWith("[") && !m.contains("cancelled by user", ignoreCase = true) && !m.contains("canceled by user", ignoreCase = true) }
  }
  is GetCredentialInterruptedException -> "That was interrupted. Please try again."
  is NoCredentialException -> GOOGLE_NO_ACCOUNT
  else -> GOOGLE_FAILED
}

/** Why it did not work, for a page that signs in or up. */
internal fun googleProblem(e: Throwable): String = when (e) {
  is GoogleProblem -> e.say
  is HubException.Unauthorized -> "LinkWell couldn't sign you in with this Google account. Try again, or ask the person who runs LinkWell."
  is HubException.Forbidden -> "Nobody on LinkWell uses this Google account, and LinkWell isn't taking new people right now."
  is HubException.Server -> if (e.status == 503) "LinkWell can't reach Google right now. Try again in a minute." else friendlyError(e)
  else -> friendlyError(e)
}

/** Same for signing in to the account whose chats are on this phone. */
internal fun googleAgainProblem(e: Throwable, owner: String?): String = if (e is DifferentAccountException) passwordProblem(e, owner) else googleProblem(e)

/** Forgets on this phone which Google account was used, so the next person is asked. Best effort. */
internal suspend fun forgetGoogle(context: Context) {
  runCatching { withTimeoutOrNull(3_000) { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) } }
}

private fun hasPlayServices(context: Context): Boolean =
  runCatching { GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS }.getOrDefault(false)

/**
 * Google sign-in at [server], or null: the server doesn't have it, it is not LinkWell's own server ([AppContainer.googleAt]), or
 * the phone has no Google Play services. What the server said last counts at once; it is asked again meanwhile.
 */
@Composable
internal fun rememberGoogle(server: String? = null): GoogleWay? {
  val context = LocalContext.current
  val container = context.app.container
  val possible = remember { hasPlayServices(context) }
  var way by remember(server) { mutableStateOf(container.googleAt(server)) }
  LaunchedEffect(server) { if (possible) way = container.askGoogleAt(server) }
  return way.takeIf { possible }
}

/** How somebody proves again that this phone's account is theirs. */
internal enum class Proof { PASSWORD, GOOGLE, EITHER }

/** [identity] null: nobody knows whose chats these are. A phone added with a code never learned how its account signs in. */
internal fun proofFor(identity: Identity?, google: GoogleWay?): Proof = when {
  google == null -> Proof.PASSWORD
  identity == null || !identity.canManage -> Proof.EITHER
  identity.viaGoogle -> Proof.GOOGLE
  else -> Proof.PASSWORD
}

/** The button on the signed-out pages. A new person goes on to [GoogleNameScreen] by way of AppContainer.newGooglePerson. */
internal class GoogleForm : WorkModel() {
  var problem by mutableStateOf<String?>(null)
    private set

  fun start(activity: Activity, container: com.linkwell.app.AppContainer, way: GoogleWay) {
    if (busy) return
    problem = null
    work(failed = { problem = googleProblem(it) }) { askGoogle(activity, way.clientId)?.let { container.signInWithGoogle(it) } }
  }
}

/** What to do on a tap; does nothing without an activity (previews). */
@Composable
internal fun googleTap(form: GoogleForm, way: GoogleWay?): () -> Unit {
  val activity = LocalActivity.current
  val container = LocalContext.current.app.container
  return { if (activity != null && way != null) form.start(activity, container, way) }
}

@Composable
internal fun GoogleButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false) =
  LwButton("Continue with Google", onClick, modifier, ButtonKind.Secondary, LwIcons.Google, enabled = enabled, busy = busy, iconTint = Color.Unspecified)
