package com.linkwell.app.ui.agent

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwTextField
import com.linkwell.app.ui.components.TonalButton
import com.linkwell.core.agent.AgentInviteResponse
import java.time.Instant
import kotlinx.coroutines.launch

/** "23 h 5 min", "42 min", "under a minute". */
fun timeLeft(seconds: Long): String = when {
  seconds >= 3600 -> "${seconds / 3600} h ${(seconds % 3600) / 60} min"
  seconds >= 60 -> "${seconds / 60} min"
  else -> "under a minute"
}

fun secondsUntil(iso: String, now: Instant = Instant.now()): Long =
  runCatching { Instant.parse(iso).epochSecond - now.epochSecond }.getOrDefault(0).coerceAtLeast(0)

/** One line about a room's state, for lists and the top bar. */
fun agentStatus(status: String, peerJoined: Boolean, peerName: String?, expiresAt: String, now: Instant = Instant.now()): String = when (status) {
  "closed" -> "Ended"
  "expired" -> "Expired"
  com.linkwell.core.agent.AgentRoom.ENDED -> "Ended or moved to another phone"
  else -> {
    val left = "ends in " + timeLeft(secondsUntil(expiresAt, now))
    if (!peerJoined) "Waiting for the agent · $left" else (peerName?.let { "$it · " } ?: "Agent joined · ") + left
  }
}

/**
 * The agent's invite: a ready message with its one-time link, for the user to paste
 * into their agent (any AI chat or tool). Shared only when the user taps Copy or Share.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentInviteSheet(invite: AgentInviteResponse, onDismiss: () -> Unit) {
  val context = LocalContext.current
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()
  ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text("Invite your agent", style = MaterialTheme.typography.titleLarge)
      Text(
        "Paste this into your AI agent's chat. It explains how to join this room. The link works once, until ${shortTime(invite.expiresAt)}.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(
        invite.message, maxLines = 8, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp),
      )
      Row {
        TonalButton("Copy", {
          scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Agent invite", invite.message))) }
        }, Modifier.weight(1f), icon = LwIcons.Copy)
        Spacer(Modifier.width(12.dp))
        GradientButton("Share", {
          context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, invite.message), "Send to your agent"))
        }, Modifier.weight(1f), icon = LwIcons.Share)
      }
    }
  }
}

/** Ask for what the room is about and the name the agent will see. */
@Composable
fun StartAgentRoomDialog(defaultName: String, onDismiss: () -> Unit, start: (purpose: String, name: String) -> Unit) {
  var purpose by remember { mutableStateOf("") }
  var name by remember { mutableStateOf(defaultName) }
  AlertDialog(
    onDismissRequest = onDismiss,
    shape = RoundedCornerShape(28.dp),
    title = { Text("New agent room") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          "A private room for you and one AI agent. You'll get a message to paste into your agent. Rooms last 24 hours; extend them any time.",
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LwTextField(purpose, { purpose = it.take(200) }, "What is it about? (optional)", LwIcons.Info)
        LwTextField(name, { name = it.take(60) }, "Your name for the agent (optional)", LwIcons.Person)
        Spacer(Modifier.height(2.dp))
      }
    },
    confirmButton = { TextButton(onClick = { onDismiss(); start(purpose.trim(), name.trim()) }) { Text("Create") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

/** Paste a phone link (when the QR can't be scanned). */
@Composable
fun PasteAgentLinkDialog(onDismiss: () -> Unit, submit: (String) -> Unit) {
  var text by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    shape = RoundedCornerShape(28.dp),
    title = { Text("Join with a link") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Paste the phone link an agent or the LinkWell website gave you (…/agent-connect/phone#lwl_…).", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LwTextField(text, { text = it.trim() }, "Link", LwIcons.Link)
      }
    },
    confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onDismiss(); submit(text) }) { Text("Continue") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
