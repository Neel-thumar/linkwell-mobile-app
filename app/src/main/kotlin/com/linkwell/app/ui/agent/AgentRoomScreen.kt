package com.linkwell.app.ui.agent

import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.linkwell.app.app
import com.linkwell.app.data.db.AgentMessageEntity
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.MarkdownText
import com.linkwell.app.ui.common.clockTime
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.Bubble
import com.linkwell.app.ui.components.BubbleMeta
import com.linkwell.app.ui.components.BubbleNote
import com.linkwell.app.ui.components.BubbleText
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ChatNote
import com.linkwell.app.ui.components.ChatTopBar
import com.linkwell.app.ui.components.ComposerArea
import com.linkwell.app.ui.components.ComposerButton
import com.linkwell.app.ui.components.ComposerField
import com.linkwell.app.ui.components.ComposerPanel
import com.linkwell.app.ui.components.ConfirmDialog
import com.linkwell.app.ui.components.JumpToLatest
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIconButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwMenu
import com.linkwell.app.ui.components.LwMenuItem
import com.linkwell.app.ui.components.LwSheet
import com.linkwell.app.ui.components.LwSnackbarHost
import com.linkwell.app.ui.components.MessageStatus
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.bubbleGap
import com.linkwell.app.ui.components.richText
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.app.ui.theme.isLargeText
import com.linkwell.core.agent.AgentInviteResponse
import com.linkwell.core.agent.AgentMessage
import com.linkwell.core.agent.AgentRoom
import com.linkwell.core.agent.AgentSendState
import com.linkwell.core.hub.HubException
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One AI chat: messages, plus its controls (keep longer, invite or change the AI agent, end, remove). That the server can read it and
 * when it ends stay in sight. Waits for new messages at the hub only while this screen is visible. Spec 4.12.
 */
@Composable
fun AgentRoomScreen(key: String, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val agents = container.agents
  val drafts = container.agentDrafts
  val dao = container.db.agents()
  val room by remember(key) { dao.roomFlow(key).map { it?.toModel() } }.collectAsStateWithLifecycle(null)
  val messages by remember(key) { val same = SameMessages(); dao.messagesFlow(key).map(same::of).flowOn(Dispatchers.Default) }.collectAsStateWithLifecycle(null)
  val enterSends by container.prefs.enterSends.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  val lifecycle = LocalLifecycleOwner.current
  val copy = rememberCopy()
  val now = rememberNow()

  // Kept in the container (memory only) until the AI agent is here, so leaving to paste it and coming back shows it again.
  var invite by remember(key) { mutableStateOf(container.freshAgentInvite?.takeIf { it.first == key }?.second) }
  var copied by remember(key) { mutableStateOf(false) }
  var inviting by remember { mutableStateOf(false) }
  var ask by remember { mutableStateOf<Ask?>(null) }

  fun makeInvite(replace: Boolean) = runner.run(tag = "invite") {
    val made: AgentInviteResponse = agents.newAgentLink(key, replace)
    withContext(Dispatchers.Main) { container.freshAgentInvite = key to made; invite = made; copied = false }
  }

  fun keepLonger() = runner.run(tag = "keep", onDone = { snackbar.showSnackbar("This AI chat now stays for one more day from now.") }) { agents.extend(key) }

  val joined = room?.peerJoined == true
  LaunchedEffect(joined) {
    if (joined) { invite = null; inviting = false; if (container.freshAgentInvite?.first == key) container.freshAgentInvite = null }
  }
  // Cut off by a kill of the app: they say "Not sent" and can be tried again.
  LaunchedEffect(key) { runCatching { agents.recover(key) } }
  // Live while visible: waits at the hub (returns early on any change), backs off on errors.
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
          delay(if (e is HubException.RateLimited) e.retryAfterSeconds.coerceIn(1, 300) * 1000 else 5_000)
        }
      }
    }
  }
  LaunchedEffect(messages?.size) { messages?.mapNotNull { it.cursor }?.maxOrNull()?.let { agents.markRead(key, it) } }

  val steps: @Composable (Modifier) -> Unit = { modifier ->
    // An invitation that ran out is as good as none.
    val live = invite?.takeIf { secondsUntil(it.expiresAt, now) > 0 }?.let { Invitation(it.message, it.expiresAt) }
    InviteSteps(
      live, runner.isBusy("invite"), { makeInvite(false) }, modifier, copied && live != null,
      copy = { live?.let { copy("Invitation", it.message); copied = true } }, share = { live?.let { shareInvitation(context, it) } },
    )
  }

  AgentRoomContent(
    room, messages, now, snackbar, draft = drafts[key], enterSends = enterSends, back = back, onDraft = { drafts[key] = it },
    send = {
      val text = drafts[key].trim()
      drafts[key] = ""
      // A message that was not sent stays in the chat and says so. Refused before that (the chat just ended): give the text back.
      AppScope.launch {
        try { agents.send(key, text) } catch (_: IllegalArgumentException) { withContext(Dispatchers.Main) { drafts[key] = text } } catch (_: Exception) {}
      }
    },
    retry = { m -> AppScope.launch { runCatching { agents.retry(m.localId) }.onFailure { e -> scope.launch { snackbar.showSnackbar(friendlyError(e)) } } } },
    copyMessage = { m -> copy("Message", m.text); scope.launch { snackbar.showSnackbar("Message copied") } },
    keeping = runner.isBusy("keep"), working = runner.busy,
    keepLonger = ::keepLonger,
    menu = { close ->
      val r = room
      if (r != null && !r.ended) {
        // At large text the strip under the title has no room for its button.
        if (r.extendable && isLargeText) LwMenuItem("Keep longer", LwIcons.Timer) { close(); keepLonger() }
        if (r.peerJoined) LwMenuItem("Invite another AI agent", LwIcons.Agent) { close(); ask = Ask.Replace }
        else LwMenuItem("Invite your AI agent", LwIcons.Agent) { close(); inviting = true }
      }
      if (!messages.isNullOrEmpty()) LwMenuItem("Copy all messages", LwIcons.Copy) {
        close()
        copy("Conversation", messages.orEmpty().joinToString("\n\n") { (if (it.mine) "You" else r?.peerName ?: "AI agent") + ": " + it.text })
        scope.launch { snackbar.showSnackbar("All messages copied") }
      }
      if (r != null && !r.ended) LwMenuItem("End AI chat", LwIcons.Stop, danger = true) { close(); ask = Ask.End }
      LwMenuItem("Remove from this phone", LwIcons.Delete, danger = true) { close(); ask = Ask.Remove }
    },
    showInvitation = { inviting = true },
    inviteSteps = steps,
  )

  if (inviting) LwSheet({ inviting = false }, "Invite your AI agent") { steps(Modifier) }
  val r = room ?: return
  when (ask) {
    null -> Unit
    Ask.Replace -> ConfirmDialog(
      "Invite another AI agent?", "${r.peerName ?: "The AI agent"} is cut off and can't read or write here anymore. You get a new invitation.",
      "Invite another", { ask = null },
    ) { inviting = true; makeInvite(true) }
    Ask.End -> ConfirmDialog(
      "End this AI chat?", "Nobody can write here again, and the server deletes it. Your copy of the messages stays on this phone.", "End AI chat", { ask = null },
    ) { runner.run(tag = "end") { agents.close(key) } }
    Ask.Remove -> RemoveAiChatDialog(aiChatTitle(r.purpose, r.peerName), r.ended, { ask = null }) { removeAiChat(container, key); back() }
  }
}

private enum class Ask { Replace, End, Remove }

/** Unchanged messages stay the same objects, so their bubbles are not drawn again. */
private class SameMessages {
  private var last = emptyMap<String, AgentMessage>()
  fun of(rows: List<AgentMessageEntity>): List<AgentMessage> =
    rows.map { e -> e.toModel().let { m -> last[m.localId]?.takeIf { it == m } ?: m } }.also { l -> last = l.associateBy { it.localId } }
}

@Composable
internal fun AgentRoomContent(
  room: AgentRoom?, messages: List<AgentMessage>?, now: Instant, snackbar: SnackbarHostState?, draft: String, enterSends: Boolean, back: () -> Unit,
  onDraft: (String) -> Unit, send: () -> Unit, retry: (AgentMessage) -> Unit, copyMessage: (AgentMessage) -> Unit,
  keeping: Boolean, working: Boolean, keepLonger: () -> Unit, menu: @Composable (close: () -> Unit) -> Unit, showInvitation: () -> Unit,
  inviteSteps: @Composable (Modifier) -> Unit,
) {
  val c = LinkWellTheme.colors
  val title = room?.let { aiChatTitle(it.purpose, it.peerName) }.orEmpty()
  Box(Modifier.fillMaxSize().background(c.chatBackground).imePadding()) {
    Column(Modifier.fillMaxSize()) {
      ChatTopBar(
        title, room?.let { when { it.ended -> "Ended"; !it.peerJoined -> "Waiting for your AI agent"; it.purpose.isNullOrBlank() || it.peerName.isNullOrBlank() -> "AI agent"; else -> "With ${it.peerName}" } },
        back, onTitle = null, avatar = { Avatar(title, Sizes.avatarSmall, kind = AvatarKind.Agent) },
      ) {
        var open by remember { mutableStateOf(false) }
        Box {
          LwIconButton(LwIcons.More, "More", { open = true })
          LwMenu(open, { open = false }) { menu { open = false } }
        }
      }
      if (room == null) return@Column
      FactsLine(room, now, keeping, working, keepLonger)
      val waiting = !room.ended && !room.peerJoined
      if (waiting && messages?.isEmpty() == true) {
        Column(Modifier.weight(1f).fillMaxWidth().background(c.paper).verticalScroll(rememberScrollState()).padding(bottom = Space.l)) {
          PageIntro("Invite your AI agent")
          inviteSteps(Modifier.padding(top = Space.s))
        }
      } else {
        if (waiting && messages != null) Column(Modifier.background(c.paper)) { Notice("Waiting for your AI agent to join.", icon = LwIcons.Agent, action = "Show the invitation", onAction = showInvitation) }
        Messages(messages.orEmpty(), Modifier.weight(1f), empty = messages != null, over = room.ended, retry, copyMessage)
      }
      if (room.ended) ComposerPanel("This AI chat has ended.")
      else ComposerArea {
        // Four bytes a letter at most; the hub counts bytes.
        ComposerField(draft, onDraft, placeholder = "Message", maxLength = (room.maxMessageBytes / 4).coerceAtMost(20_000), enterSends = enterSends, onSend = send)
        ComposerButton(LwIcons.Send, "Send", { if (draft.isNotBlank()) send() }, primary = draft.isNotBlank(), enabled = draft.isNotBlank())
      }
    }
    snackbar?.let { LwSnackbarHost(it, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 68.dp)) }
  }
}

/** Always in sight: who else can read this, and when it ends. */
@Composable
private fun FactsLine(room: AgentRoom, now: Instant, keeping: Boolean, working: Boolean, keepLonger: () -> Unit) {
  val c = LinkWellTheme.colors
  val ends = endsWords(room.expiresAt, now)
  val button = !room.ended && room.extendable
  Column(Modifier.background(c.paper)) {
    // At large text two lines at most, or half of the screen would be gone; Keep longer is in the menu then.
    if (isLargeText) Text(
      if (room.ended) "Not private" else "Not private · $ends", style = MaterialTheme.typography.bodySmall, color = c.inkSoft,
      modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.xs).semantics { contentDescription = "$SERVER_READS. ${if (room.ended) "" else ends}" },
    ) else {
      Text("$SERVER_READS.", style = MaterialTheme.typography.bodyMedium, color = c.inkSoft, modifier = Modifier.padding(horizontal = Space.gutter).padding(top = Space.s, bottom = if (room.ended) Space.s else 0.dp))
      if (!room.ended) Row(
        Modifier.fillMaxWidth().padding(start = Space.gutter, end = if (button) Space.s else Space.gutter, bottom = if (button) 0.dp else Space.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
      ) {
        Text(ends, style = MaterialTheme.typography.bodyMedium, color = c.inkSoft, modifier = Modifier.weight(1f))
        if (button) LwButton("Keep longer", keepLonger, kind = ButtonKind.Text, busy = keeping, enabled = !working)
      }
    }
    HorizontalDivider(color = c.line)
  }
}

@Composable
private fun Messages(messages: List<AgentMessage>, modifier: Modifier, empty: Boolean, over: Boolean, retry: (AgentMessage) -> Unit, copy: (AgentMessage) -> Unit) {
  val list = rememberLazyListState()
  val scope = rememberCoroutineScope()
  val newestFirst = remember(messages) { messages.asReversed() }
  val still = Motion.reduced
  // Follow new messages, but never pull someone down who is reading further up.
  LaunchedEffect(newestFirst.firstOrNull()?.localId) {
    val newest = newestFirst.firstOrNull() ?: return@LaunchedEffect
    if (newest.mine || list.firstVisibleItemIndex <= 2) { if (still) list.scrollToItem(0) else list.animateScrollToItem(0) }
  }
  val up by remember { derivedStateOf { list.firstVisibleItemIndex > 4 } }
  Box(modifier.fillMaxWidth()) {
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(horizontal = Space.m, vertical = Space.s), reverseLayout = true, verticalArrangement = Arrangement.Bottom) {
      itemsIndexed(newestFirst, key = { _, m -> m.localId }, contentType = { _, _ -> "message" }) { i, m ->
        AiBubble(m, first = newestFirst.getOrNull(i + 1)?.mine != m.mine, last = newestFirst.getOrNull(i - 1)?.mine != m.mine, canRetry = !over, retry, copy)
      }
      if (messages.isEmpty() && empty) item(key = "none") { ChatNote(if (over) "No messages" else "Your AI agent is here. Say what you need.") }
    }
    JumpToLatest(up, 0, { scope.launch { if (still) list.scrollToItem(0) else list.animateScrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(Space.m))
  }
}

/** AI agents often write markdown: their longer answers are laid out, my own words stay as I wrote them. A long press copies the message as it was sent. */
@Composable
private fun AiBubble(m: AgentMessage, first: Boolean, last: Boolean, canRetry: Boolean, retry: (AgentMessage) -> Unit, copy: (AgentMessage) -> Unit) {
  val c = LinkWellTheme.colors
  val failed = m.state == AgentSendState.FAILED
  val again = if (failed && canRetry) ({ retry(m) }) else null
  val laidOut = !m.mine && remember(m.text) { '\n' in m.text.trim() || "**" in m.text || '`' in m.text || "](" in m.text }
  val meta: @Composable () -> Unit = {
    BubbleMeta(
      remember(m.sentAt) { clockTime(m.sentAt) }, m.mine,
      status = if (!m.mine) null else when (m.state) { AgentSendState.SENDING -> MessageStatus.Sending; AgentSendState.SENT -> MessageStatus.Sent; AgentSendState.FAILED -> MessageStatus.Failed },
    )
  }
  Column(Modifier.fillMaxWidth().padding(top = bubbleGap(first)), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
    Bubble(m.mine, first = first, last = last, onClick = again, onLongClick = { copy(m) }, clickLabel = "Try again".takeIf { again != null }, longClickLabel = "Copy message") {
      if (laidOut) {
        MarkdownText(m.text, ink = c.onTheirs, soft = c.onTheirsSoft, inset = c.theirsInset)
        Box(Modifier.align(Alignment.End)) { meta() }
      } else BubbleText(remember(m.text, c) { richText(m.text, null, if (m.mine) c.onMine else c.accent, if (m.mine) c.mineInset else c.accentSoft) }, m.mine, meta = meta)
    }
    if (failed) BubbleNote(
      if (canRetry) "Not sent. Tap to try again" else "Not sent", danger = true,
      modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.then(if (again != null) Modifier.clickable(onClick = again) else Modifier),
    )
  }
}
