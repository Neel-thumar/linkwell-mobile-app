package com.linkwell.app.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ChatInfoKey
import com.linkwell.app.app
import com.linkwell.app.data.LocalCounts
import com.linkwell.app.data.db.ChatUsage
import com.linkwell.app.ui.chat.clearWords
import com.linkwell.app.ui.chat.rememberChatExporter
import com.linkwell.app.ui.chats.Face
import com.linkwell.app.ui.chats.FaceAvatar
import com.linkwell.app.ui.chats.HomeModel
import com.linkwell.app.ui.common.plural
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.common.sizeText
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Automatic download, how much LinkWell keeps on this phone, and which chats take the most. */
@Composable
fun StorageScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val faces = viewModel(key = "storage-faces") { HomeModel(context.applicationContext) }.faces.collectAsStateWithLifecycle()
  val auto by container.prefs.autoDownload.collectAsStateWithLifecycle()
  val usage: List<ChatUsage>? by remember { container.db.chats().usage() }.collectAsStateWithLifecycle(null)
  val saving by ChatSaver.state.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val save = rememberSaveAllChats(snackbar)
  val saveOne = rememberChatExporter(snackbar)
  var total by remember { mutableStateOf<Long?>(null) }
  var files by remember { mutableStateOf<Long?>(null) }
  var counts by remember { mutableStateOf<LocalCounts?>(null) }
  var asking by remember { mutableStateOf<ChatUsage?>(null) }
  // Walking the files is slow, so only when the sizes really changed and have settled.
  val size = usage?.sumOf { it.bytes }
  val messages = usage?.sumOf { it.messages }
  LaunchedEffect(size, messages, saving is SaveState.Saved) {
    if (size == null) return@LaunchedEffect
    if (total != null) delay(400)
    withContext(Dispatchers.IO) {
      val media = container.media.totalBytes()
      files = media
      total = media + listOf("linkwell.db", "linkwell.db-wal", "linkwell.db-shm").sumOf { context.getDatabasePath(it).length() }
    }
    counts = container.localCounts()
  }
  StorageContent(
    auto, total?.let { sizeText(context, it) }, noFiles = files == 0L,
    chats = usage.orEmpty().filter { it.messages > 0 }, sizeText = { sizeText(context, it) }, saving = saving, counts = counts,
    faces = faces,
    clearing = { runner.isBusy(it) }, snackbar = snackbar, onAuto = container.prefs::setAutoDownload, onSave = save,
    onChat = { open(ChatInfoKey(it)) }, onDelete = { asking = it }, back = back,
  )
  asking?.let { u ->
    val w = clearWords(u.messages, u.title)
    ConfirmDialog(w.title, w.body, w.confirm, { asking = null }, saferText = "Save a copy first", onSafer = { saveOne(u.chatId) }) {
      runner.run(tag = u.chatId, onDone = { snackbar.showSnackbar("Messages deleted from this phone") }) { container.clearHistory(u.chatId) }
    }
  }
}

@Composable
internal fun StorageContent(
  auto: Boolean, total: String?, noFiles: Boolean, chats: List<ChatUsage>, sizeText: (Long) -> String, saving: SaveState, counts: LocalCounts?,
  clearing: (String) -> Boolean, faces: State<Map<String, Face>> = mutableStateOf(emptyMap()), snackbar: SnackbarHostState? = null, onAuto: (Boolean) -> Unit, onSave: () -> Unit,
  onChat: (String) -> Unit, onDelete: (ChatUsage) -> Unit, back: () -> Unit,
) = LwScreen(title = "Photos and storage", back = back, snackbar = snackbar, scroll = false) {
  LazyColumn(Modifier.weight(1f), contentPadding = listPadding()) {
    item(contentType = "settings") {
      SettingSwitch("Download photos and voice messages", LwIcons.Download, auto, onAuto, detail = "As soon as they arrive. Other files wait until you tap them.")
    }
    item(contentType = "total") {
      SettingSection("On this phone") {
        Column(Modifier.padding(horizontal = Space.gutter)) {
          Text(total ?: " ", style = MaterialTheme.typography.headlineMedium, color = LinkWellTheme.colors.ink)
          if (noFiles) Explain("No photos or files on this phone")
          Explain("LinkWell's server keeps only recent messages. Older ones are only here.", Modifier.padding(top = Space.xs))
          SaveChatsButton(saving, counts, onSave, Modifier.padding(top = Space.l), enabled = chats.isNotEmpty())
        }
      }
    }
    if (chats.isNotEmpty()) item(contentType = "heading") { SectionTitle("Chats, biggest first", Modifier.padding(top = Space.l)) }
    items(chats, key = { it.chatId }, contentType = { "chat" }) { u ->
      LwRow(
        u.title, plural(u.messages, "message") + " · " + sizeText(u.bytes),
        leading = { FaceAvatar(u.chatId, u.title, if (u.direct) AvatarKind.Person else AvatarKind.Group, faces, Sizes.avatarSmall, online = false) },
        trailing = { if (clearing(u.chatId)) Spinner() else ChatActions(u, onInfo = { onChat(u.chatId) }, onDelete = { onDelete(u) }) }, onClick = { onChat(u.chatId) },
      )
    }
  }
}

@Composable
private fun ChatActions(chat: ChatUsage, onInfo: () -> Unit, onDelete: () -> Unit) = Box {
  var shown by remember { mutableStateOf(false) }
  LwIconButton(LwIcons.More, "More for ${chat.title}", { shown = true }, tint = LinkWellTheme.colors.inkSoft)
  LwMenu(shown, { shown = false }) {
    LwMenuItem("Chat info", LwIcons.Info) { shown = false; onInfo() }
    LwMenuItem("Delete messages from this phone", LwIcons.Delete, danger = true) { shown = false; onDelete() }
  }
}
