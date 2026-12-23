package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.AddPhoneKey
import com.linkwell.app.app
import com.linkwell.app.data.LocalCounts
import com.linkwell.app.sync.Connection
import com.linkwell.app.ui.common.plural
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space

/** What signing out deletes. */
internal data class Loss(val counts: LocalCounts, val aiChats: Int)

/**
 * The only place where a person can wipe their only copy of their chats. So, in this order: what goes, how to keep it,
 * and last (never pinned, never highlighted) the button that deletes.
 */
@Composable
fun SignOutScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val app = LocalContext.current.app
  val container = app.container
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val save = rememberSaveAllChats(snackbar)
  val saving by ChatSaver.state.collectAsStateWithLifecycle()
  val online by container.network.online.collectAsStateWithLifecycle()
  val connection by app.sync.connection.collectAsStateWithLifecycle()
  val endedByServer by container.signedOutByHub.collectAsStateWithLifecycle()
  val unreadable by container.unreadableSignIn.collectAsStateWithLifecycle()
  var loss by remember { mutableStateOf<Loss?>(null) }
  // The delete button waits for the count, but a failed count must not trap anyone.
  var counted by remember { mutableStateOf(false) }
  // Counted again when coming back (from adding a phone) and after a save.
  val lifecycle = LocalLifecycleOwner.current
  LaunchedEffect(lifecycle, saving is SaveState.Saved) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      runCatching { Loss(container.localCounts(), container.db.agents().rooms().size) }.onSuccess { loss = it }
      counted = true
    }
  }
  SignOutContent(
    loss, counted, saving, offline = !online || connection == Connection.NO_INTERNET || connection == Connection.CANT_CONNECT, keep = when { unreadable != null -> if (unreadable?.canSignIn == true) "Go back and try again, or enter your password. Then nothing is deleted." else "Go back and try again. Then nothing is deleted."; endedByServer -> "Go back and enter your password. Then nothing is deleted."; else -> null },
    busy = runner.busy, snackbar = snackbar, onAddPhone = { open(AddPhoneKey) }, onSave = save,
    // Navigation leaves by itself once the session is gone.
    onSignOut = { runner.run { container.signOut(); ChatSaver.forget() } }, back = back,
  )
}

internal fun lossText(loss: Loss): String {
  val c = loss.counts
  val chats = if (c.messages == 0) "There are no messages on this phone." else "${plural(c.messages, "message")} in ${plural(c.chats, "chat")} will be deleted from this phone."
  return listOfNotNull(
    chats,
    when (c.unsent) { 0 -> null; 1 -> "1 of them was never sent. Nobody else has it."; else -> "${c.unsent} of them were never sent. Nobody else has them." },
    if (loss.aiChats > 0) "Your ${plural(loss.aiChats, "AI chat")} will be deleted too. A saved copy doesn't include ${if (loss.aiChats == 1) "it" else "them"}." else null,
  ).joinToString(" ")
}

/** [keep]: how to keep everything instead, when this phone's sign-in ended or cannot be read. */
@Composable
internal fun SignOutContent(
  loss: Loss?, counted: Boolean, saving: SaveState, offline: Boolean, keep: String?, busy: Boolean, snackbar: SnackbarHostState? = null,
  onAddPhone: () -> Unit, onSave: () -> Unit, onSignOut: () -> Unit, back: () -> Unit,
) = LwScreen(title = "Sign out", back = back, snackbar = snackbar) {
  val something = loss == null || loss.counts.messages > 0
  PageIntro("Sign out of this phone?", "Your messages and photos here will be deleted. LinkWell can't bring them all back.")
  loss?.let { Notice(lossText(it), icon = LwIcons.Warning, kind = NoticeKind.Danger) }
  keep?.let { Notice(it, title = "You can keep everything", icon = LwIcons.Key, action = "Go back", onAction = back) }
  if (something) {
    SectionTitle("Keep your chats first", Modifier.padding(top = Space.l))
    Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.l)) {
      // Without a valid sign-in this phone can't make a code.
      if (keep == null) Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
        LwButton("Add another phone first", onAddPhone, Modifier.fillMaxWidth(), ButtonKind.Secondary, LwIcons.Phone, enabled = !busy)
        Explain("Your chats and recent messages come over to it. Older ones don't.")
      }
      SaveChatsButton(saving, loss?.counts, onSave, enabled = !busy)
    }
  }
  HorizontalDivider(Modifier.padding(horizontal = Space.gutter).padding(top = Space.xl), color = LinkWellTheme.colors.line)
  Column(Modifier.padding(horizontal = Space.gutter).padding(top = Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
    if (offline) Explain("You're offline, so LinkWell may keep listing this phone as signed in.")
    if (saving is SaveState.Saving) Explain("Wait until your chats are saved.")
    LwButton(
      "Sign out and delete", onSignOut, Modifier.fillMaxWidth(), ButtonKind.Danger, enabled = counted && saving !is SaveState.Saving, busy = busy, busyText = "Signing out",
    )
    SlowNote(busy)
  }
}
