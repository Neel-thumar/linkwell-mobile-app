package com.linkwell.app.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.linkwell.app.BuildConfig
import com.linkwell.app.app
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LinkWellMark
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwTextField
import com.linkwell.app.ui.components.TonalButton
import com.linkwell.app.ui.qr.scanQr
import com.linkwell.app.ui.theme.HeroGradient
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.launch

/** First screen: sign in, sign up with an invite link, or become a device by scanning a QR. */
@Composable
fun SignInScreen(open: (androidx.navigation3.runtime.NavKey) -> Unit, @Suppress("UNUSED_PARAMETER") back: () -> Unit) {
  val onAgentRooms = { open(com.linkwell.app.AgentRoomsKey) }
  val context = LocalContext.current
  val container = context.app.container
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()

  var server by rememberSaveable { mutableStateOf(BuildConfig.DEFAULT_HUB_URL) }
  var username by rememberSaveable { mutableStateOf("") }
  var password by rememberSaveable { mutableStateOf("") }
  var invite by rememberSaveable { mutableStateOf("") }
  var signUp by rememberSaveable { mutableStateOf(false) }
  var editServer by rememberSaveable { mutableStateOf(false) }

  val canSubmit = username.isNotBlank() && password.isNotBlank() && (!signUp || invite.isNotBlank())
  fun submit() {
    if (!canSubmit) return
    runner.run {
      if (signUp) container.signUp(server, inviteToken(invite), username, password)
      else container.signIn(server, username, password)
    }
  }

  Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
    Column(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding()).imePadding().verticalScroll(rememberScrollState())) {
      // Hero
      Box(Modifier.fillMaxWidth().background(HeroGradient)) {
        Column(Modifier.statusBarsPadding().padding(start = 28.dp, end = 28.dp, top = 36.dp, bottom = 64.dp)) {
          LinkWellMark(64.dp)
          Spacer(Modifier.height(24.dp))
          Text("LinkWell", style = MaterialTheme.typography.displaySmall, color = Color.White)
          Spacer(Modifier.height(6.dp))
          Text(
            "Private chats, linked by a scan.\nEnd-to-end encrypted.",
            style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.85f),
          )
        }
      }
      // Card
      Surface(
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth().offset(y = (-32).dp),
      ) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 28.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
          Segmented(listOf("Sign in", "Join with invite"), if (signUp) 1 else 0) { signUp = it == 1 }
          Spacer(Modifier.height(2.dp))
          AnimatedVisibility(signUp) {
            LwTextField(invite, { invite = it }, "Invite link", LwIcons.Link, keyboardType = KeyboardType.Uri)
          }
          LwTextField(username, { username = it.trim() }, "Username", LwIcons.Person, Modifier.testTag("username"), keyboardType = KeyboardType.Ascii)
          LwTextField(
            password, { password = it }, "Password", LwIcons.Key, Modifier.testTag("password"),
            password = true, imeAction = ImeAction.Done, onDone = ::submit,
          )
          Spacer(Modifier.height(4.dp))
          GradientButton(
            if (signUp) "Create account" else "Sign in", ::submit,
            enabled = canSubmit, loading = runner.busy, modifier = Modifier.fillMaxWidth().testTag("signIn"),
          )
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
            HorizontalDivider(Modifier.weight(1f))
            Text("  or  ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.weight(1f))
          }
          TonalButton(
            "Scan from my other phone", icon = LwIcons.Scan, enabled = !runner.busy, modifier = Modifier.fillMaxWidth(),
            onClick = {
              scope.launch {
                val text = runCatching { scanQr(context) }.getOrElse { snackbar.showSnackbar(friendlyError(it)); null } ?: return@launch
                val agentLink = com.linkwell.core.agent.AgentLinks.parse(text)
                if (agentLink != null) { container.pendingAgentLink.value = agentLink; return@launch }
                when (val link = QrLink.parse(text)) {
                  is QrLink.Pair -> runner.run { container.pair(link, server) }
                  is QrLink.Join -> container.pendingChatCode.value = link
                  null -> snackbar.showSnackbar("That QR code isn't from LinkWell.")
                }
              }
            },
          )
          Text(
            "On your other phone: Settings › Add a device.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
          )
          androidx.compose.material3.TextButton(onClick = onAgentRooms, modifier = Modifier.fillMaxWidth()) {
            Icon(LwIcons.Agent, null, Modifier.size(18.dp))
            Text("  Talk to an AI agent · no account needed")
          }
          Spacer(Modifier.height(8.dp))
          if (editServer) {
            LwTextField(server, { server = it.trim() }, "Server", LwIcons.Link, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, onDone = { editServer = false })
          } else {
            Row(
              Modifier.fillMaxWidth().clip(CircleShape).clickable { editServer = true }.padding(8.dp).navigationBarsPadding(),
              horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(LwIcons.Shield, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
              Text(
                "  " + server.removePrefix("https://").removePrefix("http://"),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }
}

/** Two-option pill switch. */
@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
  Row(
    Modifier.fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp),
  ) {
    options.forEachIndexed { i, label ->
      val on = i == selected
      Box(
        Modifier.weight(1f).clip(CircleShape)
          .background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent)
          .clickable { onSelect(i) }.padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          label, style = MaterialTheme.typography.labelLarge,
          color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

/** Accepts a full signup link (https://host/signup#TOKEN) or just the token. */
private fun inviteToken(input: String): String = input.trim().substringAfter("#")
