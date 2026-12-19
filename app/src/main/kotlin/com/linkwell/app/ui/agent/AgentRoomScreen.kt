package com.linkwell.app.ui.agent

import android.content.ClipData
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.clockTime
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.richText
import com.linkwell.app.ui.theme.BrandGradient
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.agent.AgentInviteResponse
import com.linkwell.core.agent.AgentMessage
import com.linkwell.core.agent.AgentSendState
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * One agent room: chat with the agent, plus the room's controls (extend, invite or
 * replace the agent, end). Long-polls the hub only while this screen is visible.
 */
@Composable
fun AgentRoomScreen(key: String, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val agents = container.agents
  val dao = container.db.agents()
  val room by remember(key) { dao.roomFlow(key).map { it?.toModel() } }.collectAsStateWithLifecycle(null)
  val messages by remember(key) { dao.messagesFlow(key).map { l -> l.map { it.toModel() } } }.collectAsStateWithLifecycle(emptyList())
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  val lifecycle = LocalLifecycleOwner.current
  val lw = LinkWellTheme.colors
  val listState = rememberLazyListState()
  val clipboard = LocalClipboard.current

  var draft by remember { mutableStateOf("") }
  var menu by remember { mutableStateOf(false) }
  var invite by remember { mutableStateOf<AgentInviteResponse?>(null) }
  var confirmEnd by remember { mutableStateOf(false) }
  var confirmReplace by remember { mutableStateOf(false) }
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

  // The invite made with "New agent room" is shown once.
  LaunchedEffect(key) {
    container.freshAgentInvite?.takeIf { it.first == key }?.let { invite = it.second; container.freshAgentInvite = null }
  }
  // Live while visible: long-poll (returns early on any change), back off on errors.
  LaunchedEffect(key) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (isActive) {
        val r = room
        if (r == null || r.ended) { delay(1_000); continue }
        try {
          agents.sync(key, waitSeconds = 25)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          delay(if (e is HubException.RateLimited) e.retryAfterSeconds * 1000 else 5_000)
        }
      }
    }
  }
  LaunchedEffect(Unit) { while (isActive) { delay(30_000); now = System.currentTimeMillis() } }
  LaunchedEffect(messages.size) {
    messages.lastOrNull()?.cursor?.let { agents.markRead(key, it) }
    if (messages.isNotEmpty()) listState.animateScrollToItem(0)
  }

  val r = room
  val ended = r?.ended == true
  val nowInstant = java.time.Instant.ofEpochMilli(now)
  val status = r?.let { agentStatus(it.status, it.peerJoined, it.peerName, it.expiresAt, nowInstant) }.orEmpty()
  val left = r?.let { secondsUntil(it.expiresAt, nowInstant) } ?: 0

  Scaffold(
    containerColor = lw.chatBackground,
    snackbarHost = { SnackbarHost(snackbar) },
    topBar = {
      Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        Row(Modifier.statusBarsPadding().fillMaxWidth().height(64.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = back) { Icon(LwIcons.ArrowBack, "Back") }
          Avatar(r?.title.orEmpty(), 40.dp, icon = LwIcons.Agent)
          Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f)) {
            Text(r?.title.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, style = MaterialTheme.typography.labelMedium, color = if (ended) lw.danger else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          if (r != null && r.extendable && !ended) {
            IconButton(onClick = { runner.run(onDone = { snackbar.showSnackbar("Extended: the room now ends 24 hours from now") }) { agents.extend(key) } }) {
              Icon(LwIcons.Timer, "Extend 24 hours")
            }
          }
          Box {
            IconButton(onClick = { menu = true }) { Icon(LwIcons.More, "More") }
            DropdownMenu(menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(16.dp)) {
              if (!ended) {
                if (r?.peerJoined != true) DropdownMenuItem(
                  text = { Text("Invite the agent") }, leadingIcon = { Icon(LwIcons.Share, null, Modifier.size(20.dp)) },
                  onClick = { menu = false; runner.run { invite = agents.newAgentLink(key, replace = false) } },
                ) else DropdownMenuItem(
                  text = { Text("Replace the agent") }, leadingIcon = { Icon(LwIcons.Agent, null, Modifier.size(20.dp)) },
                  onClick = { menu = false; confirmReplace = true },
                )
                if (r?.extendable == true) DropdownMenuItem(
                  text = { Text("Extend 24 hours") }, leadingIcon = { Icon(LwIcons.Timer, null, Modifier.size(20.dp)) },
                  onClick = { menu = false; runner.run(onDone = { snackbar.showSnackbar("Extended") }) { agents.extend(key) } },
                )
              }
              DropdownMenuItem(
                text = { Text("Copy conversation") }, leadingIcon = { Icon(LwIcons.Copy, null, Modifier.size(20.dp)) },
                onClick = {
                  menu = false
                  val who = r?.peerName ?: "Agent"
                  val text = messages.joinToString("\n\n") { (if (it.mine) "You" else who) + ": " + it.text }
                  scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Conversation", text))) }
                },
              )
              if (!ended) DropdownMenuItem(
                text = { Text("End room", color = lw.danger) }, leadingIcon = { Icon(LwIcons.Logout, null, Modifier.size(20.dp), tint = lw.danger) },
                onClick = { menu = false; confirmEnd = true },
              ) else DropdownMenuItem(
                text = { Text("Remove from this phone", color = lw.danger) }, leadingIcon = { Icon(LwIcons.Delete, null, Modifier.size(20.dp), tint = lw.danger) },
                onClick = { menu = false; AppScope.launch { agents.forget(key) }; back() },
              )
            }
          }
        }
      }
    },
  ) { pad ->
    Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).imePadding()) {
      // State banners: waiting for the agent, ending soon, ended.
      when {
        r == null -> Unit
        ended -> Banner(
          if (r.status == com.linkwell.core.agent.AgentRoom.ENDED) "This room ended, or your seat moved to another phone. The messages stay here."
          else "This room has ended. The messages stay on this phone.",
          null, null,
        )
        !r.peerJoined -> Banner("Your agent hasn't joined yet. Send it the invite.", "Invite the agent") {
          runner.run { invite = agents.newAgentLink(key, replace = false) }
        }
        r.extendable && left < 3600 -> Banner("This room ends in ${timeLeft(left)}.", "Extend") {
          runner.run { agents.extend(key) }
        }
      }
      LazyColumn(
        state = listState, reverseLayout = true, modifier = Modifier.weight(1f).fillMaxWidth(),
        verticalArrangement = Arrangement.Bottom, contentPadding = PaddingValues(12.dp),
      ) {
        items(messages.asReversed(), key = { it.localId }) { m ->
          AgentBubble(m, onRetry = { runner.run { agents.retry(m.localId) } })
        }
      }
      Composer(
        enabled = !ended && r != null, draft = draft, onDraft = { draft = it },
        maxChars = ((r?.maxMessageBytes ?: 262144) / 4).coerceAtMost(20000),
      ) {
        val text = draft.trim()
        draft = ""
        AppScope.launch {
          runCatching { agents.send(key, text) }.onFailure { e -> scope.launch { snackbar.showSnackbar(friendlyError(e)) } }
        }
      }
    }
  }

  invite?.let { AgentInviteSheet(it) { invite = null } }
  if (confirmReplace) {
    AlertDialog(
      onDismissRequest = { confirmReplace = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Replace the agent?") },
      text = { Text("The agent in this room is cut off at once. You get a new invite for another agent (or the same one, fresh).") },
      confirmButton = { TextButton(onClick = { confirmReplace = false; runner.run { invite = agents.newAgentLink(key, replace = true) } }) { Text("Replace", color = lw.danger) } },
      dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text("Cancel") } },
    )
  }
  if (confirmEnd) {
    AlertDialog(
      onDismissRequest = { confirmEnd = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("End this room?") },
      text = { Text("Nobody can send messages anymore and the server deletes the room. Your copy of the messages stays on this phone.") },
      confirmButton = { TextButton(onClick = { confirmEnd = false; runner.run { agents.close(key) } }) { Text("End room", color = lw.danger) } },
      dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Cancel") } },
    )
  }
}

@Composable
private fun Banner(text: String, action: String?, onAction: (() -> Unit)?) {
  Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
      if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
  }
}

/** A message bubble. Agent text is plain text (often markdown); links are tappable; long-press copies. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AgentBubble(m: AgentMessage, onRetry: () -> Unit) {
  val lw = LinkWellTheme.colors
  val colors = MaterialTheme.colorScheme
  val clipboard = LocalClipboard.current
  val haptics = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  val shape = if (m.mine) RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 4.dp)
  Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
    Column(horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start, modifier = Modifier.widthIn(max = 320.dp)) {
      Column(
        Modifier.then(if (m.mine) Modifier.background(BrandGradient, shape) else Modifier.background(lw.bubbleTheirs, shape))
          .combinedClickable(
            onClick = { if (m.state == AgentSendState.FAILED) onRetry() },
            onLongClick = {
              haptics.performHapticFeedback(HapticFeedbackType.LongPress)
              scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("message", m.text))) }
            },
          )
          .padding(start = 14.dp, end = 12.dp, top = 9.dp, bottom = 7.dp),
      ) {
        val fg = if (m.mine) lw.onBubbleMine else lw.onBubbleTheirs
        Text(
          richText(m.text, null, if (m.mine) Color.White else colors.primary, colors.primaryContainer),
          style = MaterialTheme.typography.bodyLarge, color = fg,
        )
        Row(Modifier.align(Alignment.End).padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
          val meta = if (m.mine) lw.metaMine else colors.onSurfaceVariant
          Text(clockTime(m.sentAt), style = MaterialTheme.typography.labelSmall, color = meta)
          if (m.mine) {
            Spacer(Modifier.width(4.dp))
            when (m.state) {
              AgentSendState.SENDING -> Icon(LwIcons.Schedule, "Sending", Modifier.size(14.dp), tint = meta)
              AgentSendState.FAILED -> Icon(LwIcons.Error, "Not sent", Modifier.size(15.dp), tint = Color(0xFFFFD1D3))
              AgentSendState.SENT -> Icon(LwIcons.Check, "Sent", Modifier.size(15.dp), tint = meta)
            }
          }
        }
      }
      if (m.state == AgentSendState.FAILED) {
        Text("Not sent · tap to retry", style = MaterialTheme.typography.labelSmall, color = colors.error, modifier = Modifier.padding(top = 3.dp, end = 4.dp))
      }
    }
  }
}

@Composable
private fun Composer(enabled: Boolean, draft: String, onDraft: (String) -> Unit, maxChars: Int, onSend: () -> Unit) {
  val colors = MaterialTheme.colorScheme
  Surface(color = colors.surface, shadowElevation = 6.dp) {
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
      Box(
        Modifier.weight(1f).heightIn(min = 48.dp).background(colors.surfaceVariant, RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 13.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        if (draft.isEmpty()) Text(if (enabled) "Message the agent" else "This room has ended", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
        BasicTextField(
          draft, { onDraft(it.take(maxChars)) }, enabled = enabled, maxLines = 6,
          textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
          keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
          modifier = Modifier.fillMaxWidth(),
        )
      }
      Spacer(Modifier.width(8.dp))
      val ready = enabled && draft.isNotBlank()
      IconButton(
        onClick = onSend, enabled = ready,
        modifier = Modifier.size(48.dp).then(if (ready) Modifier.background(BrandGradient, CircleShape) else Modifier.background(colors.surfaceVariant, CircleShape)),
      ) { Icon(LwIcons.Send, "Send", Modifier.size(22.dp), tint = if (ready) Color.White else colors.onSurfaceVariant) }
    }
  }
}
