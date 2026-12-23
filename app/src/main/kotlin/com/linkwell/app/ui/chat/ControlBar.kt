package com.linkwell.app.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.control.Button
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
  val name = draft.drop(1).trim().takeWhile { !it.isWhitespace() }
  val cap = hello.caps.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
  return cap to ControlCodec.argsFromLine(cap, draft.drop(1).trim().removePrefix(name).trim())
}

/** Ids of commands from this phone that the computer calls dangerous: a yes to a question about one of them is the risky answer. */
internal fun dangerousCommands(messages: List<ChatMessage>, hello: Control.Hello?): Set<String> {
  val names = hello?.caps?.filter { it.danger }?.map { it.name }?.toSet().orEmpty()
  if (names.isEmpty()) return emptySet()
  return messages.mapNotNull { m -> (if (m.mine && m.content == Content.CONTROL) ControlCodec.parseRaw(m.raw, mine = true) as? Control.Cmd else null)?.takeIf { it.cmd in names }?.id }.toSet()
}

/**
 * Buttons above the composer: the computer's menu (or its first actions), `/` autocomplete while typing,
 * and "All actions" for the full list. Tapping runs the command; the computer asks for missing arguments with a form.
 */
@Composable
fun CommandBar(hello: Control.Hello, draft: String, onRun: (String, JsonObject?) -> Unit, onFill: (String) -> Unit, onAll: () -> Unit) {
  val typing = draft.startsWith("/")
  // No item keys: names come from the computer and may repeat, which would crash the list.
  LazyRow(contentPadding = PaddingValues(horizontal = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
    if (typing) {
      items(suggestions(hello, draft)) { cap ->
        BarButton("/${cap.name}", MonoStyle) { if (cap.args.any { it.required }) onFill("/${cap.name} ") else onRun(cap.name, null) }
      }
    } else {
      items(hello.menu.ifEmpty { hello.caps.filter { !it.gated }.take(8).map { Button(it.label, it.name, null) } }) { b ->
        BarButton(b.label) { onRun(b.cmd, b.args) }
      }
      item { BarButton("All actions", onClick = onAll) }
    }
  }
}

/** Commands that begin with what is typed; none once the command word is complete. */
internal fun suggestions(hello: Control.Hello, draft: String): List<Cap> {
  if (!draft.startsWith("/") || draft.any(Char::isWhitespace)) return emptyList()
  val prefix = draft.drop(1).lowercase()
  return hello.caps.filter { it.name.lowercase().startsWith(prefix) }
}

/** Floats over the wallpaper like the composer's other pieces. */
@Composable
private fun BarButton(text: String, style: TextStyle = MaterialTheme.typography.titleSmall, onClick: () -> Unit) {
  val c = LinkWellTheme.colors
  Surface(onClick = onClick, shape = Corners.control, color = c.raised, contentColor = c.ink, shadowElevation = Elevation.floating, modifier = Modifier.padding(vertical = Space.xs)) {
    Box(Modifier.heightIn(min = Space.target).padding(horizontal = Space.m), contentAlignment = Alignment.Center) { Text(text, style = style, maxLines = 1) }
  }
}

/** All actions. One that needs something from me asks for it here, before anything is sent. */
@Composable
fun CommandSheet(hello: Control.Hello, onRun: (Cap, JsonObject?) -> Unit, onDismiss: () -> Unit) {
  var asking by remember { mutableStateOf<Cap?>(null) }
  LwSheet(onDismiss, asking?.label ?: "What ${hello.name} can do") {
    val cap = asking
    if (cap == null) CommandList(hello) { if (it.args.any { a -> a.required }) asking = it else { onDismiss(); onRun(it, null) } }
    else CommandForm(cap) { onDismiss(); onRun(cap, it) }
  }
}

@Composable
internal fun CommandForm(cap: Cap, onRun: (JsonObject) -> Unit) = Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.m)) {
  if (cap.gated) Text("Asks for your fingerprint or PIN before it runs.", style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.inkSoft)
  ArgFields(cap.args, remember { mutableStateMapOf() }, "Run", onRun)
}

/** The inside of [CommandSheet], separate so previews can draw it. */
@Composable
internal fun CommandList(hello: Control.Hello, onPick: (Cap) -> Unit) {
  hello.caps.groupBy { it.group ?: "Actions" }.forEach { (group, caps) ->
    SectionTitle(group)
    caps.forEach { cap -> SheetRow(cap.label, if (cap.danger) LwIcons.Warning else LwIcons.Terminal, detail = usage(cap), danger = cap.danger) { onPick(cap) } }
  }
}

/** "/wipe <folder> [force]", and whether the phone's lock is asked first. */
internal fun usage(cap: Cap): String = buildString {
  append("/${cap.name}")
  cap.args.forEach { append(if (it.required) " <${it.name}>" else " [${it.name}]") }
  if (cap.gated) append(" · asks for your lock")
}
