package com.linkwell.app.ui.chat

import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.core.chat.ChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.linkwell.core.chat.Content
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * A chat as plain text, for "Export chat" (the user saves it where they choose).
 * One line per message: "[2026-12-19 14:05] alice: text". Pure, so it is unit tested.
 */
fun exportText(title: String, messages: List<ChatMessage>, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
  val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
  appendLine("LinkWell chat: $title")
  appendLine("Exported ${fmt.format(Instant.now().atZone(zone))} · ${messages.size} messages")
  appendLine()
  for (m in messages) {
    val time = runCatching { fmt.format(Instant.parse(m.createdAt).atZone(zone)) }.getOrDefault(m.createdAt)
    val who = if (m.mine) "You" else m.senderName
    val text = when {
      m.deleted -> "(deleted)"
      m.content == Content.LOCKED -> "(encrypted, no key)"
      m.content == Content.TOO_NEW -> "(needs a newer LinkWell)"
      else -> m.body.orEmpty()
    } + if (m.edited && !m.deleted) " (edited)" else ""
    if (m.content == Content.SYSTEM) appendLine("[$time] — $text")
    else appendLine("[$time] $who: $text")
  }
}

/** File name for an export: "LinkWell - <title> - 2026-12-19.txt", without characters file systems reject. */
fun exportFileName(title: String, today: java.time.LocalDate = java.time.LocalDate.now()): String =
  "LinkWell - ${title.replace(Regex("""[\\/:*?"<>|]"""), "_").take(60)} - $today.txt"

/**
 * "Export chat" for any screen: call the returned function with a chat id; the system "save as"
 * picker opens and the chat's text is written there. Hosted by the screen (not a sheet), so the
 * picker's answer still has somewhere to land.
 */
@androidx.compose.runtime.Composable
fun rememberChatExporter(snackbar: androidx.compose.material3.SnackbarHostState): (String) -> Unit {
  val context = androidx.compose.ui.platform.LocalContext.current
  val dao = context.app.container.db.chats()
  val runner = com.linkwell.app.ui.common.rememberRunner(snackbar)
  val scope = androidx.compose.runtime.rememberCoroutineScope()
  val pending = androidx.compose.runtime.remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
  val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain"),
  ) { uri ->
    val chatId = pending.getAndSet(null) ?: return@rememberLauncherForActivityResult
    uri ?: return@rememberLauncherForActivityResult
    runner.run(onDone = { snackbar.showSnackbar("Chat exported") }) {
      val title = dao.prefs(chatId)?.customName ?: dao.chat(chatId)?.title ?: "Chat"
      val text = exportText(title, dao.allMessages(chatId).map { it.toModel() })
      context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("Couldn't write the file")
    }
  }
  return { chatId ->
    pending.set(chatId)
    scope.launch {
      val title = withContext(Dispatchers.IO) { dao.prefs(chatId)?.customName ?: dao.chat(chatId)?.title } ?: "chat"
      launcher.launch(exportFileName(title))
    }
  }
}
