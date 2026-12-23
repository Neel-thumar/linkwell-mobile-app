package com.linkwell.app.ui.agent

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.linkwell.app.data.db.AgentRoomRow
import com.linkwell.app.ui.common.clockTime
import com.linkwell.app.ui.common.dayAndTime
import com.linkwell.app.ui.common.plural
import com.linkwell.app.ui.common.rememberPaste
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ButtonStack
import com.linkwell.app.ui.components.ConfirmDialog
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwField
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.NoticeKind
import com.linkwell.app.ui.components.NumberedSteps
import com.linkwell.app.ui.components.SheetRow
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.components.Spinner
import com.linkwell.app.ui.components.Step
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.agent.AgentLink
import com.linkwell.core.agent.AgentLinks
import com.linkwell.core.agent.AgentRoom
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Words and parts shared by the AI chat screens. The code says "agent room" (the hub's name), the person only sees "AI chat".

internal const val SERVER_READS = "The server can read AI chats"
internal const val USED_LINK = "This code was already used or is too old. Ask for a new one."

internal fun aiChatTitle(purpose: String?, agentName: String?): String =
  purpose?.takeIf { it.isNotBlank() } ?: agentName?.takeIf { it.isNotBlank() } ?: "AI chat"

internal fun isOver(status: String) = status == "closed" || status == "expired" || status == AgentRoom.ENDED

internal fun secondsUntil(iso: String, now: Instant = Instant.now()): Long =
  runCatching { Instant.parse(iso).epochSecond - now.epochSecond }.getOrDefault(0).coerceAtLeast(0)

/** "Ends tomorrow at 14:05", in the last hour "Ends in 42 minutes". */
internal fun endsWords(expiresAt: String, now: Instant = Instant.now()): String {
  val left = secondsUntil(expiresAt, now)
  return when {
    left < 60 -> "Ends in less than a minute"
    left < 3600 -> "Ends in ${plural((left / 60).toInt(), "minute")}"
    else -> "Ends ${dayAndTime(expiresAt, now)}"
  }
}

/** What a row in the list says under the title: state first, then the newest message. */
internal fun rowWords(row: AgentRoomRow, now: Instant = Instant.now()): String {
  val state = when {
    isOver(row.status) -> "Ended"
    !row.peerJoined -> "Waiting for your AI agent · ${endsWords(row.expiresAt, now)}"
    else -> endsWords(row.expiresAt, now)
  }
  val last = row.lastText?.let { (if (row.lastMine == true) "You: " else "") + it.trim().replace(Regex("\\s+"), " ").take(160) }
  return listOfNotNull(state, last).joinToString("\n")
}

/** The present time, moving every half minute, for "Ends in …". */
@Composable
internal fun rememberNow(): Instant {
  val now by produceState(Instant.now()) { while (true) { delay(30_000); value = Instant.now() } }
  return now
}

/** What "Join with a code or link" does with a pasted text: a link to open, or a sentence. */
internal sealed interface PastedLink {
  class Open(val link: AgentLink) : PastedLink
  class Wrong(val why: String) : PastedLink
}

internal fun readPastedLink(text: String): PastedLink {
  AgentLinks.parse(text)?.let { return PastedLink.Open(it) }
  // Maybe a whole message was pasted.
  Regex("""(?:https?|linkwell)://\S+""").findAll(text).firstNotNullOfOrNull { AgentLinks.parse(it.value.trimEnd('.', ',', ')')) }?.let { return PastedLink.Open(it) }
  return PastedLink.Wrong(
    if (AgentLinks.isAgentSeatLink(text)) "This link is for your AI agent. Paste it into your AI app." else "This isn't a link to an AI chat.",
  )
}

/** Inside of the "Start an AI chat" sheet. */
@Composable
internal fun ColumnScope.StartForm(busy: Boolean, problem: String?, defaultName: String, start: (topic: String, name: String) -> Unit) {
  var topic by remember { mutableStateOf("") }
  var name by remember { mutableStateOf(defaultName) }
  Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.l)) {
    Text("You get an invitation to paste into your AI app. An AI chat ends after a day, or later if you want.", style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.inkSoft)
    LwField(topic, { topic = it }, "Topic (optional)", placeholder = "Plan my trip", enabled = !busy, maxLength = 200, imeAction = ImeAction.Next, capitalization = KeyboardCapitalization.Sentences)
    LwField(name, { name = it }, "Your name (optional)", help = "The AI agent sees it.", enabled = !busy, maxLength = 60, capitalization = KeyboardCapitalization.Words)
  }
  problem?.let { Notice(it, kind = NoticeKind.Danger, icon = LwIcons.Error) }
  Column(Modifier.padding(horizontal = Space.gutter).padding(top = Space.l)) {
    LwButton("Start", { start(topic.trim(), name.trim()) }, Modifier.fillMaxWidth(), busy = busy)
    SlowNote(busy)
  }
}

/** Inside of the "Join with a code or link" sheet. */
@Composable
internal fun ColumnScope.JoinForm(scan: () -> Unit, opened: (AgentLink) -> Unit) {
  var text by remember { mutableStateOf("") }
  var problem by remember { mutableStateOf<String?>(null) }
  fun go() = when (val r = readPastedLink(text)) { is PastedLink.Open -> opened(r.link); is PastedLink.Wrong -> problem = r.why }
  val paste = rememberPaste { if (it.isEmpty()) problem = "Nothing to paste. Copy the link first." else { text = it; problem = null } }
  SheetRow("Scan a code", LwIcons.Scan, detail = "The LinkWell website or your AI agent shows one", onClick = scan)
  Column(Modifier.padding(horizontal = Space.gutter).padding(top = Space.l), verticalArrangement = Arrangement.spacedBy(Space.l)) {
    LwField(
      text, { text = it; problem = null }, "Or paste a link", error = problem, keyboardType = KeyboardType.Uri, onDone = { if (text.isNotBlank()) go() },
      trailing = { LwButton("Paste", paste, kind = ButtonKind.Text, icon = LwIcons.Paste) },
    )
    LwButton("Continue", ::go, Modifier.fillMaxWidth(), enabled = text.isNotBlank())
  }
}

/** An invitation the person can hand to their AI agent. [message] holds a link that works once; giving it on is its purpose. */
internal class Invitation(val message: String, val expiresAt: String)

/**
 * "Copy, paste, come back", then the waiting line. [invitation] null: it was shown before and is gone, or too old; the first step
 * then makes a new one.
 */
@Composable
internal fun InviteSteps(invitation: Invitation?, making: Boolean, make: () -> Unit, modifier: Modifier = Modifier, copied: Boolean, copy: () -> Unit, share: () -> Unit) {
  val c = LinkWellTheme.colors
  Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.l)) {
    NumberedSteps(
      listOf(
        if (invitation != null) Step("Copy this invitation.", "It works once, until ${clockTime(invitation.expiresAt)}.") else Step("Make an invitation and copy it."),
        Step("Paste it into your AI app."),
        Step("Come back here."),
      ),
      done = if (copied) 1 else 0,
    )
    ButtonStack(Modifier.padding(horizontal = Space.gutter)) {
      if (invitation == null) LwButton("Make an invitation", make, Modifier.fillMaxWidth(), busy = making)
      else {
        LwButton(if (copied) "Copy again" else "Copy invitation", copy, Modifier.fillMaxWidth(), icon = LwIcons.Copy)
        LwButton("Share it", share, Modifier.fillMaxWidth(), ButtonKind.Secondary, LwIcons.Share)
      }
      SlowNote(making)
    }
    Row(Modifier.padding(horizontal = Space.gutter), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
      Spinner(Sizes.iconSmall, c.inkSoft)
      Text("Waiting for your AI agent to join", style = MaterialTheme.typography.bodyLarge, color = c.inkSoft)
    }
  }
}

/** Copies text on the person's tap. */
@Composable
internal fun rememberCopy(): (label: String, text: String) -> Unit {
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()
  return remember(clipboard, scope) { { label, text -> scope.launch { runCatching { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, text))) } } } }
}

internal fun shareInvitation(context: Context, invitation: Invitation) {
  val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, invitation.message)
  runCatching { context.startActivity(Intent.createChooser(send, "Send to your AI agent")) }
}

@Composable
internal fun RemoveAiChatDialog(title: String, over: Boolean, onDismiss: () -> Unit, remove: () -> Unit) = ConfirmDialog(
  "Remove $title?",
  "Its messages are deleted from this phone. You can't undo this." + if (over) "" else " The AI chat itself goes on without you until it ends. To stop it, open it and end it first.",
  "Remove from this phone", onDismiss, onConfirm = remove,
)
