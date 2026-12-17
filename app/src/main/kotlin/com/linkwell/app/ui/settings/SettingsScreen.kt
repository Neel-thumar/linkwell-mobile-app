package com.linkwell.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.BuildConfig
import com.linkwell.app.QrKey
import com.linkwell.app.app
import com.linkwell.app.ui.common.rememberRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val container = LocalContext.current.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val id = session.identity
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  var confirmSignOut by remember { mutableStateOf(false) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Settings") },
        navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
      )
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { pad ->
    Column(Modifier.fillMaxSize().padding(pad)) {
      ListItem(headlineContent = { Text(id.username) }, supportingContent = { Text("Account") })
      ListItem(headlineContent = { Text(id.deviceName) }, supportingContent = { Text("This phone on the server") })
      ListItem(headlineContent = { Text(id.server) }, supportingContent = { Text("Server") })
      HorizontalDivider()
      if (id.canManage) {
        ListItem(
          headlineContent = { Text("Add a device") },
          supportingContent = { Text("Show a QR code that signs another phone in to your account, with your chat keys.") },
          modifier = Modifier.fillMaxWidth().clickable {
            runner.run {
              val qr = session.flows.addDeviceQr("LinkWell · added device")
              withContext(Dispatchers.Main) {
                open(QrKey("Add a device", "On the new phone open LinkWell and tap \"Scan QR from my other phone\". Works once, for 10 minutes.", qr))
              }
            }
          },
        )
      } else {
        ListItem(
          headlineContent = { Text("Added by QR") },
          supportingContent = { Text("This phone can chat. To create chats or invite people, sign out and sign in with your password.") },
        )
      }
      ListItem(
        headlineContent = { Text("Sign out", color = MaterialTheme.colorScheme.error) },
        supportingContent = { Text("Removes your chats, history and keys from this phone.") },
        modifier = Modifier.fillMaxWidth().clickable { confirmSignOut = true },
      )
      HorizontalDivider()
      ListItem(headlineContent = { Text("LinkWell ${BuildConfig.VERSION_NAME}") }, supportingContent = { Text("Messages are fetched while the app is open.") })
    }
  }

  if (confirmSignOut) {
    AlertDialog(
      onDismissRequest = { confirmSignOut = false },
      title = { Text("Sign out?") },
      text = { Text("History and chat keys on this phone will be deleted. Encrypted chats can only be read again by scanning their QR codes, or by adding this phone from another of your devices.") },
      confirmButton = { TextButton(onClick = { confirmSignOut = false; runner.run { container.signOut() } }) { Text("Sign out") } },
      dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
    )
  }
}
