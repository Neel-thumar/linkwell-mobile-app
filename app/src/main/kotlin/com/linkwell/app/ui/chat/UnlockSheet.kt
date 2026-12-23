package com.linkwell.app.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.linkwell.app.ui.components.LwIcons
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
  SheetRow("Scan their code", LwIcons.Scan, detail = "${person ?: "Anyone in this chat"} opens it, taps the name, then Show code.", onClick = onChatCode)
  SheetRow("Scan my other phone", LwIcons.Phone, detail = "There, open You, then Add another phone, then Show code.", onClick = onPhoneCode)
  SheetRow("Type a chat key", LwIcons.Keyboard, detail = "Advanced", onClick = onType)
}
