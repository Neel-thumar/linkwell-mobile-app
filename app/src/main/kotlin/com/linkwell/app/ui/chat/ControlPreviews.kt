package com.linkwell.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.linkwell.app.ui.components.SheetBody
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import com.linkwell.core.control.Arg
import com.linkwell.core.control.Button
import com.linkwell.core.control.Cap
import com.linkwell.core.control.Control
import java.time.Instant

// Every card and the command bar, light beside dark, and at 200% text.

private fun arg(name: String, label: String, type: String = "text", required: Boolean = false, choices: List<String> = emptyList()) = Arg(name, type, required, label, choices)
private val hello = Control.Hello(
  1, "My computer", "1",
  listOf(
    Cap("status", "Status", emptyList(), false, false, false, null), Cap("shot", "Take a screenshot", emptyList(), false, false, true, "Screen"),
    Cap("wipe", "Empty a folder", listOf(arg("folder", "Folder", required = true), arg("force", "Force", "bool")), true, false, false, "Files"),
  ),
  listOf(Button("Status", "status", null), Button("Screenshot", "shot", null)),
)
private fun message(body: String?, mine: Boolean = false, state: SendState = SendState.SENT) =
  ChatMessage("x", "x", "c", 1, "d", "My computer", mine, body, Content.CONTROL, createdAt = Instant.now().toString(), state = state)

@Composable
private fun Card(c: Control, body: String? = null, mine: Boolean = false, state: SendState = SendState.SENT, answered: Set<String> = emptySet(), dangerous: Boolean = false) =
  ControlRow(message(body, mine, state), c, answered, { _, _ -> }, { _, _ -> }, { _, _ -> }, dangerous) {}

@Composable
private fun Both(content: @Composable () -> Unit) = Row {
  for (dark in listOf(false, true)) LinkWellTheme(darkTheme = dark, reducedMotion = true) {
    Column(Modifier.weight(1f).fillMaxHeight().background(LinkWellTheme.colors.chatBackground).padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.s)) { content() }
  }
}

@Composable private fun Answers() {
  Card(Control.Cmd("1", "status", null), "▶ status", mine = true)
  Card(Control.Reply("1", "ok", "up 3 days, 4:12\nload 0.42 0.31 0.30\n" + (1..20).joinToString("\n") { "disk$it  41% used" }, false, null, null))
  Card(Control.Reply("1", "denied", "stale", false, null, null))
  Card(Control.Job("7", "running", 0.4, "Backup", "photos/2024 done", null))
  Card(Control.Job("8", "done", null, "Build", null, 2))
  Card(Control.Cmd("2", "wipe", null), "▶ wipe /tmp", mine = true, state = SendState.FAILED)
}
@Composable private fun Questions() {
  Card(Control.Confirm("m1", null, null, "Delete 41 files in /tmp?", "Delete them", "Keep them", 60), dangerous = true)
  Card(Control.Confirm("m2", null, null, "Restart now?", "Yes", "No", 60), answered = setOf("m2"))
  Card(Control.Menu("m3", "Music", listOf(Button("Play", "play", null), Button("Pause", "pause", null), Button("Next song", "next", null))))
  Card(Control.Form("m4", null, "Say something", "echo", listOf(arg("text", "Text", required = true), arg("voice", "Voice", "choice", choices = listOf("Calm", "Loud")), arg("twice", "Say it twice", "bool"))))
}
@Composable private fun Bar() {
  CommandBar(hello, "", { _, _ -> }, {}, {})
  CommandBar(hello, "/s", { _, _ -> }, {}, {})
  Column(Modifier.background(LinkWellTheme.colors.raised).padding(top = Space.l)) { SheetBody("What My computer can do") { CommandList(hello, {}, {}, {}) } }
}

private const val PAGE = "spec:width=720dp,height=1200dp,dpi=240"
private const val LONG = "spec:width=720dp,height=2200dp,dpi=160"
@Preview(device = PAGE) @Composable fun AnswersBoth() = Both { Answers() }
@Preview(device = LONG, fontScale = 2f) @Composable fun AnswersBig() = Both { Answers() }
@Preview(device = PAGE) @Composable fun QuestionsBoth() = Both { Questions() }
@Preview(device = LONG, fontScale = 2f) @Composable fun QuestionsBig() = Both { Questions() }
@Preview(device = PAGE) @Composable fun BarBoth() = Both { Bar() }
@Preview(device = LONG, fontScale = 2f) @Composable fun BarBig() = Both { Bar() }
