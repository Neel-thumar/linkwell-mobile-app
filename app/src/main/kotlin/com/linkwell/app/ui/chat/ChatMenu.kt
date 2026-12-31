package com.linkwell.app.ui.chat

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.DialogText
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwDialog
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwMenu
import com.linkwell.app.ui.components.LwMenuDivider
import com.linkwell.app.ui.components.LwMenuItem
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.theme.Space

enum class ChatMenuItem { Voice, Search, Photos, AddPeople, Wallpaper, Info, Leave }

/**
 * The ⋮ menu inside a chat: a dropdown under its button (owner's preference), at most six items. Put it in the same Box as the button.
 * [canLeave] is false for an owner, who deletes the chat in Chat info instead. Saving, stars and deleting messages are there too.
 */
@Composable
fun ChatMenu(expanded: Boolean, canAdd: Boolean, canLeave: Boolean, canTalk: Boolean, onDismiss: () -> Unit, onPick: (ChatMenuItem) -> Unit) = LwMenu(expanded, onDismiss) {
  fun pick(item: ChatMenuItem): () -> Unit = { onDismiss(); onPick(item) }
  if (canTalk) LwMenuItem("Voice mode", LwIcons.Speaking, onClick = pick(ChatMenuItem.Voice))
  LwMenuItem("Search", LwIcons.Search, onClick = pick(ChatMenuItem.Search))
  LwMenuItem("Photos and files", LwIcons.Photos, onClick = pick(ChatMenuItem.Photos))
  if (canAdd) LwMenuItem("Add people", LwIcons.PersonAdd, onClick = pick(ChatMenuItem.AddPeople))
  // Also in Chat info, so it is the one that gives way.
  if (!(canTalk && canAdd && canLeave)) LwMenuItem("Wallpaper", LwIcons.Palette, onClick = pick(ChatMenuItem.Wallpaper))
  LwMenuItem("Chat info", LwIcons.Info, onClick = pick(ChatMenuItem.Info))
  if (canLeave) {
    LwMenuDivider()
    LwMenuItem("Leave", LwIcons.Logout, danger = true, onClick = pick(ChatMenuItem.Leave))
  }
}

/** Stays open while the server is asked, so the tap is answered at once. */
@Composable
internal fun LeaveDialog(words: Question, busy: Boolean, onDismiss: () -> Unit, onLeave: () -> Unit) = LwDialog(
  words.title, onDismiss, dismissable = !busy,
  buttons = {
    LwButton(words.confirm, onLeave, Modifier.fillMaxWidth(), ButtonKind.Danger, busy = busy)
    LwButton("Cancel", onDismiss, Modifier.fillMaxWidth(), ButtonKind.Text, enabled = !busy)
  },
) {
  DialogText(words.body)
  SlowNote(busy, Modifier.padding(horizontal = Space.xl))
}
