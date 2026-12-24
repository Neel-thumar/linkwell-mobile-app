package com.linkwell.app.ui.qr

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.common.MlKitException
import com.linkwell.app.app
import com.linkwell.app.ui.auth.isSignUpLink
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.core.agent.AgentLink
import com.linkwell.core.agent.AgentLinks
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * "Scan a code" everywhere in the app. Returns the function that opens the scanner.
 * What was scanned is recognised here:
 * - a chat code goes to container.pendingChatCode and navigation asks "Chat with Priya?" (JoinChatKey), signed in or out. That screen
 *   answers for used codes, my own code, another server and chats I am already in. Pass [onChat] to handle it in place (the unlock
 *   sheet) with container.joinChat;
 * - an AI chat's phone link goes to container.pendingAgentLink (AgentJoinKey);
 * - a phone-adding code goes to [onPhone] (sign-in, unlock from my other phone), else a sentence says where to scan it;
 * - a sign-up link goes to container.pendingSignUp: the sign-up page takes it, or navigation says that it is for somebody new;
 * - anything else: "This isn't a LinkWell code."
 * The scanned text holds secrets: it is never logged, shown or saved.
 */
@Composable
fun rememberCodeScanner(snackbar: SnackbarHostState, onPhone: ((QrLink.Pair) -> Unit)? = null, onChat: ((QrLink.Join) -> Unit)? = null): () -> Unit {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val here = remember { ScanCaller() }
  here.onPhone = rememberUpdatedState(onPhone).value
  here.onChat = rememberUpdatedState(onChat).value
  DisposableEffect(here) { here.alive = true; onDispose { here.alive = false } }
  return remember(context, scope, snackbar, here) {
    {
      if (!here.scanning) {
        here.scanning = true
        // Not in the screen's scope: the app lock may take the screen away while the scanner covers it, and the code must not be lost.
        AppScope.launch(Dispatchers.Main.immediate) {
          try {
            val text = scanQr(context)
            if (text != null) handle(text, here, context.app.container.let { c ->
              Routes(
                chat = { link ->
                  val waiting = c.session.value == null && c.pendingChatCode.value != null
                  c.pendingChatCode.value = link
                  // The question about it is already open below the sign-in pages.
                  if (waiting) scope.say(snackbar, "We kept this code. First, set up your account.")
                },
                agent = { c.pendingAgentLink.value = it },
                computer = { c.pendingComputer.value = it },
                signUp = { c.pendingSignUp.value = it },
                say = { scope.say(snackbar, it) },
              )
            })
          } catch (e: Exception) {
            scope.say(snackbar, scannerError(e))
          } finally {
            here.scanning = false
          }
        }
      }
    }
  }
}

private class ScanCaller {
  var alive = false
  var scanning = false
  var onPhone: ((QrLink.Pair) -> Unit)? = null
  var onChat: ((QrLink.Join) -> Unit)? = null
}

private class Routes(val chat: (QrLink.Join) -> Unit, val agent: (AgentLink) -> Unit, val signUp: (String) -> Unit, val computer: (QrLink.Computer) -> Unit, val say: (String) -> Unit)

private fun handle(text: String, caller: ScanCaller, to: Routes) {
  when (val s = recognise(text)) {
    is Scanned.Chat -> caller.onChat?.takeIf { caller.alive }?.invoke(s.link) ?: to.chat(s.link)
    is Scanned.Phone -> caller.onPhone?.let { if (caller.alive) it(s.link) } ?: to.say("This code adds a new phone. Scan it on the new phone, under “I already use LinkWell”.")
    is Scanned.AiChat -> to.agent(s.link)
    is Scanned.Terminal -> to.computer(s.link)
    is Scanned.SignUp -> to.signUp(s.link)
    Scanned.ForAiAgent -> to.say("This link is for your AI agent. Paste it into your AI app.")
    Scanned.Unknown -> to.say(NOT_OURS)
  }
}

/** What a scanned text is. No toString of the contents: the links are secrets. */
internal sealed interface Scanned {
  class Chat(val link: QrLink.Join) : Scanned
  class Phone(val link: QrLink.Pair) : Scanned
  class AiChat(val link: AgentLink) : Scanned
  /** A computer that offers its terminal. */
  class Terminal(val link: QrLink.Computer) : Scanned
  /** An invitation to make an account. */
  class SignUp(val link: String) : Scanned
  /** The AI agent's own link: a phone must not use it up. */
  data object ForAiAgent : Scanned
  data object Unknown : Scanned
}

internal fun recognise(text: String): Scanned {
  AgentLinks.parse(text)?.let { return Scanned.AiChat(it) }
  if (AgentLinks.isAgentSeatLink(text)) return Scanned.ForAiAgent
  if (isSignUpLink(text)) return Scanned.SignUp(text.trim())
  return when (val link = QrLink.parse(text)) {
    is QrLink.Join -> if (link.inviteToken.isBlank()) Scanned.Unknown else Scanned.Chat(link)
    is QrLink.Pair -> if (link.code.isBlank()) Scanned.Unknown else Scanned.Phone(link)
    is QrLink.Computer -> Scanned.Terminal(link)
    null -> Scanned.Unknown
  }
}

internal const val NOT_OURS = "This isn't a LinkWell code."

/** The scanner belongs to Google Play services, which may still have to download it. */
private fun scannerError(e: Exception): String =
  if (e is MlKitException) "The scanner isn't ready yet. Check your internet and try again in a minute." else friendlyError(e)

/** Does nothing when the screen is gone. */
private fun CoroutineScope.say(snackbar: SnackbarHostState, text: String) { launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) } }
