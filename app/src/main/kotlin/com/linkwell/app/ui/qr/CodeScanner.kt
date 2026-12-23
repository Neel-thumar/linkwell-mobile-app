package com.linkwell.app.ui.qr

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.linkwell.app.app
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.core.agent.AgentLinks
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.launch

/**
 * "Scan a code" everywhere in the app (package B owns it; A, C, E and the AI chats call it). Returns the function that opens the scanner.
 * What was scanned is recognised here:
 * - a chat code goes to container.pendingChatCode and navigation asks "Chat with Priya?" (JoinChatKey), signed in or out;
 *   pass [onChat] to handle it in place (the unlock sheet);
 * - an AI chat's phone link goes to container.pendingAgentLink (AgentJoinKey);
 * - a phone-adding code goes to [onPhone] (sign-in, unlock from my other phone), else a sentence says where to scan it;
 * - anything else: "This isn't a LinkWell code."
 */
@Composable
fun rememberCodeScanner(snackbar: SnackbarHostState, onPhone: ((QrLink.Pair) -> Unit)? = null, onChat: ((QrLink.Join) -> Unit)? = null): () -> Unit {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val phone = rememberUpdatedState(onPhone)
  val chat = rememberUpdatedState(onChat)
  return {
    scope.launch {
      val text = runCatching { scanQr(context) }.getOrElse { snackbar.showSnackbar(friendlyError(it)); null } ?: return@launch
      val agent = AgentLinks.parse(text)
      val link = QrLink.parse(text)
      when {
        agent != null -> context.app.container.pendingAgentLink.value = agent
        AgentLinks.isAgentSeatLink(text) -> snackbar.showSnackbar("That link is for your AI agent. Paste it into your AI app.")
        link is QrLink.Join -> chat.value?.invoke(link) ?: run { context.app.container.pendingChatCode.value = link }
        link is QrLink.Pair -> phone.value?.invoke(link) ?: run { snackbar.showSnackbar("That code adds a new phone. Scan it on the new phone.") }
        else -> snackbar.showSnackbar("This isn't a LinkWell code.")
      }
    }
  }
}
