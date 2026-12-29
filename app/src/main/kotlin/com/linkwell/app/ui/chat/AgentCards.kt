package com.linkwell.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.common.MarkdownText
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import com.linkwell.core.control.Block
import com.linkwell.core.control.CardAction
import com.linkwell.core.control.CardCodec
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

/** What this phone already did on each card (card id to acts that were not refused by the network), read from its own messages. */
internal fun actsOf(messages: List<ChatMessage>): Map<String, List<Control.Act>> =
  messages.filter { it.mine && it.content == Content.CONTROL && it.state != SendState.FAILED }
    .mapNotNull { ControlCodec.parseRaw(it.raw, mine = true) as? Control.Act }.groupBy { it.ref }

internal enum class ActionState { Ready, Off, Expired, Used }

/** So long a tap waits for the computer's answer (a newer `rev`); then the button can be tapped again. */
internal const val ANSWER_SECONDS = 60L

/** Still waiting for the answer to [act]. */
private fun waits(act: Control.Act, card: Control.Card, now: Instant) = act.rev >= card.rev && now.isBefore(Instant.ofEpochMilli(act.ts).plusSeconds(ANSWER_SECONDS))

/** [acts]: what was done on this card. A single-use button stays used once the computer has answered it. */
internal fun stateOf(a: CardAction, card: Control.Card, acts: List<Control.Act>, now: Instant): ActionState = when {
  a.disabled -> ActionState.Off
  acts.any { it.what == a.id && (waits(it, card, now) || (a.singleUse && it.rev < card.rev)) } -> ActionState.Used
  listOfNotNull(a.expiresAt, card.expiresAt).any { !now.isBefore(it) } -> ActionState.Expired
  else -> ActionState.Ready
}

/** What to say about the last thing sent while no answer (a newer `rev`) has come. */
internal fun waitingWords(card: Control.Card, acts: List<Control.Act>, now: Instant): String? = acts.lastOrNull { it.rev >= card.rev }?.let {
  "“${it.label.ifBlank { it.what }}” sent. " + if (waits(it, card, now)) "Waiting for the computer." else "The computer has not answered. You can try again."
}

private class CardUse(val card: Control.Card, val acts: List<Control.Act>, val now: Instant, val ask: (CardAction) -> Unit)

/** An agent's card (spec: _context/agent-cards.md). Knows only generic blocks, never what they are about. */
@Composable
internal fun AgentCard(card: Control.Card, sender: String, acts: List<Control.Act>, onAction: (Control.Card, CardAction) -> Unit, onForm: (Block.Form, JsonObject) -> Unit, onReply: () -> Unit) {
  // With the card as it was when tapped: it may change while the question is open, and the computer must know what I saw.
  var asking by remember { mutableStateOf<Pair<Control.Card, CardAction>?>(null) }
  var now by remember { mutableStateOf(Instant.now()) }
  val ends = remember(card, acts) {
    (listOfNotNull(card.expiresAt) + acts.filter { it.rev >= card.rev }.map { Instant.ofEpochMilli(it.ts).plusSeconds(ANSWER_SECONDS) } + card.blocks.flatMap { b ->
      when (b) { is Block.Actions -> b.items.mapNotNull { it.expiresAt }; is Block.Items -> b.items.mapNotNull { it.action?.expiresAt }; else -> emptyList() }
    }).sorted()
  }
  // Wakes up only when a button runs out, not every second.
  LaunchedEffect(ends) {
    now = Instant.now()
    for (end in ends) { delay((end.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0)); now = maxOf(Instant.now(), end) }
  }
  val use = CardUse(card, acts, now) { if (it.confirm != null) asking = card to it else onAction(card, it) }
  val head = listOf(card.from.ifBlank { sender }, card.thread).filter { it.isNotBlank() }.joinToString(" · ")
  Text(head, style = MaterialTheme.typography.labelMedium, color = LinkWellTheme.colors.onTheirsSoft)
  if (card.blocks.isEmpty()) Words(card.text)
  for (b in card.blocks) BlockView(b, use, onForm)
  waitingWords(card, acts, now)?.let { Note(it) }
  LwButton("Reply", onReply, kind = ButtonKind.Text)
  asking?.let { (seen, a) -> a.confirm?.let { q -> ConfirmDialog(q.title, q.text, q.ok, { asking = null }, danger = a.danger) { onAction(seen, a) } } }
}

@Composable private fun Words(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.onTheirs)
@Composable private fun Note(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, color = LinkWellTheme.colors.onTheirsSoft)

@Composable
private fun BlockView(b: Block, use: CardUse, onForm: (Block.Form, JsonObject) -> Unit) {
  val c = LinkWellTheme.colors
  when (b) {
    is Block.Text -> if (b.markdown) MarkdownText(b.text, ink = c.onTheirs, soft = c.onTheirsSoft, inset = c.theirsInset) else SelectionContainer { Words(b.text) }
    is Block.Unknown -> if (b.fallback.isNotBlank()) Words(b.fallback)
    is Block.Status -> Row(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
      Dot(b.state); Text(b.text, style = MaterialTheme.typography.titleMedium, color = c.onTheirs)
    }
    is Block.Fields -> SelectionContainer {
      Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) { b.items.forEach { (label, value) -> Column { Note(label); Words(value) } } }
    }
    is Block.Actions -> FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) { b.items.forEach { ActionButton(it, use) } }
    is Block.Progress -> Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
      Note(listOf(b.label, b.value?.let { "${it.toInt()}%" }.orEmpty()).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "Working" })
      val bar = Modifier.fillMaxWidth().height(6.dp)
      val value = b.value?.toFloat()?.div(100f)
      if (value != null) LinearProgressIndicator({ value }, bar, trackColor = c.theirsInset, drawStopIndicator = {})
      else if (!Motion.reduced) LinearProgressIndicator(bar, trackColor = c.theirsInset)
    }
    is Block.Items -> Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
      b.items.forEach { i ->
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
          i.state?.let { Dot(it) }
          Column(Modifier.weight(1f)) { Words(i.title); if (i.subtitle.isNotBlank()) Note(i.subtitle) }
          i.action?.let { ActionButton(it, use) }
        }
      }
    }
    // Column by column, so that each is as wide as its longest cell; one line per cell keeps the rows level.
    is Block.Table -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
      val columns = maxOf(b.columns.size, b.rows.maxOfOrNull { it.size } ?: 0)
      for (x in 0 until columns) Column {
        if (b.columns.isNotEmpty()) Text(b.columns.getOrElse(x) { "" }, style = MaterialTheme.typography.titleSmall, color = c.onTheirs, maxLines = 1)
        b.rows.forEach { r -> Text(r.getOrElse(x) { "" }.replace('\n', ' '), style = MaterialTheme.typography.bodyMedium, color = c.onTheirs, maxLines = 1) }
      }
    }
    is Block.Code -> SelectionContainer {
      Text(b.text, style = MonoStyle, color = c.onTheirs, softWrap = false, modifier = Modifier.fillMaxWidth().background(c.theirsInset, Corners.inset).horizontalScroll(rememberScrollState()).padding(Space.s))
    }
    is Block.Form -> FormBlock(b, use.acts.any { it.what == b.id && waits(it, use.card, use.now) }) { onForm(b, it) }
  }
}

/** Colour only repeats what the words say; a screen reader hears the state. */
@Composable
private fun Dot(state: String) {
  val c = LinkWellTheme.colors
  val (color, word) = when (state) {
    "success" -> c.online to "Done"
    "warning" -> c.mine to "Warning"
    "error" -> c.danger to "Error"
    "running" -> c.accent to "Running"
    else -> c.onTheirsSoft to "Info"
  }
  Box(Modifier.size(10.dp).background(color, CircleShape).semantics { contentDescription = word })
}

@Composable
private fun ActionButton(a: CardAction, use: CardUse) {
  val state = stateOf(a, use.card, use.acts, use.now)
  val label = when (state) { ActionState.Used -> "${a.label} · sent"; ActionState.Expired -> "${a.label} · too late"; else -> a.label }
  // Marigold stays for the one next step of a screen, so "primary" is not used for cards, of which there are many.
  LwButton(label, { use.ask(a) }, kind = if (a.danger) ButtonKind.Danger else ButtonKind.Secondary, enabled = state == ActionState.Ready)
}

@Composable
private fun FormBlock(f: Block.Form, sent: Boolean, onSend: (JsonObject) -> Unit) {
  val c = LinkWellTheme.colors
  if (sent) { Note("Form sent"); return }
  // Kept while the card is scrolled away. One text per input, in the order of the form.
  var texts by rememberSaveable(f.id, f.inputs.size) { mutableStateOf(ArrayList(f.inputs.map(CardCodec::initial))) }
  fun set(i: Int, v: String) { texts = ArrayList(texts).also { it[i] = v } }
  f.inputs.forEachIndexed { i, input ->
    val label = input.label + if (input.required) " *" else ""
    val raw = texts[i]
    when (input.type) {
      "toggle" -> Row(
        Modifier.fillMaxWidth().toggleable(raw == "true", role = Role.Switch) { set(i, it.toString()) }.heightIn(min = Space.target),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
      ) {
        Text(input.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = c.onTheirs)
        Switch(raw == "true", null, Modifier.clearAndSetSemantics {})
      }
      "select", "multiselect" -> Column {
        val many = input.type == "multiselect"
        val on = if (many) CardCodec.chosen(raw) else listOf(raw)
        Text(label, style = MaterialTheme.typography.titleSmall, color = c.onTheirs)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
          input.options.forEach { o -> FilterToggle(o.label, o.value in on, { set(i, if (!many) o.value else CardCodec.joined(if (o.value in on) on - o.value else on + o.value)) }) }
        }
      }
      else -> LwField(
        raw, { set(i, it) }, label, placeholder = if (input.type == "date") "2026-12-31" else null,
        error = if (raw.isNotBlank() && CardCodec.value(input, raw) == null) (if (input.type == "date") "Write it like 2026-12-31" else "Enter a number") else null,
        keyboardType = if (input.type == "number") KeyboardType.Number else KeyboardType.Text,
      )
    }
  }
  if (f.inputs.any { it.required && it.type != "toggle" }) Note("* must be filled in")
  val values = f.inputs.mapIndexed { i, input -> input to CardCodec.value(input, texts[i]) }
  val ready = values.withIndex().all { (i, v) -> v.second != null || (!v.first.required && texts[i].isBlank()) }
  LwButton(f.submit, { onSend(JsonObject(values.mapNotNull { (input, v) -> v?.let { input.id to it } }.toMap())) }, Modifier.fillMaxWidth(), ButtonKind.Secondary, enabled = ready)
}
