package com.linkwell.app.ui.chat

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linkwell.app.ui.components.LwTextField
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.control.Arg
import com.linkwell.core.control.Control
import com.linkwell.core.control.ControlCodec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

/**
 * Cards for device-control messages (spec: _context/device-control-protocol.md). Messages from the script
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
  onRetry: () -> Unit,
) {
  val lw = LinkWellTheme.colors
  when (control) {
    is Control.Cmd, is Control.Tap, is Control.FormSubmit -> Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.End) {
      Surface(
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        modifier = Modifier.widthIn(max = 300.dp),
      ) {
        Text(
          (m.body ?: "") + if (m.state == com.linkwell.core.chat.SendState.FAILED) "  · tap to retry" else "",
          Modifier.padding(horizontal = 12.dp, vertical = 6.dp).then(if (m.state == com.linkwell.core.chat.SendState.FAILED) Modifier.clickableNoRipple(onRetry) else Modifier),
          style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
          color = if (m.state == com.linkwell.core.chat.SendState.FAILED) lw.danger else MaterialTheme.colorScheme.primary,
        )
      }
    }
    else -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
      Surface(
        shape = RoundedCornerShape(18.dp), color = lw.bubbleTheirs, shadowElevation = 1.dp,
        modifier = Modifier.widthIn(max = 340.dp),
      ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          when (control) {
            is Control.Reply -> ReplyCard(control, onCmd)
            is Control.Confirm -> ConfirmCard(control, m, control.id in answered, onTap)
            is Control.Menu -> MenuCard(control, onCmd)
            is Control.Form -> FormCard(control, control.id in answered, onSubmit)
            is Control.Job -> JobCard(control, onCmd)
            else -> Unit
          }
        }
      }
    }
  }
}

@Composable
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
  this.then(Modifier.clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onClick))

@Composable
private fun Mono(text: String, modifier: Modifier = Modifier) {
  SelectionContainer {
    Text(
      text, modifier, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 17.sp,
      color = LinkWellTheme.colors.onBubbleTheirs,
    )
  }
}

private const val SHORT_LINES = 14

@Composable
private fun ReplyCard(r: Control.Reply, onCmd: (String, JsonObject?) -> Unit) {
  val lw = LinkWellTheme.colors
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()
  var expanded by remember { mutableStateOf(false) }
  val lines = r.text.lines()
  val long = lines.size > SHORT_LINES
  val shown = if (long && !expanded) lines.take(SHORT_LINES).joinToString("\n") else r.text
  val (statusText, statusColor) = when (r.status) {
    "error" -> "Error" to lw.danger
    "denied" -> "Denied" to lw.danger
    "unknown" -> "Unknown command" to lw.danger
    "running" -> "Running" to MaterialTheme.colorScheme.primary
    else -> null to Color.Unspecified
  }
  statusText?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = statusColor) }
  if (r.text.isNotBlank()) Mono(shown)
  Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
    if (r.text.isNotBlank()) TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Output", r.text))) } }) { Text("Copy") }
    if (long) TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show less" else "Show more (${lines.size - SHORT_LINES} lines)") }
    if (r.more && r.job != null && r.next != null) {
      TextButton(onClick = { onCmd("log", JsonObject(mapOf("job" to JsonPrimitive(r.job!!.toLongOrNull() ?: 0), "offset" to JsonPrimitive(r.next!!)))) }) { Text("Load more") }
    }
  }
}

@Composable
private fun ConfirmCard(c: Control.Confirm, m: ChatMessage, answeredAlready: Boolean, onTap: (Control.Confirm, String) -> Unit) {
  val lw = LinkWellTheme.colors
  val sentAt = remember(m.createdAt) { runCatching { Instant.parse(m.createdAt).toEpochMilli() }.getOrDefault(System.currentTimeMillis()) }
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  var tapped by remember { mutableStateOf(false) }
  val done = answeredAlready || tapped
  val expired = ControlCodec.confirmExpired(c, sentAt, now)
  LaunchedEffect(done, expired) { while (!done && !ControlCodec.confirmExpired(c, sentAt, now)) { delay(1000); now = System.currentTimeMillis() } }
  Text(c.text, style = MaterialTheme.typography.bodyMedium, color = lw.onBubbleTheirs)
  when {
    done -> Text("Answered", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    expired -> Text("Expired. Send the command again.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    else -> {
      val left = ((sentAt + c.ttlSeconds * 1000L - now) / 1000).coerceAtLeast(0)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = { tapped = true; onTap(c, "yes") }) { Text(c.yes) }
        OutlinedButton(onClick = { tapped = true; onTap(c, "no") }) { Text(c.no) }
        Text("${left}s", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MenuCard(menu: Control.Menu, onCmd: (String, JsonObject?) -> Unit) {
  if (menu.title.isNotBlank()) Text(menu.title, style = MaterialTheme.typography.titleSmall, color = LinkWellTheme.colors.onBubbleTheirs)
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    menu.buttons.forEach { b -> OutlinedButton(onClick = { onCmd(b.cmd, b.args) }) { Text(b.label) } }
  }
}

@Composable
private fun FormCard(f: Control.Form, answeredAlready: Boolean, onSubmit: (Control.Form, JsonObject) -> Unit) {
  val values: SnapshotStateMap<String, String> = remember { mutableStateMapOf() }
  var sent by remember { mutableStateOf(false) }
  val done = answeredAlready || sent
  if (f.title.isNotBlank()) Text(f.title, style = MaterialTheme.typography.titleSmall, color = LinkWellTheme.colors.onBubbleTheirs)
  f.fields.forEach { a ->
    if (done) {
      Text("${a.label}: ${values[a.name].orEmpty()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else if (a.type == "bool") {
      Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Switch(values[a.name] == "true", { values[a.name] = it.toString() })
        Spacer(Modifier.padding(4.dp)); Text(a.label)
      }
    } else if (a.type == "choice" && a.choices.isNotEmpty()) {
      Text(a.label + if (a.required) " *" else "", style = MaterialTheme.typography.labelMedium)
      FlowRowChoices(a, values[a.name]) { values[a.name] = it }
    } else {
      LwTextField(
        values[a.name].orEmpty(), { values[a.name] = it }, a.label + if (a.required) " *" else "", LwIcons.Edit,
        keyboardType = if (a.type == "number") androidx.compose.ui.text.input.KeyboardType.Number else androidx.compose.ui.text.input.KeyboardType.Text,
      )
    }
  }
  if (done) {
    Text("Sent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
  } else {
    val missing = f.fields.any { it.required && values[it.name].isNullOrBlank() && it.type != "bool" }
    Button(enabled = !missing, onClick = {
      sent = true
      onSubmit(f, JsonObject(f.fields.mapNotNull { a ->
        val raw = values[a.name]
        if (raw.isNullOrBlank() && a.type != "bool") null else a.name to ControlCodec.typed(a, raw ?: "false")
      }.toMap()))
    }) { Text("Send") }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowChoices(a: Arg, selected: String?, onPick: (String) -> Unit) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    a.choices.forEach { c ->
      androidx.compose.material3.FilterChip(selected == c, { onPick(c) }, { Text(c) })
    }
  }
}

@Composable
private fun JobCard(j: Control.Job, onCmd: (String, JsonObject?) -> Unit) {
  val lw = LinkWellTheme.colors
  val jobArg = JsonObject(mapOf("job" to JsonPrimitive(j.job.toLongOrNull() ?: 0)))
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(j.label.ifBlank { "Job ${j.job}" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = lw.onBubbleTheirs)
    val (txt, col) = when (j.state) {
      "done" -> (if (j.exit != null && j.exit != 0) "Done (exit ${j.exit})" else "Done") to MaterialTheme.colorScheme.primary
      "failed" -> "Failed" to lw.danger
      "stopped" -> "Stopped" to MaterialTheme.colorScheme.onSurfaceVariant
      "queued" -> "Queued" to MaterialTheme.colorScheme.onSurfaceVariant
      else -> "Running" to MaterialTheme.colorScheme.primary
    }
    Text(txt, style = MaterialTheme.typography.labelMedium, color = col)
  }
  if (!j.finished) {
    if (j.progress != null) LinearProgressIndicator(progress = { j.progress!!.toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
    else LinearProgressIndicator(Modifier.fillMaxWidth())
  }
  j.tail?.takeIf { it.isNotBlank() }?.let { Mono(it) }
  Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    if (!j.finished) TextButton(onClick = { onCmd("stop", jobArg) }) { Text("Stop", color = lw.danger) }
    TextButton(onClick = { onCmd("log", jobArg) }) { Text("View log") }
  }
}
