package com.linkwell.app.ui.agent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.AppContainer
import com.linkwell.app.app
import com.linkwell.app.ui.common.WorkModel
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwField
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.NoticeKind
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.components.WorkingPane
import com.linkwell.app.ui.qr.USED_CODE
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.agent.AgentLink
import com.linkwell.core.agent.AgentPreview
import com.linkwell.core.hub.HubException

/** Keeps the page through a turn of the phone: the link works once, so a join under way must not be asked again. */
internal class AgentJoinForm(name: String) : WorkModel() {
  var preview by mutableStateOf<AgentPreview?>(null)
  /** The page cannot go on; [tryAgain] when it may work later. */
  var stop by mutableStateOf<String?>(null)
  var tryAgain by mutableStateOf(false)
  var problem by mutableStateOf<String?>(null)
  var name by mutableStateOf(name)
  var joined by mutableStateOf<String?>(null)
    private set

  private fun failed(e: Throwable, whilePreviewing: Boolean) {
    // 400: the text looks like a link but is not one the hub knows.
    if (e is HubException.NotFound || e is HubException.BadRequest) { stop = USED_CODE; tryAgain = false }
    else if (whilePreviewing) { stop = friendlyError(e); tryAgain = true }
    else problem = friendlyError(e)
  }

  /** Looks at the link without using it up. */
  fun look(container: AppContainer, link: AgentLink) {
    if (preview != null || busy) return
    stop = null
    work(failed = { failed(it, whilePreviewing = true) }) {
      val p = container.agents.preview(link)
      preview = p
      if (isOver(p.room.status)) { stop = "This AI chat has ended."; tryAgain = false }
    }
  }

  fun join(container: AppContainer, link: AgentLink) {
    if (busy) return
    problem = null
    val made = arrayOfNulls<String>(1)
    work(failed = { failed(it, whilePreviewing = false) }, done = { joined = made[0] }) {
      made[0] = container.agents.join(link, name.trim().ifBlank { null }).also { key -> runCatching { container.agents.sync(key) } }
    }
  }
}

/** Shows what a phone link leads to (without using it), then joins with an optional name. */
@Composable
fun AgentJoinScreen(link: AgentLink, back: () -> Unit, joined: (String) -> Unit) {
  val container = LocalContext.current.app.container
  // One form per link: another one may be tapped while this page is open.
  val form = viewModel(key = "join" + link.hashCode()) { AgentJoinForm(container.session.value?.identity?.username.orEmpty()) }
  LaunchedEffect(form) { if (form.stop == null) form.look(container, link) }
  form.joined?.let { key -> LaunchedEffect(key) { joined(key) } }
  AgentJoinContent(form, link.hub.takeIf { it != container.agentHub() }?.substringAfter("://"), back, { form.look(container, link) }) { form.join(container, link) }
}

@Composable
internal fun AgentJoinContent(form: AgentJoinForm, otherServer: String?, back: () -> Unit, tryAgain: () -> Unit, join: () -> Unit) {
  val c = LinkWellTheme.colors
  val p = form.preview
  val stop = form.stop
  if (stop != null) LwScreen(title = "", back = back, closes = true, bottom = {
    if (form.tryAgain) LwButton("Try again", tryAgain, Modifier.fillMaxWidth()) else LwButton("Close", back, Modifier.fillMaxWidth(), ButtonKind.Secondary)
  }) { PageIntro("You can't join now", stop) }
  else if (p == null) LwScreen(title = "", back = back, closes = true) { WorkingPane("Looking at the code") }
  else LwScreen(title = "", back = back, closes = true, bottom = {
    SlowNote(form.busy)
    LwButton("Join", join, Modifier.fillMaxWidth(), busy = form.busy)
  }) {
    val agent = p.room.slots.firstOrNull { it.slot == p.peer }
    val title = aiChatTitle(p.room.purpose, agent?.name)
    Avatar(title, Sizes.avatarHero, modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.m), kind = AvatarKind.Agent)
    PageIntro("Join this AI chat?")
    Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
      if (title != "AI chat") Text(title, style = MaterialTheme.typography.titleLarge, color = c.ink)
      val lines = listOfNotNull(
        if (agent?.claimed == true) "Your AI agent ${agent.name?.let { "$it " }.orEmpty()}is already here." else "Your AI agent hasn't joined yet.",
        endsWords(p.room.expiresAt) + ".",
        otherServer?.let { "It runs at $it." },
      )
      Text(lines.joinToString("\n"), style = MaterialTheme.typography.bodyLarge, color = c.inkSoft)
      LwField(
        form.name, { form.name = it }, "Your name (optional)", Modifier.padding(top = Space.l), help = "The AI agent sees it.", enabled = !form.busy,
        maxLength = 60, capitalization = KeyboardCapitalization.Words,
      )
    }
    form.problem?.let { Notice(it, Modifier.padding(top = Space.s), kind = NoticeKind.Danger, icon = LwIcons.Error) }
    Notice("$SERVER_READS.", Modifier.padding(top = Space.s))
  }
}
