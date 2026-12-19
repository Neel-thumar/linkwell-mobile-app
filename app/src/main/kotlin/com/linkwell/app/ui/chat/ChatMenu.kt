package com.linkwell.app.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ChatInfoKey
import com.linkwell.app.MediaFilesKey
import com.linkwell.app.QrKey
import com.linkwell.app.StarredKey
import com.linkwell.app.WallpaperKey
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.plural
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.ActionCircle
import com.linkwell.app.ui.components.ActionColors
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.PeerAvatar
import com.linkwell.app.ui.components.SheetAction
import com.linkwell.app.ui.theme.LinkWellTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The ⋮ menu inside a chat, as a dropdown under the ⋮ button (like WhatsApp): things about the
 * conversation (search, media, wallpaper, info, starred, invite, export, clear, leave). Place it in
 * the same Box as the ⋮ button. Managing the chat in the list (pin, read/unread, rename, archive)
 * is the long-press list in ChatListScreen. [onExport] runs in the caller (its file picker must
 * outlive this menu); [onLeft] runs after leaving.
 */
@Composable
fun ChatMenu(
  chatId: String,
  expanded: Boolean,
  snackbar: SnackbarHostState,
  open: (NavKey) -> Unit,
  onDismiss: () -> Unit,
  onExport: () -> Unit,
  onSearch: () -> Unit,
  onLeft: () -> Unit = {},
) {
  val context = LocalContext.current
  val container = context.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val dao = container.db.chats()
  val chat by remember(chatId) { dao.chatFlow(chatId).map { it?.toModel() } }.collectAsStateWithLifecycle(null)
  val count by remember(chatId) { dao.messageCount(chatId) }.collectAsStateWithLifecycle(0)
  val runner = rememberRunner(snackbar)
  val lw = LinkWellTheme.colors
  var confirmClear by remember { mutableStateOf(false) }
  var confirmLeave by remember { mutableStateOf(false) }
  val c = chat ?: return
  val group = !c.direct
  fun go(key: NavKey) { onDismiss(); open(key) }

  @Composable
  fun item(label: String, icon: androidx.compose.ui.graphics.painter.Painter, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) lw.danger else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
      text = { Text(label, color = tint, style = MaterialTheme.typography.bodyLarge) },
      leadingIcon = { Icon(icon, null, Modifier.size(20.dp), tint = if (danger) lw.danger else MaterialTheme.colorScheme.onSurfaceVariant) },
      onClick = onClick,
      contentPadding = PaddingValues(horizontal = 18.dp),
    )
  }

  DropdownMenu(
    expanded, onDismissRequest = onDismiss, shape = RoundedCornerShape(18.dp),
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.widthIn(min = 220.dp),
  ) {
    item("Search", LwIcons.Search) { onDismiss(); onSearch() }
    item("Media and files", LwIcons.Image) { go(MediaFilesKey(chatId)) }
    item("Wallpaper", LwIcons.DarkMode) { go(WallpaperKey(chatId)) }
    item(if (group) "Group info" else "Chat info", LwIcons.Info) { go(ChatInfoKey(chatId)) }
    item("Starred messages", LwIcons.Star) { go(StarredKey(chatId)) }
    if (session.identity.canManage && !c.gone) item("Invite with QR", LwIcons.QrCode) {
      onDismiss()
      runner.run {
        val qr = session.flows.inviteQr(c)
        val title = dao.prefs(chatId)?.customName ?: c.title
        withContext(Dispatchers.Main) {
          open(QrKey(
            if (c.direct) "Scan to chat" else title,
            if (c.direct) "Works once, valid for 7 days." else "Anyone who scans this joins the group for 7 days.",
            qr, avatarName = if (c.direct) session.identity.username else title, group = group,
          ))
        }
      }
    }
    item("Export chat", LwIcons.Export) { onDismiss(); onExport() }
    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = lw.divider)
    item("Clear chat", LwIcons.Clean, danger = true) { onDismiss(); confirmClear = true }
    if (session.identity.canManage && !c.gone) item(if (group) "Leave group" else "Leave chat", LwIcons.Logout, danger = true) { onDismiss(); confirmLeave = true }
  }

  if (confirmClear) Confirm(
    "Clear this chat?", "All ${plural(count, "message")} and their files are deleted from this phone. Others keep theirs.", "Clear",
    onDismiss = { confirmClear = false },
  ) { runner.run(onDone = { snackbar.showSnackbar("Chat cleared") }) { container.clearHistory(chatId) } }
  if (confirmLeave) Confirm(
    if (group) "Leave group?" else "Leave chat?", "You'll stop getting messages. Your copy of the history stays on this phone.", "Leave",
    onDismiss = { confirmLeave = false },
  ) { runner.run(onDone = onLeft) { session.flows.leave(chatId); session.engine.refreshChats() } }
}

@Composable
private fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, confirm: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    shape = RoundedCornerShape(28.dp),
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = { onDismiss(); confirm() }) { Text(action, color = LinkWellTheme.colors.danger) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
