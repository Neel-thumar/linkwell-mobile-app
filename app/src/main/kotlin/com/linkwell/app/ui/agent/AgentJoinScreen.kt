package com.linkwell.app.ui.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.linkwell.app.app
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwTextField
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.core.agent.AgentLink
import com.linkwell.core.agent.AgentPreview
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shows what a phone link leads to (without using it), then joins with an optional name. */
@Composable
fun AgentJoinScreen(hub: String, secret: String, back: () -> Unit, joined: (String) -> Unit) {
  val container = LocalContext.current.app.container
  val link = remember(hub, secret) { AgentLink(hub, secret) }
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  var preview by remember { mutableStateOf<AgentPreview?>(null) }
  var error by remember { mutableStateOf<String?>(null) }
  var name by remember { mutableStateOf(container.session.value?.identity?.username.orEmpty()) }
  LaunchedEffect(link) {
    runCatching { withContext(Dispatchers.IO) { container.agents.preview(link) } }
      .onSuccess { preview = it }
      .onFailure { error = if (it is HubException.NotFound) "This link was already used or has expired. Ask for a new one." else friendlyError(it) }
  }

  Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
    Column(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding()).imePadding()) {
      ScreenHeader("Join agent room", back)
      val p = preview
      when {
        error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState("Can't open this room", error!!) }
        p == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else -> Column(
          Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          val agent = p.room.slots.firstOrNull { it.slot == p.peer }
          val title = p.room.purpose ?: agent?.name ?: "Agent room"
          Avatar(title, 88.dp, icon = LwIcons.Agent)
          Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
          Text(
            listOfNotNull(
              if (agent?.claimed == true) "With ${agent.name ?: "an agent"}" else "The agent hasn't joined yet",
              "On " + hub.removePrefix("https://").removePrefix("http://"),
              "Ends in " + timeLeft(p.room.expiresInSeconds) + if (p.room.extendable) " (you can extend it)" else "",
            ).joinToString("\n"),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
          )
          Text(
            "You'll chat with the agent and control the room: extend it, invite or replace the agent, or end it. Messages are not end-to-end encrypted: the server can read them.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium).padding(14.dp),
          )
          Spacer(Modifier.height(4.dp))
          LwTextField(name, { name = it.take(60) }, "Your name for the agent (optional)", LwIcons.Person)
          GradientButton("Join", {
            runner.run {
              val key = try {
                container.agents.join(link, name.ifBlank { null })
              } catch (e: HubException.NotFound) {
                throw IllegalStateException("This link was already used or has expired. Ask for a new one.")
              }
              runCatching { container.agents.sync(key) }
              withContext(Dispatchers.Main) { joined(key) }
            }
          }, Modifier.fillMaxWidth(), loading = runner.busy, enabled = p.room.status == "waiting" || p.room.status == "open", icon = LwIcons.Agent)
        }
      }
    }
  }
}
