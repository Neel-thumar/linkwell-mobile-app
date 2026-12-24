package com.linkwell.app.ui.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.linkwell.app.AppContainer
import com.linkwell.app.BuildConfig
import com.linkwell.app.ui.common.WorkModel
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.core.hub.HubException
import com.linkwell.core.links.QrLink
import java.net.URI
import kotlinx.serialization.SerializationException

// Input and work of the signed-out pages. ViewModels: they survive turning the phone, and nothing here is written to saved
// state, because passwords and sign-up links are secrets.

/** "Scan from my other phone". */
internal open class PairForm : WorkModel() {
  var pairing by mutableStateOf(false)
    private set
  var pairProblem by mutableStateOf<String?>(null)
    protected set

  /** Success opens the chats by itself. */
  fun pair(container: AppContainer, link: QrLink.Pair, server: String = BuildConfig.DEFAULT_HUB_URL) {
    if (busy) return
    pairing = true
    pairProblem = null
    work(failed = { pairing = false; pairProblem = pairProblem(it) }) { container.pair(link, server) }
  }
}

internal fun pairProblem(e: Throwable): String = when (e) {
  is HubException.BadRequest, is HubException.NotFound, is HubException.Unauthorized, is HubException.Gone ->
    "This code was already used or is too old. Make a new one on your other phone."
  else -> friendlyError(e)
}

internal class SignInForm : PairForm() {
  var username by mutableStateOf("")
    private set
  var password by mutableStateOf("")
    private set
  var server by mutableStateOf(BuildConfig.DEFAULT_HUB_URL)
    private set
  var advanced by mutableStateOf(false)
  var problem by mutableStateOf<String?>(null)
    private set
  var nameProblem by mutableStateOf<String?>(null)
    private set
  var serverProblem by mutableStateOf<String?>(null)
    private set

  /** Marks what is still empty. */
  fun complete(): Boolean {
    nameProblem = NO_USERNAME.takeIf { username.isBlank() }
    problem = NO_PASSWORD.takeIf { password.isEmpty() }
    return nameProblem == null && problem == null
  }
  fun typeUsername(v: String) { username = v; nameProblem = null; problem = null }
  fun typePassword(v: String) { password = v; problem = null }
  fun typeServer(v: String) { server = v.trim(); serverProblem = null }

  fun submit(container: AppContainer) {
    if (busy || !complete()) return
    problem = null; pairProblem = null; serverProblem = null
    if (!looksLikeServer(server)) { advanced = true; serverProblem = "This isn't a server address."; return }
    val ownServer = server.trimEnd('/') != BuildConfig.DEFAULT_HUB_URL.trimEnd('/')
    work(failed = { e ->
      if (ownServer && noLinkWellThere(e)) { advanced = true; serverProblem = "There is no LinkWell at this address." }
      else problem = signInProblem(e)
    }) { container.signIn(server, username, password) }
  }
}

internal fun looksLikeServer(text: String): Boolean =
  text.isNotBlank() && runCatching { URI(AppContainer.normalize(text)).run { (scheme == "https" || scheme == "http") && !host.isNullOrBlank() } }.getOrDefault(false)

private fun noLinkWellThere(e: Throwable) = e is HubException.NotFound || e is SerializationException || e is IllegalArgumentException

internal fun signInProblem(e: Throwable): String = when (e) {
  is HubException.Unauthorized -> WRONG_PASSWORD
  is HubException.Forbidden -> "This account can't sign in on this phone. Ask the person who runs LinkWell."
  else -> friendlyError(e)
}

// ---- Signing up ----

/** An invitation to make an account: which server, and the secret that opens it. */
internal class SignUpLink(val server: String, val token: String)

private val SIGN_UP_URL = Regex("""(https?://[^\s#]+?|[\w.-]+(?::\d+)?)/signup/?#([\w.-]+)""", RegexOption.IGNORE_CASE)
private val SIGN_UP_TOKEN = Regex("""\bhubi_[\w.-]+""")

/** Finds the link in what was pasted, also inside a whole message; a bare token belongs to [defaultServer]. Null = there is none. */
internal fun readSignUpLink(text: String, defaultServer: String): SignUpLink? {
  SIGN_UP_URL.find(text)?.let { m -> return SignUpLink(m.groupValues[1], m.groupValues[2].trimEnd('.')) }
  return SIGN_UP_TOKEN.find(text)?.let { SignUpLink(defaultServer, it.value.trimEnd('.')) }
}

/** Exactly a sign-up link and nothing else, for what was scanned or opened; other sites may have a "/signup#" page too. */
internal fun isSignUpLink(text: String): Boolean = SIGN_UP_URL.matchEntire(text.trim())?.groupValues?.get(2)?.startsWith("hubi_") == true

internal fun signUpLinkProblem(text: String): String =
  if (text.isBlank()) "Paste your sign-up link here first."
  else if (QrLink.parse(text) != null) "This link is for a chat, not for a new account. Ask for a sign-up link."
  else "This isn't a sign-up link. Ask the person who invited you for one."

/** What the hub accepts (hub: packages/application accounts.ts); it checks again, this only answers sooner. */
private val USERNAME = Regex("^[a-z0-9][a-z0-9._-]{2,31}$")
private const val MIN_PASSWORD = 12
internal const val USERNAME_RULE = "Use 3 to 32 small letters or numbers. Dots and dashes are fine too."
internal const val PASSWORD_RULE = "Use 12 characters or more. A short sentence works well."

/** Which field has to change, and why. All null = fine. */
internal data class SignUpProblems(val link: String? = null, val username: String? = null, val password: String? = null, val page: String? = null)

internal fun checkSignUp(username: String, password: String) = SignUpProblems(
  username = usernameProblem(username),
  password = PASSWORD_RULE.takeIf { password.codePointCount(0, password.length) < MIN_PASSWORD },
)

internal fun usernameProblem(username: String): String? = if (username.isEmpty()) "Choose a username first." else USERNAME_RULE.takeIf { !USERNAME.matches(username) }

internal fun cleanUsername(typed: String) = typed.lowercase().filterNot(Char::isWhitespace)

/** "This Google sign-up has expired. Please start again." */
internal fun googleExpired(e: Throwable) = e is HubException.BadRequest && "expired" in e.message.orEmpty().lowercase()

/** The hub answers 400 for every mistake; its words tell which. They are only looked at, never shown. */
internal fun signUpProblems(e: Throwable): SignUpProblems {
  val said = if (e is HubException.BadRequest) e.message.orEmpty().lowercase() else ""
  return when {
    "taken" in said -> SignUpProblems(username = "Someone already has this username. Try another one.")
    "invitation" in said || "invite" in said -> SignUpProblems(link = "This link was already used or is too old. Ask for a new one.")
    "username" in said -> SignUpProblems(username = USERNAME_RULE)
    "password" in said -> SignUpProblems(password = PASSWORD_RULE)
    e is HubException.Forbidden -> SignUpProblems(page = "LinkWell isn't taking new people right now. Ask the person who gave you the link.")
    else -> SignUpProblems(page = friendlyError(e))
  }
}

internal class SignUpForm : WorkModel() {
  /** 1 = the link, 2 = username and password. */
  var step by mutableIntStateOf(1)
    private set
  var link by mutableStateOf("")
    private set
  var username by mutableStateOf("")
    private set
  var password by mutableStateOf("")
    private set
  var problems by mutableStateOf(SignUpProblems())
    private set
  private var read: SignUpLink? = null
  /** An earlier try broke off somewhere: the account may exist already, and the link be used up. */
  private var mayExist = false

  /** Named on the page when it is not the usual one: this is where the password goes. */
  val otherServer: String? get() = read?.server?.takeIf { it.trimEnd('/') != BuildConfig.DEFAULT_HUB_URL.trimEnd('/') }?.substringAfter("://")

  /** A link that was opened or scanned: straight on to the name and password. */
  fun open(v: String) { if (!busy) { typeLink(v); next() } }

  fun typeLink(v: String) { link = v; problems = SignUpProblems() }
  fun typeUsername(v: String) { username = cleanUsername(v); problems = problems.copy(username = null, page = null) }
  fun typePassword(v: String) { password = v; problems = problems.copy(password = null, page = null) }

  fun next() {
    val found = readSignUpLink(link, BuildConfig.DEFAULT_HUB_URL)?.takeIf { looksLikeServer(it.server) }
    if (found == null) { problems = SignUpProblems(link = signUpLinkProblem(link)); return }
    if (found.token != read?.token) mayExist = false
    read = found
    problems = SignUpProblems()
    step = 2
  }

  fun backToLink() { if (!busy) step = 1 }

  /** Success opens the app by itself. */
  fun submit(container: AppContainer) {
    val to = read ?: return backToLink()
    if (busy) return
    problems = checkSignUp(username, password)
    if (problems != SignUpProblems()) return
    work(failed = { e ->
      if (e !is HubException.BadRequest && e !is HubException.Forbidden) mayExist = true
      problems = signUpProblems(e)
      if (problems.link != null) step = 1
    }) {
      try {
        container.signUp(to.server, to.token, username, password)
      } catch (e: HubException.BadRequest) {
        if (!mayExist) throw e
        // "Taken" or "link used", perhaps by our own broken-off try: then this username and password open it.
        try { container.signIn(to.server, username, password) } catch (_: HubException.Unauthorized) { throw e }
      }
    }
  }
}
