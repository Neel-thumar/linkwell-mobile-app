package com.linkwell.app.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.linkwell.app.app
import com.linkwell.app.data.db.ChatDao
import com.linkwell.app.data.db.toModel
import com.linkwell.app.data.writeChat
import com.linkwell.app.ui.common.openOr
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One chat as plain text, the same lines as "Save my chats" (data/ChatArchive.kt). [files]: attachments by message, named in the text. */
fun exportText(title: String, messages: List<ChatMessage>, zone: ZoneId = ZoneId.systemDefault(), files: Map<String, Attachment> = emptyMap()): String =
  buildString { writeChat(this, title, messages, files, zone) }

/** File name for a saved chat: "LinkWell - <title> - 2026-12-19.txt", without characters file systems reject. */
fun exportFileName(title: String, today: LocalDate = LocalDate.now()): String =
  "LinkWell - ${title.replace(Regex("""[\\/:*?"<>|\p{Cc}]"""), "_").take(60)} - $today.txt"

private suspend fun titleOf(dao: ChatDao, chatId: String) = dao.prefs(chatId)?.customName ?: dao.chat(chatId)?.title ?: "Chat"

/**
 * "Save a copy" for any screen: call the returned function with a chat id; the system "save as" picker opens and the
 * chat's text is written there. Hosted by the screen (not a sheet), so the picker's answer still has somewhere to land.
 */
@Composable
fun rememberChatExporter(snackbar: SnackbarHostState): (String) -> Unit {
  val context = LocalContext.current
  val dao = context.app.container.db.chats()
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  // Survives Android ending the app while the picker is open. Only an id.
  var pending by rememberSaveable { mutableStateOf<String?>(null) }
  val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
    val chatId = pending
    pending = null
    if (chatId == null || uri == null) return@rememberLauncherForActivityResult
    runner.run(onDone = { snackbar.showSnackbar("Copy saved") }) {
      val messages = com.linkwell.app.data.db.failedInPlace(dao.allMessages(chatId).map { it.toModel() })
      val files = messages.filter { it.content == Content.MEDIA }.map { it.localId }.chunked(900).flatMap { dao.attachmentsOf(it) }.associate { it.messageLocalId to it.toModel() }
      // "wt": a file that is replaced must not keep the end of its old text.
      checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { writeChat(it, titleOf(dao, chatId), messages, files) }
    }
  }
  return { chatId ->
    pending = chatId
    scope.launch {
      launcher.openOr(exportFileName(withContext(Dispatchers.IO) { titleOf(dao, chatId) })) { words -> pending = null; scope.launch { snackbar.showSnackbar(words) } }
    }
  }
}
