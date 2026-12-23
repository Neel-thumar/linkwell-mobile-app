package com.linkwell.app.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.linkwell.app.ui.common.TAP_YOU
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwLink
import com.linkwell.app.ui.components.LwSheet
import com.linkwell.app.ui.components.SheetRow
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space

/** The ways to open a chat this phone has no key for (spec 4.9). [person]: the other one in a two-person chat, null in a group. */
@Composable
internal fun UnlockSheet(person: String?, onDismiss: () -> Unit, onChatCode: () -> Unit, onPhoneCode: () -> Unit, onType: () -> Unit) =
  LwSheet(onDismiss, "Unlock this chat") { UnlockRows(person, { onDismiss(); onChatCode() }, { onDismiss(); onPhoneCode() }, { onDismiss(); onType() }) }

@Composable
internal fun UnlockRows(person: String?, onChatCode: () -> Unit, onPhoneCode: () -> Unit, onType: () -> Unit) = Column {
  Text(
    "You need a code from someone who can already read it.", style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft,
    modifier = Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.s),
  )
  SheetRow("Scan their code", LwIcons.Scan, detail = if (person != null) "On $person's phone: open your chat, tap your name at the top, then Show code. Scan it here." else "On the phone of someone in this group: open the chat, tap its name at the top, then Add people. Scan the code here.", onClick = onChatCode)
  SheetRow("Scan my other phone", LwIcons.Phone, detail = "On your other phone: $TAP_YOU, then Add another phone, then Show code.", onClick = onPhoneCode)
  LwLink("Type a chat key", onType, Modifier.padding(horizontal = Space.m).padding(top = Space.s))
}
