package com.linkwell.app.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwSheet
import com.linkwell.app.ui.components.ReactionPicker
import com.linkwell.app.ui.components.SheetRow
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState

internal val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

enum class MessageAction { Retry, Reply, Star, Unstar, Copy, Forward, SaveFile, ShareFile, Edit, Delete }

/** What can be done with a message right now. */
@Immutable
data class MessageCan(val react: Boolean, val deleteForEveryone: Boolean, val actions: List<MessageAction>)

/** [protocol]: the chat carries edits, reactions and deletes (not a plain text chat). */
internal fun messageCan(m: ChatMessage, a: Attachment?, canWrite: Boolean, protocol: Boolean, starred: Boolean): MessageCan {
  val there = m.serverId != null
  val changeable = m.mine && there && canWrite && protocol
  val readable = !m.body.isNullOrBlank() && (m.content == Content.TEXT || m.content == Content.MEDIA)
  return MessageCan(
    react = protocol && there && canWrite, deleteForEveryone = changeable,
    actions = buildList {
      if (m.mine && m.state == SendState.FAILED) add(MessageAction.Retry)
      if (there && canWrite) add(MessageAction.Reply)
      add(if (starred) MessageAction.Unstar else MessageAction.Star)
      if (readable) add(MessageAction.Copy)
      if (readable && m.content == Content.TEXT) add(MessageAction.Forward)
      if (a?.state == AttState.READY && a.path != null) { add(MessageAction.SaveFile); add(MessageAction.ShareFile) }
      if (changeable && m.content == Content.TEXT) add(MessageAction.Edit)
      add(MessageAction.Delete)
    },
  )
}

@Composable
internal fun MessageActionsSheet(words: String, state: String?, can: MessageCan, myReaction: String?, onDismiss: () -> Unit, onReact: (String) -> Unit, onAction: (MessageAction) -> Unit) =
  LwSheet(onDismiss) { MessageActionRows(words, state, can, myReaction, onReact, onAction) }

@Composable
internal fun MessageActionRows(words: String, state: String?, can: MessageCan, myReaction: String?, onReact: (String) -> Unit, onAction: (MessageAction) -> Unit) = Column {
  // Which message this is about.
  Text(
    words, style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis,
    modifier = Modifier.padding(horizontal = Space.gutter),
  )
  // What the ticks mean, in a word.
  state?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = LinkWellTheme.colors.ink, modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.xs)) }
  Spacer(Modifier.height(Space.m))
  if (can.react) ReactionPicker(QUICK_REACTIONS, myReaction, onReact, Modifier.padding(bottom = Space.s))
  can.actions.forEach { a ->
    if (a == MessageAction.Delete) HorizontalDivider(Modifier.padding(vertical = Space.xs), color = LinkWellTheme.colors.line)
    when (a) {
      MessageAction.Retry -> SheetRow("Try again", LwIcons.Refresh) { onAction(a) }
      MessageAction.Reply -> SheetRow("Reply", LwIcons.Reply) { onAction(a) }
      MessageAction.Star -> SheetRow("Star", LwIcons.Star) { onAction(a) }
      MessageAction.Unstar -> SheetRow("Remove star", LwIcons.StarFill) { onAction(a) }
      MessageAction.Copy -> SheetRow("Copy text", LwIcons.Copy) { onAction(a) }
      MessageAction.Forward -> SheetRow("Forward", LwIcons.Forward) { onAction(a) }
      MessageAction.SaveFile -> SheetRow("Save to this phone", LwIcons.Download) { onAction(a) }
      MessageAction.ShareFile -> SheetRow("Send to another app", LwIcons.Share) { onAction(a) }
      MessageAction.Edit -> SheetRow("Edit", LwIcons.Edit) { onAction(a) }
      MessageAction.Delete -> SheetRow("Delete", LwIcons.Delete, danger = true) { onAction(a) }
    }
  }
}
