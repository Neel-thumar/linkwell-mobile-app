package com.linkwell.app.ui.qr

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.AppContainer
import com.linkwell.app.ArrivalNote
import com.linkwell.app.SOME_STAY_LOCKED
import com.linkwell.app.SignInKey
import com.linkwell.app.SignUpKey
import com.linkwell.app.app
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.components.WorkingPane
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.account.ApprovalNeededException
import com.linkwell.core.account.OtherServerException
import com.linkwell.core.chat.Chat
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.HubException
import com.linkwell.core.hub.InvitePreview
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the question about a scanned code stands. */
internal sealed interface Join {
  /** [words]: what is being waited for. */
  data class Working(val words: String) : Join
  data class Ask(val name: String, val group: String?, val approval: Boolean, val noKey: Boolean, val signedIn: Boolean) : Join
  /** Signed out and the name could not be read: setting up an account is still the next step. */
  data object AskSetup : Join
  data object Own : Join
  data object Used : Join
  data object OtherLinkWell : Join
  data object Approval : Join
  data class NoAnswer(val words: String) : Join
}

/** A chat on this phone that a code belongs to. [current]: this phone already uses the very key in the code. */
private class Known(val chat: Chat, val current: Boolean)

/**
 * "Chat with Priya?" for a scanned chat code. Signed in: **Start chat** → container.joinChat → [joined]; a chat I am already in goes
 * through joinChat too (a newer key in the code becomes the current one) and opens without a question. Signed out: the two ways in;
 * the code stays in container.pendingChatCode and this screen returns after signing in. [back] forgets the code. Spec 4.1, 4.3.
 */
@Composable
fun JoinChatScreen(link: QrLink.Join, open: (NavKey) -> Unit, back: () -> Unit, joined: (chatId: String) -> Unit) {
  val container = LocalContext.current.app.container
  val session by container.session.collectAsStateWithLifecycle()
  val signedIn = session != null
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val withAccount = rememberAccountGate(snackbar)
  var code by remember(link) { mutableStateOf(link) }
  var attempt by remember { mutableIntStateOf(0) }
  var state by remember { mutableStateOf<Join>(Join.Working("Reading the code")) }
  // Another code instead of this one: navigation has this question open already, so the new code is answered here.
  val scan = rememberCodeScanner(snackbar, onChat = { container.pendingChatCode.value = it; code = it; attempt++ })
  val here = remember { booleanArrayOf(true) }
  DisposableEffect(Unit) { here[0] = true; onDispose { here[0] = false } }

  /** [known] and nothing to gain from the hub: the chat opens even when it does not answer. */
  fun join(known: Known? = null) {
    var id = ""
    runner.run(
      onDone = { if (here[0]) joined(id) },
      onError = { e ->
        when {
          known?.current == true -> { if (here[0]) joined(known.chat.id); true }
          e is ApprovalNeededException -> { state = Join.Approval; true }
          e is OtherServerException -> { state = Join.OtherLinkWell; true }
          isUsed(e) -> { state = Join.Used; true }
          state is Join.Working -> { state = Join.NoAnswer(joinError(e)); true }
          e is HubException.Forbidden -> { state = Join.NoAnswer(joinError(e)); true }
          else -> false
        }
      },
    ) {
      val used = code
      // Forgotten here and not in onDone, which does not run when the app lock has taken this screen away meanwhile.
      fun forget() { container.pendingChatCode.compareAndSet(used, null) }
      try {
        val chat = container.joinChat(used)
        id = chat.chatId
        if (chat.stillLocked > 0) ArrivalNote.leave(id, SOME_STAY_LOCKED)
      } catch (e: ApprovalNeededException) { forget(); throw e }
      forget()
    }
  }

  LaunchedEffect(code, signedIn, attempt) {
    state = Join.Working("Reading the code")
    val s = container.session.value
    try {
      if (s != null && !sameServer(code.server, s.identity.server)) { state = Join.OtherLinkWell; return@LaunchedEffect }
      var known = withContext(Dispatchers.IO) { container.chatWithKey(code) }
      val preview = if (known == null) container.previewChatCode(code) else null
      if (preview != null && s != null) known = container.chatNamed(preview)
      when {
        known != null && s!!.engine.waitingForOther(known.chat) -> state = Join.Own
        // Mine from another phone of mine counts as "already in it" too.
        s != null && s.identity.canManage && (known != null || preview?.invitedBy == s.identity.username) -> {
          state = Join.Working("Opening the chat")
          join(known)
        }
        known?.current == true -> joined(known.chat.id) // Without the account nothing more can be learned from the code.
        preview != null -> state = ask(preview, code, signedIn)
        known != null -> state = Join.Ask(known.chat.title, if (known.chat.direct) null else known.chat.title, approval = false, noKey = false, signedIn = true)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      state = when { isUsed(e) -> Join.Used; !signedIn -> Join.AskSetup; else -> Join.NoAnswer(joinError(e)) }
    }
  }

  JoinContent(
    state, busy = runner.busy, snackbar = snackbar, back = back, start = { withAccount { join() } }, retry = { attempt++ }, scan = scan,
    signUp = { open(SignUpKey) }, signIn = { open(SignInKey) },
  )
}

private fun joinError(e: Throwable) = if (e is HubException.Forbidden) "You can't join this chat. Ask the person who showed you the code." else friendlyError(e)

internal fun ask(p: InvitePreview, link: QrLink.Join, signedIn: Boolean): Join.Ask {
  val direct = link.direct || p.channelName.startsWith(Chat.DIRECT_PREFIX)
  return Join.Ask(p.invitedBy.ifBlank { "Someone" }, if (direct) null else p.channelName, p.requireApproval, noKey = link.key == null, signedIn = signedIn)
}

/** Every chat has its own random key, so the same key means the same chat. Works without a connection. */
private suspend fun AppContainer.chatWithKey(link: QrLink.Join): Known? {
  if (session.value == null) return null
  val key = link.key?.let(Enc1Key::parse) ?: return null
  for (chat in store.chats()) {
    if (!chat.gone && keys.history(chat.id).any { it.encoded == key.encoded }) return Known(chat, current = keys.key(chat.id)?.encoded == key.encoded)
  }
  return null
}

/** A two-person chat's name on the hub is made to be unique; a group's is not, so for a group the question is asked. */
private suspend fun AppContainer.chatNamed(p: InvitePreview): Known? =
  if (!p.channelName.startsWith(Chat.DIRECT_PREFIX)) null else store.chats().firstOrNull { !it.gone && it.name == p.channelName }?.let { Known(it, current = false) }

@Composable
internal fun JoinContent(
  state: Join, busy: Boolean, snackbar: SnackbarHostState?, back: () -> Unit, start: () -> Unit, retry: () -> Unit, scan: () -> Unit, signUp: () -> Unit, signIn: () -> Unit,
) = LwScreen(title = "", back = back, closes = true, snackbar = snackbar, bottom = {
  val wide = Modifier.fillMaxWidth()
  @Composable fun WaysIn() {
    LwButton("I'm new", signUp, wide)
    LwButton("I already use LinkWell", signIn, wide, ButtonKind.Secondary)
  }
  when (state) {
    is Join.Working -> Unit
    is Join.Ask -> if (state.signedIn) {
      SlowNote(busy)
      LwButton(if (state.approval) "Ask to join" else if (state.group != null) "Join group" else "Start chat", start, wide, busy = busy)
    } else WaysIn()
    Join.AskSetup -> WaysIn()
    Join.Used, Join.OtherLinkWell -> LwButton("Scan another code", scan, wide)
    Join.Own -> LwButton("Close", back, wide)
    Join.Approval -> LwButton("Done", back, wide)
    is Join.NoAnswer -> LwButton("Try again", retry, wide)
  }
}) {
  when (state) {
    is Join.Working -> WorkingPane(state.words)
    is Join.Ask -> {
      Box(Modifier.padding(horizontal = Space.gutter, vertical = Space.s)) {
        if (state.group == null) Avatar(state.name, Sizes.avatarHero) else Avatar(state.group, Sizes.avatarHero, kind = AvatarKind.Group)
      }
      if (state.signedIn) {
        PageIntro(
          if (state.group == null) "Chat with ${state.name}?" else "Join ${state.group}?",
          when {
            state.approval -> "${state.name} invited you. The group's owner has to let you in first."
            state.group != null -> "${state.name} invited you. Only people in this group can read it."
            else -> "Private: only people in this chat can read it."
          },
        )
        if (state.noKey) Notice("This link can't open the messages by itself. Ask ${state.name} to show you the chat's code in LinkWell.")
      } else PageIntro(if (state.group == null) "${state.name} wants to chat with you" else "${state.name} invites you to ${state.group}", accountFirst(state.name))
    }
    Join.AskSetup -> PageIntro("Someone wants to chat with you", accountFirst(null))
    Join.Own -> PageIntro("This is your own code", "Your friend needs to scan it.")
    Join.Used -> PageIntro("This code doesn't work", USED_CODE)
    Join.OtherLinkWell -> PageIntro("This code doesn't fit", OTHER_LINKWELL)
    Join.Approval -> PageIntro("You asked to join", "The group's owner has to let you in. Then the group appears in your chats.")
    is Join.NoAnswer -> PageIntro("That didn't work", state.words)
  }
}

/** Their code is no way into LinkWell. Whether [name] can make the link that is depends on their LinkWell: name both ways. */
internal fun accountFirst(name: String?) =
  "You need a LinkWell account first. For that you need a sign-up link. ${name ?: "Your friend"} can send you one, or ask the person who runs LinkWell for it.\n\nWe keep this code for up to 7 days."
