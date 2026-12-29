package com.linkwell.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.common.clipOf
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.SendState
import com.linkwell.core.control.Arg
import com.linkwell.core.control.Block
import com.linkwell.core.control.CardAction
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

// Wider than a bubble: computer output has long lines.
private val CardWidth = 340.dp

/**
 * Cards for device-control messages (spec: _context/device-control-protocol.md). Messages from the computer
 * are cards on the left; what this phone sent (commands, taps, forms) are small chips on the right.
 */
@Composable
fun ControlRow(
  m: ChatMessage,
  control: Control,
  /** Ids of cards this phone already answered (confirm taps, submitted forms). */
  answered: Set<String>,
  onCmd: (String, JsonObject?) -> Unit,
  onTap: (Control.Confirm, String) -> Unit,
  onSubmit: (Control.Form, JsonObject) -> Unit,
  /** What the computer asks about is dangerous. */
  dangerous: Boolean = false,
  /** What this phone did on an agent's card, and what it can do there. */
  acts: List<Control.Act> = emptyList(),
  onAction: (Control.Card, CardAction) -> Unit = { _, _ -> },
  onCardForm: (Control.Card, Block.Form, JsonObject) -> Unit = { _, _, _ -> },
  onReply: () -> Unit = {},
  onRetry: () -> Unit,
) {
  val c = LinkWellTheme.colors
  when (control) {
    is Control.Cmd, is Control.Tap, is Control.FormSubmit, is Control.Act -> SentChip(m.body.orEmpty(), failed = m.state == SendState.FAILED, onRetry)
    is Control.Hello -> Unit
    else -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
      Column(
        Modifier.widthIn(max = CardWidth).clip(Corners.card).background(c.theirs).padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.s),
      ) {
        when (control) {
          is Control.Reply -> ReplyCard(control, onCmd)
          is Control.Confirm -> ConfirmCard(control, m, control.id in answered, dangerous, onTap)
          is Control.Menu -> MenuCard(control, onCmd)
          is Control.Form -> FormCard(control, control.id in answered, onSubmit)
          is Control.Job -> JobCard(control, onCmd)
          is Control.Card -> AgentCard(control, m.senderName, acts, onAction, { f, v -> onCardForm(control, f, v) }, onReply)
          else -> Unit // sent by this phone: drawn above
        }
      }
    }
  }
}

@Composable
private fun SentChip(text: String, failed: Boolean, onRetry: () -> Unit) {
  val c = LinkWellTheme.colors
  Column(
    Modifier.fillMaxWidth().padding(vertical = 2.dp).then(if (failed) Modifier.clickable(role = Role.Button, onClickLabel = "Try again", onClick = onRetry) else Modifier),
    horizontalAlignment = Alignment.End,
  ) {
    Text(
      text, style = MonoStyle, color = c.onMine,
      modifier = Modifier.widthIn(max = Sizes.bubbleMax).background(c.mine, Corners.control).padding(horizontal = Space.m, vertical = Space.s),
    )
    if (failed) BubbleNote("Not sent. Tap to try again", danger = true)
  }
}

@Composable
private fun Output(text: String) = SelectionContainer {
  Text(text, style = MonoStyle, color = LinkWellTheme.colors.onTheirs)
}

@Composable
private fun CardTitle(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.titleMedium, color = LinkWellTheme.colors.onTheirs)

/** Soft by default; a [color] only underlines what the words already say. */
@Composable
private fun CardNote(text: String, color: Color = LinkWellTheme.colors.onTheirsSoft) = Text(text, style = MaterialTheme.typography.labelMedium, color = color)

@Composable
private fun CardAction(text: String, onClick: () -> Unit) = LwButton(text, onClick, kind = ButtonKind.Text)

@Composable
private fun Actions(content: @Composable () -> Unit) = FlowRow { content() }

private const val SHORT_LINES = 14

@Composable
private fun ReplyCard(r: Control.Reply, onCmd: (String, JsonObject?) -> Unit) {
  val c = LinkWellTheme.colors
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()
  var expanded by remember { mutableStateOf(false) }
  val lines = remember(r.text) { r.text.lines() }
  val long = lines.size > SHORT_LINES
  when (r.status) {
    "error" -> CardNote("Error", c.danger)
    "denied" -> CardNote("Not allowed by the computer", c.danger)
    "unknown" -> CardNote("The computer doesn't know this action", c.danger)
    "running" -> CardNote("Running", c.accent)
  }
  if (r.text.isNotBlank()) Output(if (long && !expanded) lines.take(SHORT_LINES).joinToString("\n") else r.text)
  val job = r.job
  val next = r.next
  val hasMore = r.more && job != null && next != null
  // A word or two is quicker to read than to copy; a long press still selects it.
  val copy = r.text.length > 40 || lines.size > 1
  if (copy || hasMore) Actions {
    if (copy) CardAction("Copy") { scope.launch { clipboard.setClipEntry(clipOf("Output", r.text)) } }
    if (long) CardAction(if (expanded) "Show less" else "Show ${lines.size - SHORT_LINES} more lines") { expanded = !expanded }
    // Only under the last line, or the folded ones are skipped without noticing.
    if (hasMore && (!long || expanded)) CardAction("Load more") { onCmd("log", JsonObject(mapOf("job" to JsonPrimitive(job.toLongOrNull() ?: 0), "offset" to JsonPrimitive(next)))) }
  }
}

@Composable
private fun ConfirmCard(card: Control.Confirm, m: ChatMessage, answeredAlready: Boolean, dangerous: Boolean, onTap: (Control.Confirm, String) -> Unit) {
  val sentAt = remember(m.createdAt) { runCatching { Instant.parse(m.createdAt).toEpochMilli() }.getOrDefault(System.currentTimeMillis()) }
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  var tapped by remember { mutableStateOf(false) }
  val done = answeredAlready || tapped
  val expired = ControlCodec.confirmExpired(card, sentAt, now)
  LaunchedEffect(done, expired) { while (!done && !ControlCodec.confirmExpired(card, sentAt, now)) { delay(1000); now = System.currentTimeMillis() } }
  Text(card.text, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.onTheirs)
  when {
    done -> CardNote("Answered")
    expired -> CardNote("Too late to answer. Send the action again.")
    else -> {
      // Neither answer is suggested; a dangerous one looks like it.
      ButtonStack {
        LwButton(card.yes, { tapped = true; onTap(card, "yes") }, Modifier.fillMaxWidth(), if (dangerous) ButtonKind.Danger else ButtonKind.Secondary)
        LwButton(card.no, { tapped = true; onTap(card, "no") }, Modifier.fillMaxWidth(), ButtonKind.Secondary)
      }
      CardNote("Answer within ${((sentAt + card.ttlSeconds * 1000L - now) / 1000).coerceAtLeast(0)} s")
    }
  }
}

@Composable
private fun MenuCard(menu: Control.Menu, onCmd: (String, JsonObject?) -> Unit) {
  if (menu.title.isNotBlank()) CardTitle(menu.title)
  FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
    menu.buttons.forEach { b -> LwButton(b.label, { onCmd(b.cmd, b.args) }, kind = ButtonKind.Secondary) }
  }
}

@Composable
private fun FormCard(f: Control.Form, answeredAlready: Boolean, onSubmit: (Control.Form, JsonObject) -> Unit) {
  val c = LinkWellTheme.colors
  val values = remember { mutableStateMapOf<String, String>() }
  var sent by remember { mutableStateOf(false) }
  if (f.title.isNotBlank()) CardTitle(f.title)
  if (answeredAlready || sent) {
    // What was typed is known only until the card leaves the screen.
    f.fields.forEach { a -> values[a.name]?.takeIf { it.isNotBlank() }?.let { CardNote("${a.label}: $it") } }
    CardNote("Sent")
    return
  }
  ArgFields(f.fields, values, "Send") { sent = true; onSubmit(f, it) }
}

/** Fields for what an action needs, and the button that hands them over. In a computer's question and in the list of actions. */
@Composable
internal fun ArgFields(fields: List<Arg>, values: MutableMap<String, String>, button: String, onDone: (JsonObject) -> Unit) {
  val c = LinkWellTheme.colors
  fields.forEachIndexed { i, a ->
    val label = a.label + if (a.required) " *" else ""
    when {
      a.type == "bool" -> Row(
        Modifier.fillMaxWidth().toggleable(values[a.name] == "true", role = Role.Switch) { values[a.name] = it.toString() }.heightIn(min = Space.target),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
      ) {
        Text(a.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = c.onTheirs)
        Switch(values[a.name] == "true", null, Modifier.clearAndSetSemantics {})
      }
      a.type == "choice" && a.choices.isNotEmpty() -> Column {
        Text(label, style = MaterialTheme.typography.titleSmall, color = c.onTheirs)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
          a.choices.forEach { o -> FilterToggle(o, values[a.name] == o, { values[a.name] = o }) }
        }
      }
      else -> LwField(
        values[a.name].orEmpty(), { values[a.name] = it }, label, keyboardType = if (a.type == "number") KeyboardType.Number else KeyboardType.Text,
        imeAction = if (i < fields.lastIndex) ImeAction.Next else ImeAction.Done,
      )
    }
  }
  if (fields.any { it.required }) CardNote("* must be filled in")
  val missing = fields.any { it.required && values[it.name].isNullOrBlank() && it.type != "bool" }
  LwButton(button, {
    onDone(JsonObject(fields.mapNotNull { a ->
      val raw = values[a.name]
      if (raw.isNullOrBlank() && a.type != "bool") null else a.name to ControlCodec.typed(a, raw ?: "false")
    }.toMap()))
  }, Modifier.fillMaxWidth(), enabled = !missing)
}

@Composable
private fun JobCard(j: Control.Job, onCmd: (String, JsonObject?) -> Unit) {
  val c = LinkWellTheme.colors
  val jobArg = JsonObject(mapOf("job" to JsonPrimitive(j.job.toLongOrNull() ?: 0)))
  CardTitle(j.label.ifBlank { "Job ${j.job}" })
  val progress = j.progress?.toFloat()?.coerceIn(0f, 1f)
  when (j.state) {
    "done" -> if (j.exit != null && j.exit != 0) CardNote("Done (exit ${j.exit})") else CardNote("Done", c.accent)
    "failed" -> CardNote("Failed", c.danger)
    "stopped" -> CardNote("Stopped")
    "queued" -> CardNote("Waiting to start")
    else -> CardNote("Running" + (progress?.let { ", ${(it * 100).toInt()}%" } ?: ""), c.accent)
  }
  if (!j.finished) {
    val bar = Modifier.fillMaxWidth().height(6.dp)
    when {
      progress != null -> LinearProgressIndicator({ progress }, bar, trackColor = c.theirsInset, drawStopIndicator = {})
      !Motion.reduced -> LinearProgressIndicator(bar, trackColor = c.theirsInset)
    }
  }
  j.tail?.takeIf { it.isNotBlank() }?.let { Output(it) }
  Actions {
    if (!j.finished) CardAction("Stop") { onCmd("stop", jobArg) }
    CardAction("View log") { onCmd("log", jobArg) }
  }
}
