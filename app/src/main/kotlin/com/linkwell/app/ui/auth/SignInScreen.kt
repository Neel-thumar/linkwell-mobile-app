package com.linkwell.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.linkwell.app.BuildConfig
import com.linkwell.app.app
import com.linkwell.app.ui.common.friendlyError
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.qr.scanQr
import com.linkwell.core.links.QrLink
import kotlinx.coroutines.launch

/** First screen: sign in, sign up with an invite link, or become a device by scanning a QR. */
@Composable
fun SignInScreen() {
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
  var showServer by rememberSaveable { mutableStateOf(false) }

  Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad ->
    Column(
      Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Spacer(Modifier.height(32.dp))
      Text("LinkWell", style = MaterialTheme.typography.displaySmall)
      Text(
        if (signUp) "Create your account with the invite link you were given." else "Sign in to chat.",
        style = MaterialTheme.typography.bodyLarge,
      )
      if (signUp) {
        OutlinedTextField(invite, { invite = it }, label = { Text("Invite link") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
      OutlinedTextField(
        username, { username = it }, label = { Text("Username") }, singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("username"),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
      )
      OutlinedTextField(
        password, { password = it }, label = { Text("Password") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth().testTag("password"),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
      )
      if (showServer) {
        OutlinedTextField(server, { server = it }, label = { Text("Server") }, singleLine = true, modifier = Modifier.fillMaxWidth())
      }
      Button(
        onClick = {
          runner.run {
            if (signUp) container.signUp(server, inviteToken(invite), username, password)
            else container.signIn(server, username, password)
          }
        },
        enabled = !runner.busy && username.isNotBlank() && password.isNotBlank() && (!signUp || invite.isNotBlank()),
        modifier = Modifier.fillMaxWidth().testTag("signIn"),
      ) {
        if (runner.busy) CircularProgressIndicator(Modifier.height(20.dp)) else Text(if (signUp) "Create account" else "Sign in")
      }
      TextButton(onClick = { signUp = !signUp }, modifier = Modifier.fillMaxWidth()) {
        Text(if (signUp) "I already have an account" else "I have an invite link")
      }
      HorizontalDivider()
      Text("Already signed in on another phone?", style = MaterialTheme.typography.titleSmall)
      Text("On that phone open Settings › Add a device, then scan its QR here.", style = MaterialTheme.typography.bodyMedium)
      OutlinedButton(
        onClick = {
          scope.launch {
            val text = runCatching { scanQr(context) }.getOrElse { snackbar.showSnackbar(friendlyError(it)); null } ?: return@launch
            when (val link = QrLink.parse(text)) {
              is QrLink.Pair -> runner.run { container.pair(link, server) }
              is QrLink.Join -> snackbar.showSnackbar("That's a chat invite. Sign in first, then scan it from the + button.")
              null -> snackbar.showSnackbar("That QR code isn't from LinkWell.")
            }
          }
        },
        enabled = !runner.busy,
        modifier = Modifier.fillMaxWidth(),
      ) { Text("Scan QR from my other phone") }
      TextButton(onClick = { showServer = !showServer }) { Text(if (showServer) "Hide server" else "Server: ${server.removePrefix("https://")}") }
    }
  }
}

/** Accepts a full signup link (https://host/signup#TOKEN) or just the token. */
private fun inviteToken(input: String): String = input.trim().substringAfter("#")
