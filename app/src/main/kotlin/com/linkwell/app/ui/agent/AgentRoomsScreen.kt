package com.linkwell.app.ui.agent

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.AgentRoomKey
import com.linkwell.app.AppContainer
import com.linkwell.app.app
import com.linkwell.app.data.db.AgentRoomRow
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.CountBadge
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIconButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwMenu
import com.linkwell.app.ui.components.LwMenuItem
import com.linkwell.app.ui.components.LwRow
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.LwSheet
import com.linkwell.app.ui.components.SettingItem
import com.linkwell.app.ui.components.listPadding
import com.linkwell.app.ui.qr.rememberCodeScanner
import com.linkwell.app.ui.theme.Space
import com.linkwell.app.ui.theme.isLargeText
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** AI chats on this phone: start one, or join one by code or link. Works signed in or out (they need no account). Spec 4.12. */
@Composable
fun AgentRoomsScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val container = LocalContext.current.app.container
  // Null until read, so an existing list never flashes "No AI chats yet".
  val rows by remember { container.db.agents().roomRows() }.collectAsStateWithLifecycle(null)
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  var starting by remember { mutableStateOf(false) }
  var startProblem by remember { mutableStateOf<String?>(null) }
  var joining by remember { mutableStateOf(false) }
  var removing by remember { mutableStateOf<AgentRoomRow?>(null) }
  // A phone link that was scanned goes to its own question (AgentJoinKey, through navigation).
  val scan = rememberCodeScanner(snackbar)

  // Refresh each live chat's state once (who joined, when it ends). Quiet: what is stored stays readable offline.
  LaunchedEffect(Unit) {
    withContext(Dispatchers.IO) { container.db.agents().rooms().filterNot { isOver(it.status) }.forEach { runCatching { container.agents.sync(it.key) } } }
  }

  AgentRoomsContent(
    rows, rememberNow(), snackbar, back, open = { open(AgentRoomKey(it.key)) }, remove = { removing = it },
    start = { startProblem = null; starting = true }, join = { joining = true },
  )

  if (starting) LwSheet(onDismiss = { starting = false }, title = "Start an AI chat") {
    StartForm(runner.busy, startProblem, container.session.value?.identity?.username.orEmpty()) { topic, name ->
      startProblem = null
      val made = arrayOfNulls<String>(1)
      runner.run(
        onDone = { if (starting) { starting = false; made[0]?.let { open(AgentRoomKey(it)) } } },
        onError = { if (starting) startProblem = friendlyError(it); starting },
      ) {
        val (key, invite) = container.agents.start(container.agentHub(), topic.ifBlank { null }, name.ifBlank { null })
        container.freshAgentInvite = key to invite
        made[0] = key
      }
    }
  }
  if (joining) LwSheet(onDismiss = { joining = false }, title = "Join with a code or link") {
    JoinForm(scan = { joining = false; scan() }) { joining = false; container.pendingAgentLink.value = it }
  }
  removing?.let { row ->
    RemoveAiChatDialog(aiChatTitle(row.purpose, row.peerName), isOver(row.status), { removing = null }) { removeAiChat(container, row.key) }
  }
}

internal fun removeAiChat(container: AppContainer, key: String) {
  AiDrafts.texts.remove(key)
  if (container.freshAgentInvite?.first == key) container.freshAgentInvite = null
  AppScope.launch { container.agents.forget(key) }
}

@Composable
internal fun AgentRoomsContent(
  rows: List<AgentRoomRow>?, now: Instant, snackbar: SnackbarHostState?, back: () -> Unit, open: (AgentRoomRow) -> Unit, remove: (AgentRoomRow) -> Unit,
  start: () -> Unit, join: () -> Unit,
) = LwScreen(
  title = "AI chats", back = back, snackbar = snackbar, scroll = false,
  bottom = if (rows.isNullOrEmpty()) null else ({ LwButton("Start an AI chat", start, Modifier.fillMaxWidth(), icon = LwIcons.Add) }),
) {
  when {
    rows == null -> Unit
    rows.isEmpty() -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
      EmptyState("No AI chats yet", "Chat here with an AI agent you already use, like the one in your AI app. You need no account for it.") {
        LwButton("Start an AI chat", start, Modifier.fillMaxWidth())
        LwButton("Join with a code or link", join, Modifier.fillMaxWidth().padding(top = Space.s), ButtonKind.Secondary)
      }
    }
    else -> LazyColumn(Modifier.weight(1f), contentPadding = listPadding(extra = Space.s)) {
      items(rows, key = { it.key }, contentType = { "chat" }) { row -> AiChatRow(row, now, { open(row) }, { remove(row) }) }
      item(key = "join", contentType = "join") { SettingItem("Join with a code or link", LwIcons.AddLink, opens = true, onClick = join) }
    }
  }
}

@Composable
private fun AiChatRow(row: AgentRoomRow, now: Instant, onClick: () -> Unit, onRemove: () -> Unit) {
  var menu by remember { mutableStateOf(false) }
  val title = aiChatTitle(row.purpose, row.peerName)
  LwRow(
    title, subtitle = AnnotatedString(remember(row, now) { rowWords(row, now) }), subtitleLines = if (isLargeText) 4 else 2,
    leading = { Avatar(title, kind = AvatarKind.Agent) }, meta = shortTime(row.lastAt ?: row.createdAt), onClick = onClick,
    trailing = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        if (row.unread > 0) CountBadge(row.unread)
        Box {
          LwIconButton(LwIcons.More, "More for $title", { menu = true })
          LwMenu(menu, { menu = false }) { LwMenuItem("Remove", LwIcons.Delete, danger = true) { menu = false; onRemove() } }
        }
      }
    },
  )
}
