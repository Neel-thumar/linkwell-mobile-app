package com.linkwell.app.ui.chat

import com.linkwell.core.chat.ChatMessage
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
