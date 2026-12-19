package com.linkwell.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.rememberCoroutineScope
import com.linkwell.app.data.LockAfter
import com.linkwell.app.data.ThemeMode
import com.linkwell.app.ui.lock.AppLock
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.BuildConfig
import com.linkwell.app.QrKey
import com.linkwell.app.StarredKey
import com.linkwell.app.StorageKey
import com.linkwell.app.app
import com.linkwell.app.Session
import com.linkwell.app.ui.common.Runner
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.SectionCard
import com.linkwell.app.ui.components.SettingRow
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.hub.AppSessionDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val id = session.identity
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  var confirmSignOut by remember { mutableStateOf(false) }
  val lw = LinkWellTheme.colors

  Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
    Column(
      Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding()).statusBarsPadding().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp).navigationBarsPadding(),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        IconButton(onClick = back) { Icon(LwIcons.ArrowBack, "Back") }
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
      }
      // Profile
      Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val myPhoto by container.prefs.myAvatarVersion.collectAsStateWithLifecycle()
        val picker = androidx.activity.compose.rememberLauncherForActivityResult(
          androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
          uri ?: return@rememberLauncherForActivityResult
          runner.run {
            val max = session.caps.avatarMaxBytes
            val bytes = withContext(Dispatchers.Default) {
              val square = com.linkwell.app.ui.common.ImageTools.centerSquare(com.linkwell.app.ui.common.ImageTools.decode(context, uri, 1024), 512)
              com.linkwell.app.ui.common.ImageTools.jpegWithin(square, max)
            }
            val saved = session.hub.setAvatar(bytes, "image/jpeg")
            container.avatars.put(id.deviceId, saved.avatarVersion, bytes)
            container.prefs.setMyAvatarVersion(saved.avatarVersion)
          }
        }
        val canPhoto = session.caps.avatars
        Box(contentAlignment = Alignment.BottomEnd) {
          com.linkwell.app.ui.components.PeerAvatar(id.deviceId, myPhoto, id.username, 88.dp,
            modifier = if (canPhoto) Modifier.clickable { picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) } else Modifier)
          if (canPhoto) Box(
            Modifier.size(30.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
          ) { Icon(LwIcons.Edit, "Change photo", Modifier.size(16.dp), tint = androidx.compose.ui.graphics.Color.White) }
        }
        Spacer(Modifier.height(14.dp))
        Text(id.username, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text(id.deviceName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (session.caps.avatars && container.prefs.myAvatarVersion.collectAsStateWithLifecycle().value != null) TextButton(onClick = {
          runner.run { session.hub.removeAvatar(); container.prefs.setMyAvatarVersion(null) }
        }) { Text("Remove photo", color = lw.danger) }
      }
      SectionCard {
        if (id.canManage) {
          SettingRow(
            "Add a device", "Sign in another phone with a QR. Your chat keys go with it.", LwIcons.Devices,
            onClick = {
              runner.run {
                val qr = session.flows.addDeviceQr("LinkWell · added device")
                withContext(Dispatchers.Main) {
                  open(QrKey("Add a device", "On the new phone open LinkWell and tap \"Scan from my other phone\". Works once, for 10 minutes.", qr, avatarName = id.username))
                }
              }
            },
            trailing = { Icon(LwIcons.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
          )
        } else {
          SettingRow("Added by QR", "This phone can chat. To create chats or invite people, sign out and sign in with your password.", LwIcons.Devices)
        }
      }
      SectionCard {
        SettingRow("Starred messages", "Messages you starred in any chat", LwIcons.Star, onClick = { open(StarredKey()) }, trailing = { Chevron() })
        HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
        SettingRow("Storage", "Space used by chats on this phone", LwIcons.Storage, onClick = { open(StorageKey) }, trailing = { Chevron() })
      }
      AppearanceAndPrivacy(snackbar, open)
      if (id.appToken != null) SignedInPhones(session, runner)
      SectionCard {
        SettingRow("End-to-end encrypted", "Chat keys are shared only inside QR codes and never reach the server.", LwIcons.Shield)
        HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
        SettingRow("Server", id.server.removePrefix("https://").removePrefix("http://"), LwIcons.Link)
        HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
        SettingRow("Updates while open", "Messages arrive while LinkWell is on screen. Notifications come when the server supports push.", LwIcons.Info)
      }
      SectionCard {
        SettingRow(
          "Sign out", "Removes chats, history and keys from this phone.", LwIcons.Logout,
          tint = lw.danger, titleColor = lw.danger, onClick = { confirmSignOut = true },
        )
      }
      val upd by context.app.updates.state.collectAsStateWithLifecycle()
      val newVersion = (upd as? com.linkwell.app.update.UpdateState.Available)?.release?.version
      SectionCard {
        SettingRow(
          "App version", "LinkWell ${BuildConfig.VERSION_NAME}" + (newVersion?.let { " · $it is available" } ?: " · Check for updates"),
          LwIcons.Download, onClick = { open(com.linkwell.app.UpdateKey) },
          trailing = {
            if (newVersion != null) Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(androidx.compose.ui.graphics.Color(0xFF22C55E)))
            else Icon(LwIcons.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
          },
        )
      }
      Text(
        "LinkWell ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
      )
    }
  }

  if (confirmSignOut) {
    AlertDialog(
      onDismissRequest = { confirmSignOut = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Sign out?") },
      text = { Text("History and chat keys on this phone will be deleted. Encrypted chats can be read again only by scanning their QR codes, or by adding this phone from another of your devices.") },
      confirmButton = { TextButton(onClick = { confirmSignOut = false; runner.run { container.signOut() } }) { Text("Sign out", color = lw.danger) } },
      dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
    )
  }
}

/** The account's app sign-ins (hub `app-sessions`); other phones can be signed out from here. */
@Composable
private fun SignedInPhones(session: Session, runner: Runner) {
  var phones by remember { mutableStateOf<List<AppSessionDto>?>(null) }
  var reload by remember { mutableIntStateOf(0) }
  LaunchedEffect(reload) { runCatching { session.flows.appSessions() }.onSuccess { phones = it } }
  val list = phones ?: return
  val lw = LinkWellTheme.colors
  SectionCard {
    Text(
      "Signed-in phones", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp),
    )
    list.sortedByDescending { it.current }.forEachIndexed { i, p ->
      if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
      SettingRow(
        p.label ?: "Phone", if (p.current) "This phone" else "Last used ${shortTime(p.lastSeenAt)}", LwIcons.Devices,
        trailing = if (p.current) null else {
          { TextButton(onClick = { runner.run(onDone = { reload++ }) { session.flows.revokeAppSession(p.id) } }) { Text("Sign out", color = lw.danger) } }
        },
      )
    }
  }
}

@Composable
private fun Chevron() = Icon(LwIcons.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

/** Theme, app lock, screen privacy and typing settings (all stored on this phone, see AppPrefs). */
@Composable
private fun AppearanceAndPrivacy(snackbar: SnackbarHostState, open: (NavKey) -> Unit) {
  val context = LocalContext.current
  val prefs = context.app.container.prefs
  val theme by prefs.theme.collectAsStateWithLifecycle()
  val lock by prefs.appLock.collectAsStateWithLifecycle()
  val lockAfter by prefs.lockAfter.collectAsStateWithLifecycle()
  val secure by prefs.secureScreen.collectAsStateWithLifecycle()
  val enterSends by prefs.enterSends.collectAsStateWithLifecycle()
  val autoDownload by prefs.autoDownload.collectAsStateWithLifecycle()
  val textScale by prefs.textScale.collectAsStateWithLifecycle()
  var pickSize by remember { mutableStateOf(false) }
  val textSizes = listOf(0.9f to "Small", 1f to "Normal", 1.15f to "Large", 1.3f to "Extra large")
  val scope = rememberCoroutineScope()
  val lw = LinkWellTheme.colors
  var pickTheme by remember { mutableStateOf(false) }
  var pickLockAfter by remember { mutableStateOf(false) }

  SectionCard {
    SettingRow("Theme", when (theme) { ThemeMode.SYSTEM -> "Same as the phone"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark" }, LwIcons.Contrast, onClick = { pickTheme = true })
    HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
    SettingRow("Chat wallpaper", "Background for your chats", LwIcons.DarkMode, onClick = { open(com.linkwell.app.WallpaperKey(null)) })
    HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
    SettingRow("Message text size", textSizes.firstOrNull { it.first == textScale }?.second ?: "Normal", LwIcons.Edit, onClick = { pickSize = true })
    HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
    SettingRow("Download photos and voice automatically", "Other files wait until you tap them", LwIcons.Download, trailing = {
      Switch(autoDownload, { prefs.setAutoDownload(it) })
    })
    HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
    SettingRow("Enter key sends", "Send with the keyboard's Enter key instead of adding a new line", LwIcons.EnterKey, trailing = {
      Switch(enterSends, { prefs.setEnterSends(it) })
    })
  }
  SectionCard {
    SettingRow("App lock", "Ask for your fingerprint, face or screen lock to open LinkWell", LwIcons.Fingerprint, trailing = {
      Switch(lock, { on ->
        if (on && !AppLock.canLock(context)) scope.launch { snackbar.showSnackbar("Set a screen lock (PIN, pattern or password) on your phone first.") }
        else prefs.setAppLock(on)
      })
    })
    if (lock) {
      HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
      SettingRow("Lock", lockAfter.label + " in the background", LwIcons.Schedule, onClick = { pickLockAfter = true })
    }
    HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
    SettingRow("Screen privacy", "Block screenshots and hide chats in Recent apps", LwIcons.ScreenPrivacy, trailing = {
      Switch(secure, { prefs.setSecureScreen(it) })
    })
  }

  if (pickTheme) ChoiceDialog("Theme", ThemeMode.entries, theme, {
    when (it) { ThemeMode.SYSTEM -> "Same as the phone"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark" }
  }, onDismiss = { pickTheme = false }) { prefs.setTheme(it) }
  if (pickSize) ChoiceDialog("Message text size", textSizes.map { it.first }, textScale, { v -> textSizes.first { it.first == v }.second },
    onDismiss = { pickSize = false }) { prefs.setTextScale(it) }
  if (pickLockAfter) ChoiceDialog("Lock LinkWell", LockAfter.entries, lockAfter, { it.label }, onDismiss = { pickLockAfter = false }) { prefs.setLockAfter(it) }
}

@Composable
private fun <T> ChoiceDialog(title: String, options: List<T>, selected: T, label: (T) -> String, onDismiss: () -> Unit, pick: (T) -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    shape = RoundedCornerShape(28.dp),
    title = { Text(title) },
    text = {
      Column {
        options.forEach { o ->
          Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { pick(o); onDismiss() }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            RadioButton(o == selected, { pick(o); onDismiss() })
            Spacer(Modifier.width(8.dp))
            Text(label(o), style = MaterialTheme.typography.bodyLarge)
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
  )
}
