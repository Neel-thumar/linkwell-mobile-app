package com.linkwell.app.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.SettingRow
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.control.Cap
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import kotlinx.serialization.json.JsonObject

/**
 * Message list with every job's updates folded into one card (shown where the first update was,
 * with the newest data). See [ControlCodec.collapseJobs].
 */
fun collapseJobCards(messages: List<ChatMessage>): List<ChatMessage> {
  if (messages.none { it.content == Content.CONTROL }) return messages
  val shown = ControlCodec.collapseJobs(messages.filter { it.content == Content.CONTROL }.map { it.localId to it.raw })
  if (shown.isEmpty()) return messages
  return messages.mapNotNull { m ->
    if (m.localId !in shown) m
    else shown[m.localId]?.let { raw -> m.copy(raw = raw, body = ControlCodec.parseRaw(raw)?.let(ControlCodec::summary) ?: m.body) }
  }
}

/** Ids of cards this phone already answered (a confirm tap or a submitted form), read from its own messages. */
fun answeredCards(messages: List<ChatMessage>): Set<String> = messages.filter { it.mine && it.content == Content.CONTROL }.mapNotNull {
  when (val c = ControlCodec.parseRaw(it.raw, mine = true)) {
    is Control.Tap -> c.ref
    is Control.FormSubmit -> c.ref
    else -> null
  }
}.toSet()

/** The command a typed `/line` means, or null when it is not a command of this script. */
fun parseSlash(hello: Control.Hello, draft: String): Pair<Cap, JsonObject>? {
  if (!draft.startsWith("/")) return null
  val name = draft.drop(1).trim().substringBefore(' ')
  val cap = hello.caps.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
  return cap to ControlCodec.argsFromLine(cap, draft.drop(1).trim().removePrefix(name).trim())
}

/**
 * Buttons above the composer: the script's menu (or its first commands), `/` autocomplete while typing,
 * and "All" for the full list. Tapping runs the command; the script asks for missing arguments with a form.
 */
@Composable
fun CommandBar(hello: Control.Hello, draft: String, onRun: (Cap?, String, JsonObject?) -> Unit, onFill: (String) -> Unit, onAll: () -> Unit) {
  val typing = draft.startsWith("/")
  val prefix = draft.drop(1).substringBefore(' ').lowercase()
  val suggestions = if (typing && ' ' !in draft) hello.caps.filter { it.name.lowercase().startsWith(prefix) } else emptyList()
  LazyRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    if (typing) {
      items(suggestions, key = { it.name }) { cap ->
        SuggestionChip(onClick = { if (cap.args.any { it.required }) onFill("/${cap.name} ") else onRun(cap, cap.name, null) }, label = { Text("/${cap.name}") })
      }
    } else {
      val buttons = hello.menu.ifEmpty { hello.caps.filter { !it.gated }.take(8).map { com.linkwell.core.control.Button(it.label, it.name, null) } }
      items(buttons, key = { it.cmd + it.label }) { b ->
        val cap = hello.caps.firstOrNull { it.name == b.cmd }
        SuggestionChip(onClick = { onRun(cap, b.cmd, b.args) }, label = { Text(b.label) })
      }
      items(listOf("all")) { SuggestionChip(onClick = onAll, label = { Text("All commands") }) }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommandSheet(hello: Control.Hello, onRun: (Cap) -> Unit, onFill: (String) -> Unit, onDismiss: () -> Unit) {
  val lw = LinkWellTheme.colors
  ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
    LazyColumn(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
      hello.caps.groupBy { it.group ?: "Commands" }.forEach { (group, caps) ->
        item(key = "g:$group") {
          Text(group, Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(caps, key = { it.name }) { cap ->
          val needsArgs = cap.args.any { it.required }
          SettingRow(
            cap.label,
            buildString {
              append("/${cap.name}")
              cap.args.forEach { append(if (it.required) " <${it.name}>" else " [${it.name}]") }
              if (cap.gated) append("  ·  asks for your lock")
            },
            if (cap.danger) LwIcons.Error else LwIcons.Send,
            tint = if (cap.danger) lw.danger else MaterialTheme.colorScheme.primary,
            onClick = { onDismiss(); if (needsArgs) onFill("/${cap.name} ") else onRun(cap) },
          )
        }
      }
    }
  }
}
