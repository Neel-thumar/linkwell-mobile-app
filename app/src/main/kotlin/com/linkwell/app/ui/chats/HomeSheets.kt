package com.linkwell.app.ui.chats

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.linkwell.app.ChatExit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.db.ChatPrefsEntity
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.chat.RenameForMeDialog
import com.linkwell.app.ui.chat.exitWords
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.Runner
import com.linkwell.app.ui.components.ConfirmDialog
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwSheet
import com.linkwell.app.ui.components.SheetRow
import com.linkwell.app.ui.components.offerUndo
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.settings.MuteDialog
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The ways to start something. Each one closes the sheet first. */
/** [invite] null: this LinkWell does not let me invite people. */
class NewChatActions(val showCode: () -> Unit, val scan: () -> Unit, val group: () -> Unit, val aiAgent: () -> Unit, val computer: () -> Unit, val invite: (() -> Unit)? = null, val terminal: (() -> Unit)? = null)

@Composable
internal fun NewChatSheet(actions: NewChatActions, onDismiss: () -> Unit) {
  var other by remember { mutableStateOf(false) }
  LwSheet(onDismiss, title = if (other) "Connect something else" else "New chat") { NewChatRows(other, { other = it }, actions, onDismiss) }
}

/** The inside of [NewChatSheet], separate so previews can draw it. */
@Composable
internal fun ColumnScope.NewChatRows(other: Boolean, onOther: (Boolean) -> Unit, actions: NewChatActions, onDismiss: () -> Unit) {
  fun after(action: () -> Unit) = { onDismiss(); action() }
  if (!other) {
    SheetRow("Show my code", LwIcons.QrCode, detail = "A friend scans it to chat with you", onClick = after(actions.showCode))
    SheetRow("Scan a code", LwIcons.Scan, detail = "A friend is showing you one", onClick = after(actions.scan))
    SheetRow("New group", LwIcons.GroupAdd, detail = "One code for everyone", onClick = after(actions.group))
    actions.invite?.let { SheetRow("Invite someone new", LwIcons.PersonAdd, detail = "A friend who doesn't have LinkWell yet", onClick = after(it)) }
    HorizontalDivider(Modifier.padding(horizontal = Space.gutter, vertical = Space.s), color = LinkWellTheme.colors.line)
    SheetRow("Connect something else", LwIcons.Devices, detail = "AI agent or computer") { onOther(true) }
  } else {
    BackHandler { onOther(false) }
    SheetRow("AI agent", LwIcons.Agent, detail = "Chat with an AI app you use", onClick = after(actions.aiAgent))
    actions.terminal?.let { SheetRow("Terminal", LwIcons.Terminal, detail = "The real terminal of your Linux computer", onClick = after(it)) }
    SheetRow("Computer", LwIcons.Computer, detail = "Give your own scripts commands from a chat", onClick = after(actions.computer))
    SheetRow("Back", LwIcons.ArrowBack) { onOther(false) }
  }
}

/**
 * Long-press on a chat: a plain list (owner's preference). What concerns the conversation is in the chat's ⋮ and Chat info.
 * [screen] and [runner] belong to the screen and outlive this sheet, for Undo and for errors.
 */
@Composable
internal fun ChatRowSheet(line: ChatLine, snackbar: SnackbarHostState, screen: CoroutineScope, runner: Runner, onDismiss: () -> Unit, openInfo: () -> Unit, showCode: () -> Unit) {
  val container = LocalContext.current.app.container
  val dao = container.db.chats()
  var renaming by remember { mutableStateOf(false) }
  var removing by remember { mutableStateOf(false) }
  var muting by remember { mutableStateOf(false) }
  val push = LocalContext.current.app.push
  val canMute by push.available.collectAsStateWithLifecycle()
  fun change(what: (ChatPrefsEntity) -> ChatPrefsEntity) { AppScope.launch { dao.updatePrefs(line.id, what) } }

  when {
    muting -> MuteDialog(onDismiss) { how -> runner.run { push.mute(line.id, how) } }

    renaming -> RenameForMeDialog(line.id, line.customName, line.originalName, onDismiss)

    removing -> exitWords(ChatExit.REMOVE_FROM_PHONE, line.title, line.group, null).let { w -> ConfirmDialog(w.title, w.body, w.confirm, onDismiss) { runner.run { container.deleteChatLocally(line.id) } } }

    else -> LwSheet(onDismiss, title = line.title) {
      ChatRowActions(
        line,
        mute = if (!canMute || line.waiting || line.gone) null else ({ if (line.muted) { onDismiss(); runner.run { push.unmute(line.id) } } else muting = true }),
        pin = { onDismiss(); change { it.copy(pinnedAt = if (line.pinned) null else System.currentTimeMillis()) } },
        read = {
          onDismiss()
          if (line.fresh) AppScope.launch { dao.updatePrefs(line.id) { it.copy(markedUnread = false) }; runCatching { container.session.value?.engine?.markRead(line.id) }; push.read(line.id) }
          else change { it.copy(markedUnread = true) }
        },
        rename = { renaming = true },
        archive = {
          onDismiss()
          screen.launch {
            val pinnedAt = AppScope.async {
              dao.prefs(line.id)?.pinnedAt.also { dao.updatePrefs(line.id) { it.copy(archived = !line.archived, pinnedAt = null) } }
            }.await()
            if (snackbar.offerUndo(if (line.archived) "Moved back to Chats" else "Moved to Archived")) {
              change { it.copy(archived = line.archived, pinnedAt = pinnedAt) }
            }
          }
        },
        info = { onDismiss(); openInfo() }, code = { onDismiss(); showCode() }, remove = { removing = true },
      )
    }
  }
}

@Composable
internal fun ColumnScope.ChatRowActions(
  line: ChatLine, mute: (() -> Unit)? = null, pin: () -> Unit, read: () -> Unit, rename: () -> Unit, archive: () -> Unit, info: () -> Unit, code: () -> Unit, remove: () -> Unit,
) {
  if (line.waiting) SheetRow("Show code", LwIcons.QrCode, onClick = code)
  if (!line.archived) SheetRow(if (line.pinned) "Unpin" else "Pin to top", if (line.pinned) LwIcons.PinFill else LwIcons.Pin, onClick = pin)
  if (!line.waiting) SheetRow(if (line.fresh) "Mark as read" else "Mark as unread", if (line.fresh) LwIcons.MarkRead else LwIcons.MarkUnread, onClick = read)
  mute?.let { SheetRow(if (line.muted) "Turn notifications on" else "Mute", if (line.muted) LwIcons.Alerts else LwIcons.AlertsOff, onClick = it) }
  SheetRow("Rename for me", LwIcons.Edit, onClick = rename)
  SheetRow(if (line.archived) "Move back to Chats" else "Archive", if (line.archived) LwIcons.Unarchive else LwIcons.Archive, onClick = archive)
  SheetRow("Chat info", LwIcons.Info, onClick = info)
  if (line.gone) SheetRow("Remove from this phone", LwIcons.Delete, danger = true, onClick = remove)
}

/** Which of the home notes were closed. About the phone, not the account, so it stays after signing out. */
internal class HomeNotes private constructor(context: Context) {
  private val sp = context.getSharedPreferences("home_notes", Context.MODE_PRIVATE)
  private val _alertsClosed = MutableStateFlow(sp.getBoolean(ALERTS, false))
  val alertsClosed: StateFlow<Boolean> = _alertsClosed.asStateFlow()
  private val _backupClosed = MutableStateFlow(sp.getBoolean(BACKUP, false))
  val backupClosed: StateFlow<Boolean> = _backupClosed.asStateFlow()
  private val _askClosed = MutableStateFlow(sp.getBoolean(ASK, false))
  /** "Turn on notifications" was answered or closed. */
  val askClosed: StateFlow<Boolean> = _askClosed.asStateFlow()
  fun closeAsk() { sp.edit().putBoolean(ASK, true).apply(); _askClosed.value = true }
  fun closeBackup() { sp.edit().putBoolean(BACKUP, true).apply(); _backupClosed.value = true }
  fun closeAlerts() { sp.edit().putBoolean(ALERTS, true).apply(); _alertsClosed.value = true }

  companion object {
    private const val ALERTS = "alerts_closed"
    private const val ASK = "ask_closed"
    private const val BACKUP = "backup_closed"
    @Volatile private var one: HomeNotes? = null
    fun get(context: Context): HomeNotes = one ?: synchronized(this) { one ?: HomeNotes(context.applicationContext).also { one = it } }
  }
}
