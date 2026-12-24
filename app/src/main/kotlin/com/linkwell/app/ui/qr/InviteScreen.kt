package com.linkwell.app.ui.qr

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.AppContainer
import com.linkwell.app.MainActivity
import com.linkwell.app.app
import com.linkwell.app.ui.common.WorkModel
import com.linkwell.app.ui.common.dayAndTime
import com.linkwell.app.ui.common.dayOf
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ConfirmDialog
import com.linkwell.app.ui.components.DialogText
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwDialog
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwRow
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.NoticeKind
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.SectionTitle
import com.linkwell.app.ui.components.SkeletonRows
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
import com.linkwell.app.ui.theme.isLargeText
import com.linkwell.core.account.AccountFlows
import com.linkwell.core.account.SignUpInvite
import com.linkwell.core.account.SignUpInvites
import com.linkwell.core.hub.HubException

// Sign-up links for people without an account. Unlike a chat code such a link is made to be sent, but it is still a secret: it is
// kept only in the ViewModel and, encrypted, by core (SignUpTokens); never in a log, a navigation key or saved state.

/** Whether to offer "Invite someone new"; follows what the server says it can do. */
@Composable
internal fun rememberCanInvite(): Boolean {
  val container = LocalContext.current.app.container
  val session by container.session.collectAsStateWithLifecycle()
  val read by container.capsRead.collectAsStateWithLifecycle()
  return remember(session, read) { session?.caps?.userInvites == true }
}

internal class InviteModel(private val container: AppContainer) : WorkModel() {
  /** Null until the server answered once. */
  var invites by mutableStateOf<SignUpInvites?>(null)
    private set
  /** The one whose code is on the screen. */
  var shown by mutableStateOf<SignUpInvite?>(null)
    private set
  var problem by mutableStateOf<String?>(null)
    private set
  var making by mutableStateOf(false)
    private set
  /** Id of the one that is being taken back. */
  var ending by mutableStateOf<String?>(null)
    private set

  init { load() }

  private fun flows(): AccountFlows = (container.session.value ?: throw HubException.Unauthorized("Not signed in")).flows

  fun load() {
    var now: SignUpInvites? = null
    problem = null
    work(failed = { problem = friendlyError(it) }, done = { invites = now }) { now = flows().signUpInvites() }
  }

  fun make() {
    if (busy) return
    problem = null
    making = true
    var made: SignUpInvite? = null
    work(failed = { e ->
      making = false
      val told = invites?.let { refused(it, e) }
      if (told != null) invites = told else problem = friendlyError(e)
    }, done = {
      making = false
      invites = invites?.let { SignUpInvites(listOfNotNull(made) + it.open, it.limit, (it.remaining - 1).coerceAtLeast(0)) }
      shown = made
    }) { made = flows().newSignUpInvite() }
  }

  fun show(invite: SignUpInvite) { if (invite.link != null) shown = invite }

  /** Somebody may have used it meanwhile. */
  fun hide() { shown = null; load() }

  fun takeBack(id: String) {
    if (busy) return
    problem = null
    ending = id
    var now: SignUpInvites? = null
    work(failed = { ending = null; problem = friendlyError(it) }, done = {
      ending = null
      invites = now ?: invites?.let { old -> SignUpInvites(old.open.filter { it.id != id }, old.limit, old.remaining) }
    }) {
      flows().takeBackSignUpInvite(id)
      now = runCatching { flows().signUpInvites() }.getOrNull()
    }
  }
}

/** "Invite someone new": make a link for one person, see which ones are open, take one back. Offered only with [rememberCanInvite]. */
@Composable
fun InviteScreen(back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val session by container.session.collectAsStateWithLifecycle()
  val model = viewModel(key = "invite-${session?.identity?.deviceId}") { InviteModel(container) }
  var ending by remember { mutableStateOf<SignUpInvite?>(null) }
  val shown = model.shown
  if (shown?.link != null) {
    BackHandler { model.hide() }
    InviteCode(shown, back = model::hide, send = { sendInvite(context, shown) })
  } else {
    InviteContent(model.invites, model.problem, model.busy, model.making, model.ending, make = model::make, show = model::show, takeBack = { ending = it }, retry = model::load, back = back)
  }
  ending?.let { invite ->
    ConfirmDialog(
      "Take back this invite?", "Its link stops working. Someone who already used it keeps their account.", "Take back", { ending = null },
    ) { model.takeBack(invite.id) }
  }
}

@Composable
internal fun InviteContent(
  invites: SignUpInvites?, problem: String?, busy: Boolean, making: Boolean, ending: String?,
  make: () -> Unit, show: (SignUpInvite) -> Unit, takeBack: (SignUpInvite) -> Unit, retry: () -> Unit, back: () -> Unit,
) = LwScreen(title = "Invite someone new", back = back, bottom = if (invites == null) null else ({
  SlowNote(making)
  LwButton("Make an invite", make, Modifier.fillMaxWidth(), enabled = invites.remaining > 0 && (making || !busy), busy = making)
})) {
  PageIntro("For a friend without LinkWell", "You send them a link. With it they make their own account. Each link works once, for one person, and for 7 days.")
  if (invites == null) {
    if (problem != null) Notice(problem, icon = LwIcons.CloudOff, action = "Try again", onAction = retry)
    else { SkeletonRows(2); SlowNote(true, Modifier.padding(horizontal = Space.gutter)) }
    return@LwScreen
  }
  Text(
    remainingLine(invites), style = MaterialTheme.typography.titleMedium, color = LinkWellTheme.colors.ink,
    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.s),
  )
  problem?.let { Notice(it, kind = NoticeKind.Danger, icon = LwIcons.Error) }
  if (invites.open.isNotEmpty()) {
    SectionTitle("Not used yet", Modifier.padding(top = Space.m))
    invites.open.forEach { InviteRow(it, enabled = !busy, ending = ending == it.id, show = { show(it) }, takeBack = { takeBack(it) }) }
  }
}

@Composable
private fun InviteRow(invite: SignUpInvite, enabled: Boolean, ending: Boolean, show: () -> Unit, takeBack: () -> Unit) {
  val button: @Composable () -> Unit = { LwButton("Take back", takeBack, kind = ButtonKind.Text, enabled = enabled, busy = ending) }
  LwRow(
    "Made ${dayAndTime(invite.createdAt)}", inviteDetail(invite), subtitleLines = 4,
    leading = if (isLargeText) null else ({ Icon(LwIcons.Link, null, tint = LinkWellTheme.colors.inkSoft) }),
    trailing = if (isLargeText) null else button, onClick = show.takeIf { invite.link != null },
  )
  // At large text sizes the button would squeeze the text.
  if (isLargeText) Box(Modifier.padding(start = Space.s)) { button() }
}

/** The code and the way to send it. */
@Composable
internal fun InviteCode(invite: SignUpInvite, back: () -> Unit, send: () -> Unit) =
  CodePage("Invite one person", "Works once, ${until(invite)}. Send it only to the person it is for.", Frame.Ready(invite.link.orEmpty()), {}, null, back, done = back, send = send) {
    Tell("Send the link. Or let them scan this with their phone's camera.")
    Tell("Once they have an account, tap “New chat” and show them your code.")
  }

/** A sign-up link was opened or scanned on a phone that has an account. It is not used up. */
@Composable
internal fun NotForYouDialog(onDismiss: () -> Unit) = LwDialog("This link is for someone new", onDismiss, buttons = { LwButton("Close", onDismiss, Modifier.fillMaxWidth()) }) {
  DialogText("It makes a new account, and you already have one. The link still works for the person it is meant for.")
}

private fun sendInvite(context: Context, invite: SignUpInvite) {
  val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, inviteMessage(invite))
  // Not into a LinkWell chat: whoever is there has an account.
  val chooser = Intent.createChooser(send, "Send the link").putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, MainActivity::class.java)))
  runCatching { context.startActivity(chooser) }
}

// ---- words ----

/** What the friend gets. [SignUpInvite.link] is found in it when they paste all of it (readSignUpLink). */
internal fun inviteMessage(invite: SignUpInvite): String =
  "Let's chat on LinkWell.\n1. Get the app for Android: ${invite.server}\n2. Open this link to make your account: ${invite.link}\nThe link is only for you. It works once, ${until(invite)}."

private fun until(invite: SignUpInvite): String = dayOf(invite.expiresAt).let { if (it.isEmpty()) "for 7 days" else "until $it" }

internal fun inviteDetail(invite: SignUpInvite): String =
  "Works ${until(invite)}. " + if (invite.link != null) "Tap to show it again." else "Its link isn't on this phone."

internal fun remainingLine(i: SignUpInvites): String = when {
  i.limit <= 0 -> INVITES_OFF
  i.remaining > 0 -> "You can invite ${if (i.remaining == 1) "1 more person" else "${i.remaining} more people"}."
  i.open.isNotEmpty() -> "$NONE_LEFT Take back one that nobody used, and you can make a new one."
  else -> "$NONE_LEFT You could invite ${if (i.limit == 1) "1 person" else "${i.limit} people"}."
}

private const val NONE_LEFT = "You have no invites left."
internal const val INVITES_OFF = "You can't invite people right now. Ask the person who runs LinkWell."

/** The server refused a new invite because things changed since [old]: what is true now, for [remainingLine]. Null for any other failure. */
internal fun refused(old: SignUpInvites, e: Throwable): SignUpInvites? = when (e) {
  is HubException.Forbidden -> SignUpInvites(old.open, limit = 0, remaining = 0)
  is HubException.Conflict -> SignUpInvites(old.open, old.limit, remaining = 0)
  else -> null
}
