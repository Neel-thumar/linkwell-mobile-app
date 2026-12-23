package com.linkwell.app.data

import com.linkwell.app.data.db.ChatDao
import com.linkwell.app.data.db.toModel
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import java.io.FilterOutputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What signing out would delete from this phone. [unsent]: messages nobody else has. */
data class LocalCounts(val messages: Int, val chats: Int, val unsent: Int)

/** "Save my chats": every chat as a text file in one zip. Not protected in any way; the screen must say so. */
class ChatArchive(private val dao: ChatDao) {
  suspend fun counts() = LocalCounts(dao.countMessages(), dao.countChats(), dao.countUnsent())

  /** One chat in memory at a time. Leaves [out] open. */
  suspend fun writeAll(out: OutputStream, onChat: (done: Int, total: Int) -> Unit) = withContext(Dispatchers.IO) {
    val chats = dao.chats()
    val used = HashSet<String>()
    val zip = ZipOutputStream(object : FilterOutputStream(out) {
      override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len) // the default writes byte by byte
      override fun close() = flush()
    })
    chats.forEachIndexed { i, chat ->
      onChat(i, chats.size)
      val title = dao.prefs(chat.id)?.customName ?: chat.title
      val messages = com.linkwell.app.data.db.failedInPlace(dao.allMessages(chat.id).map { it.toModel() })
      val files = messages.filter { it.content == Content.MEDIA }.map { it.localId }.chunked(900).flatMap { dao.attachmentsOf(it) }.associate { it.messageLocalId to it.toModel() }
      zip.putNextEntry(ZipEntry(entryName(title, used)))
      val text = zip.writer()
      writeChat(text, title, messages, files)
      text.flush()
      zip.closeEntry()
    }
    onChat(chats.size, chats.size)
    zip.finish()
    zip.flush()
  }
}

/** Suggested name for the file of [ChatArchive.writeAll]. */
fun allChatsFileName(today: LocalDate = LocalDate.now()): String = "LinkWell chats $today.zip"

/** The chat's title as a file name that works everywhere and is not in [used] yet. */
internal fun entryName(title: String, used: MutableSet<String>): String {
  val base = title.replace(Regex("""[\\/:*?"<>|\p{Cc}]"""), "_").trim().trim('.').take(60).ifBlank { "Chat" }
  var name = "$base.txt"
  var n = 2
  while (!used.add(name.lowercase())) name = "$base (${n++}).txt"
  return name
}

/** Same lines as "Export chat" (ui/chat/ChatExport.kt), plus what a photo or file was. */
internal fun writeChat(out: Appendable, title: String, messages: List<ChatMessage>, files: Map<String, Attachment>, zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now()) {
  val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
  out.append("LinkWell chat: $title\nSaved ${fmt.format(now)} · ${messages.size} messages\n\n")
  for (m in messages) {
    val time = runCatching { fmt.format(Instant.parse(m.createdAt)) }.getOrDefault(m.createdAt)
    var text = when {
      m.deleted -> "(deleted)"
      m.content == Content.LOCKED -> "(this phone can't open this message)"
      m.content == Content.TOO_NEW -> "(needs a newer LinkWell)"
      m.content == Content.MEDIA -> listOfNotNull("(${files[m.localId]?.let { a -> a.preview + (a.name.takeIf { it.isNotBlank() && it != a.preview }?.let { ": $it" } ?: "") } ?: "File"})", m.body).joinToString(" ")
      else -> m.body.orEmpty()
    }
    if (m.edited && !m.deleted) text += " (edited)"
    if (m.queued || m.state != com.linkwell.core.chat.SendState.SENT) text += " (not sent)"
    out.append(if (m.content == Content.SYSTEM) "[$time] — $text\n" else "[$time] ${if (m.mine) "You" else m.senderName}: $text\n")
  }
}
