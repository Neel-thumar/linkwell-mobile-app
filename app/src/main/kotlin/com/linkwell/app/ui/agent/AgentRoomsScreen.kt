package com.linkwell.app.ui.agent

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.AgentJoinKey
import com.linkwell.app.AgentRoomKey
import com.linkwell.app.app
import com.linkwell.app.data.db.AgentRoomRow
import com.linkwell.app.data.db.ended
import com.linkwell.app.data.db.title
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.app.ui.components.TonalButton
import com.linkwell.app.ui.qr.scanQr
import com.linkwell.app.ui.theme.BrandGradient
import com.linkwell.core.agent.AgentLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Agent rooms on this phone: start one for your agent, join one by QR or link.
 * Works signed in or out (rooms need no account).
 */
@Composable
fun AgentRoomsScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val rows by remember { container.db.agents().roomRows() }.collectAsStateWithLifecycle(emptyList())
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  var starting by remember { mutableStateOf(false) }
  var pasting by remember { mutableStateOf(false) }
  var forget by remember { mutableStateOf<AgentRoomRow?>(null) }

  // Refresh each live room's state once (who joined, time left, closed).
  LaunchedEffect(Unit) {
    withContext(Dispatchers.IO) {
      container.agents.let { a -> container.db.agents().rooms().filter { !it.toModelEnded() }.forEach { runCatching { a.sync(it.key) } } }
    }
  }

  fun handle(text: String) {
    val link = AgentLinks.parse(text)
    when {
      link != null -> open(AgentJoinKey(link.hub, link.secret))
      AgentLinks.isAgentSeatLink(text) -> scope.launch { snackbar.showSnackbar("That link is for the AI agent, not for your phone. Paste it into your agent.") }
      else -> scope.launch { snackbar.showSnackbar("That isn't an agent room link.") }
    }
  }

  fun scan() = scope.launch {
    val text = runCatching { scanQr(context) }.getOrElse { snackbar.showSnackbar(friendlyError(it)); null } ?: return@launch
    handle(text)
  }

  Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
    Column(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
      ScreenHeader("Agent rooms", back, subtitle = "Chat with an AI agent and run the room. No account needed.")
      Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        val c = com.linkwell.app.ui.components.ActionColors
        com.linkwell.app.ui.components.ActionCircle("New room", LwIcons.Agent, c.Amber, { if (!runner.busy) starting = true })
        com.linkwell.app.ui.components.ActionCircle("Scan QR", LwIcons.Scan, c.Teal, { scan() })
        com.linkwell.app.ui.components.ActionCircle("Paste link", LwIcons.AddLink, c.Purple, { pasting = true })
      }
      if (runner.busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp))
      if (rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          EmptyState(
            "No agent rooms yet",
            "Start a room and paste the invite into your AI agent, or scan the QR an agent or the LinkWell website shows you.",
          )
        }
      } else {
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
          items(rows, key = { it.key }) { row -> AgentRoomRowItem(row, onLong = { forget = row }) { open(AgentRoomKey(row.key)) } }
        }
      }
    }
  }

  if (starting) {
    StartAgentRoomDialog(container.session.value?.identity?.username.orEmpty(), onDismiss = { starting = false }) { purpose, name ->
      runner.run {
        val (key, invite) = container.agents.start(container.agentHub(), purpose.ifBlank { null }, name.ifBlank { null })
        container.freshAgentInvite = key to invite
        withContext(Dispatchers.Main) { open(AgentRoomKey(key)) }
      }
    }
  }
  if (pasting) PasteAgentLinkDialog(onDismiss = { pasting = false }) { handle(it) }
  forget?.let { row ->
    AlertDialog(
      onDismissRequest = { forget = null },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Remove ${row.title}?") },
      text = { Text(if (row.ended) "Its messages are deleted from this phone." else "Its messages are deleted from this phone and you leave the room. The room itself keeps running until it ends; end it from the room first if you want it closed.") },
      confirmButton = { TextButton(onClick = { forget = null; AppScope.launch { container.agents.forget(row.key) } }) { Text("Remove") } },
      dismissButton = { TextButton(onClick = { forget = null }) { Text("Cancel") } },
    )
  }
}

private fun com.linkwell.app.data.db.AgentRoomEntity.toModelEnded() = status == "closed" || status == "expired" || status == com.linkwell.core.agent.AgentRoom.ENDED

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AgentRoomRowItem(row: AgentRoomRow, onLong: () -> Unit, onClick: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  Row(
    Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 20.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Avatar(row.title, 54.dp, icon = LwIcons.Agent)
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(shortTime(row.lastAt ?: row.createdAt), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
      }
      Text(
        row.lastText?.let { (if (row.lastMine == true) "You: " else "") + it.replace('\n', ' ') }
          ?: agentStatus(row.status, row.peerJoined, row.peerName, row.expiresAt),
        style = MaterialTheme.typography.bodyMedium, color = if (row.unread > 0) colors.onSurface else colors.onSurfaceVariant,
        fontWeight = if (row.unread > 0) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
      )
      Text(
        agentStatus(row.status, row.peerJoined, row.peerName, row.expiresAt), style = MaterialTheme.typography.labelSmall,
        color = if (row.ended) colors.error else colors.primary, maxLines = 1,
      )
    }
    if (row.unread > 0) {
      Spacer(Modifier.width(8.dp))
      Box(Modifier.heightIn(min = 22.dp).clip(CircleShape).background(BrandGradient).padding(horizontal = 7.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
        Text(if (row.unread > 99) "99+" else row.unread.toString(), color = Color.White, style = MaterialTheme.typography.labelSmall)
      }
    }
  }
}
