package com.linkwell.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.AddPhoneKey
import com.linkwell.app.AdvancedKey
import com.linkwell.app.AgentRoomsKey
import com.linkwell.app.HelpKey
import com.linkwell.app.LookKey
import com.linkwell.app.PhonesKey
import com.linkwell.app.PrivacyKey
import com.linkwell.app.SignOutKey
import com.linkwell.app.NotificationsKey
import com.linkwell.app.StarredKey
import com.linkwell.app.StorageKey
import com.linkwell.app.UpdateKey
import com.linkwell.app.app
import com.linkwell.app.ui.common.ImageTools
import com.linkwell.app.ui.common.openOr
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.app.update.UpdateState
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** My photo and name, then everything that is not a chat. At most 12 rows; Sign out is last and opens a page. */
@Composable
fun YouScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val photo by container.prefs.myAvatarVersion.collectAsStateWithLifecycle()
  val update by context.app.updates.state.collectAsStateWithLifecycle()
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val runner = rememberRunner(snackbar)
  var sheet by remember { mutableStateOf(false) }
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
    uri ?: return@rememberLauncherForActivityResult
    runner.run(onError = { e ->
      // Anything that is not about the network is about the picture itself.
      (e !is HubException).also { if (it) scope.launch { snackbar.showSnackbar("This picture can't be used. Try another one.") } }
    }) {
      val bytes = withContext(Dispatchers.Default) {
        ImageTools.jpegWithin(ImageTools.centerSquare(ImageTools.decode(context, uri, 1024), 512), session.caps.avatarMaxBytes)
      }
      val saved = session.hub.setAvatar(bytes, "image/jpeg")
      container.avatars.put(session.identity.deviceId, saved.avatarVersion, bytes)
      container.prefs.setMyAvatarVersion(saved.avatarVersion)
    }
  }
  fun pick() = picker.openOr(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) { words -> scope.launch { snackbar.showSnackbar(words) } }

  YouContent(
    session.identity.username, hasPhoto = photo != null, photoBusy = runner.busy, newVersion = updateWords(update), snackbar = snackbar,
    avatar = { PeerAvatar(session.identity.deviceId, photo, session.identity.username, Sizes.avatarHero) },
    onPhoto = if (session.caps.avatars) ({ if (photo == null) pick() else sheet = true }) else null, open = open, back = back,
  )
  if (sheet) LwSheet({ sheet = false }, "My photo") {
    SheetRow("Choose another photo", LwIcons.Photos) { sheet = false; pick() }
    SheetRow("Remove photo", LwIcons.Delete) {
      sheet = false
      runner.run { session.hub.removeAvatar(); container.prefs.setMyAvatarVersion(null) }
    }
  }
}

internal fun updateWords(state: UpdateState): String? = newVersion(state)?.let { if (state is UpdateState.Ready) "Version $it is ready to install" else "Version $it is available" }

internal fun newVersion(state: UpdateState): String? = when (state) {
  is UpdateState.Available -> state.release.version
  is UpdateState.Downloading -> state.release.version
  is UpdateState.Ready -> state.release.version
  is UpdateState.Failed -> state.release?.version
  else -> null
}

@Composable
internal fun YouContent(
  name: String, hasPhoto: Boolean, photoBusy: Boolean, newVersion: String?, snackbar: SnackbarHostState? = null,
  avatar: @Composable () -> Unit, onPhoto: (() -> Unit)?, open: (NavKey) -> Unit, back: () -> Unit,
) = LwScreen(title = "You", back = back, snackbar = snackbar) {
  Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter).padding(top = Space.s), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
    val words = if (hasPhoto) "Change my photo" else "Add a photo"
    Box(
      if (onPhoto == null) Modifier
      else Modifier.clip(Corners.round).clickable(enabled = !photoBusy, role = Role.Button, onClick = onPhoto).semantics { contentDescription = words },
    ) { avatar() }
    Text(name, style = MaterialTheme.typography.headlineSmall, color = LinkWellTheme.colors.ink, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Space.s).semantics { heading() })
    onPhoto?.let { LwButton(words, it, kind = ButtonKind.Text, busy = photoBusy) }
  }
  SettingSection {
    SettingItem("Add another phone", LwIcons.Phone, opens = true) { open(AddPhoneKey) }
    SettingItem("My phones", LwIcons.Devices, opens = true) { open(PhonesKey) }
    SettingItem("Starred messages", LwIcons.Star, opens = true) { open(StarredKey()) }
    SettingItem("AI chats", LwIcons.Agent, opens = true) { open(AgentRoomsKey) }
  }
  SettingSection("Settings") {
    SettingItem("Notifications", LwIcons.Alerts, opens = true) { open(NotificationsKey) }
    SettingItem("Look and text size", LwIcons.Palette, opens = true) { open(LookKey) }
    SettingItem("Privacy and lock", LwIcons.LockOutline, opens = true) { open(PrivacyKey) }
    SettingItem("Photos and storage", LwIcons.Photos, opens = true) { open(StorageKey) }
  }
  SettingSection("LinkWell") {
    SettingItem("Help", LwIcons.Help, opens = true) { open(HelpKey()) }
    SettingItem("Advanced", LwIcons.Advanced, opens = true) { open(AdvancedKey) }
    SettingItem("About and updates", LwIcons.Info, value = newVersion, opens = true) { open(UpdateKey) }
    SettingItem("Sign out", LwIcons.Logout, danger = true, opens = true) { open(SignOutKey) }
  }
}
