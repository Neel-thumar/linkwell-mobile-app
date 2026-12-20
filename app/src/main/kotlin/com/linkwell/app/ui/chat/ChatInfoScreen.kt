package com.linkwell.app.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.QrKey
import com.linkwell.app.StarredKey
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.app.ui.components.SectionCard
import com.linkwell.app.ui.components.SettingRow
import com.linkwell.app.ui.components.TextInputDialog
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.chat.format
import com.linkwell.core.hub.MemberDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything about one chat: names (mine and the group's), encryption, members,
 * starred messages, what this phone stores (export, clear), archive, pin, leave.
 */
@Composable
fun ChatInfoScreen(chatId: String, open: (NavKey) -> Unit, back: () -> Unit, closeChat: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val dao = container.db.chats()
  val chat by remember(chatId) { dao.chatFlow(chatId).map { it?.toModel() } }.collectAsStateWithLifecycle(null)
  val prefs by remember(chatId) { dao.prefsFlow(chatId) }.collectAsStateWithLifecycle(null)
  val count by remember(chatId) { dao.messageCount(chatId) }.collectAsStateWithLifecycle(0)
  val starred by remember(chatId) { dao.starredIds(chatId) }.collectAsStateWithLifecycle(emptyList())
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val lw = LinkWellTheme.colors

  var members by remember { mutableStateOf<List<MemberDto>?>(null) }
  var hasKey by remember { mutableStateOf(true) }
  var renameMine by remember { mutableStateOf(false) }
  var renameGroup by remember { mutableStateOf(false) }
  var confirmClear by remember { mutableStateOf(false) }
  var confirmLeave by remember { mutableStateOf(false) }
  var confirmDelete by remember { mutableStateOf(false) }
  var needAccount by remember { mutableStateOf(false) }
  var picked by remember { mutableStateOf<MemberDto?>(null) }
  var confirmRemove by remember { mutableStateOf<MemberDto?>(null) }
  var membersVersion by remember { mutableStateOf(0) }
  LaunchedEffect(chatId, membersVersion) { members = runCatching { withContext(Dispatchers.IO) { session.hub.members(chatId) } }.getOrNull() }
  var keyChanged by remember { mutableStateOf(false) }
  LaunchedEffect(chat?.encrypted) {
    hasKey = chat?.encrypted != true || container.keys.key(chatId) != null
    // Someone changed the key (hub feature `key-id`): the hub's key id no longer matches ours.
    if (chat?.encrypted == true && session.caps.keyId) {
      val hub = runCatching { withContext(Dispatchers.IO) { session.hub.session().channels.firstOrNull { it.id == chatId }?.keyId } }.getOrNull()
      keyChanged = hub != null && hub != container.keys.key(chatId)?.keyId
    }
  }

  val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
    uri ?: return@rememberLauncherForActivityResult
    runner.run(onDone = { snackbar.showSnackbar("Chat exported") }) {
      val c = requireNotNull(chat)
      val text = exportText(prefs?.customName ?: c.title, dao.allMessages(chatId).map { it.toModel() })
      context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("Couldn't write the file")
    }
  }

  val c = chat ?: return
  val title = prefs?.customName ?: c.title
  val group = !c.direct
  val canWrite = !c.gone && !c.readOnly && hasKey
  val pinned = prefs?.pinnedAt != null
  // Only the owner can remove people or delete the chat for everyone; the hub refuses the owner "leaving".
  val isOwner = members?.any { it.role == "owner" && it.username == session.identity.username } == true
  /** Management needs the account (password) session; a phone added by QR has none. */
  fun manage(action: () -> Unit) { if (session.flows.canTryManage()) action() else needAccount = true }
  val archived = prefs?.archived == true

  Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
    Column(
      Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding()).verticalScroll(rememberScrollState()).navigationBarsPadding(),
    ) {
      ScreenHeader(if (group) "Group info" else "Chat info", back)
      Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          val peers by session.engine.peers.collectAsStateWithLifecycle()
          val photo = if (group) null else peers.inChat(chatId).firstOrNull { it.avatarVersion != null }
          com.linkwell.app.ui.components.PeerAvatar(photo?.deviceId, photo?.avatarVersion, title, 96.dp, icon = if (group) LwIcons.Group else null)
          Spacer(Modifier.height(14.dp))
          Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
          val sub = buildList {
            if (prefs?.customName != null) add("Named by you · \"${c.title}\" for others")
            members?.let { add(if (group) "${it.size} members" else "Direct chat") }
            if (session.engine.waitingForOther(c)) add("Waiting for someone to scan your code")
          }.joinToString("\n")
          if (sub.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
          }
        }

        SectionCard {
          SettingRow("Rename for me", prefs?.customName?.let { "Shown to you as \"$it\"" } ?: "Give this chat your own name. Only you see it.", LwIcons.Edit, onClick = { renameMine = true })
          if (group && c.format.supportsProtocol && canWrite) {
            HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
            SettingRow("Group name", "Change the name for everyone in the group", LwIcons.Group, onClick = { renameGroup = true })
          }
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          SettingRow("Pin to top", null, LwIcons.Pin, trailing = {
            Switch(pinned, { on -> AppScope.launch { dao.updatePrefs(chatId) { it.copy(pinnedAt = if (on) System.currentTimeMillis() else null) } } })
          })
          if (session.identity.canManage && !c.gone) {
            HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
            SettingRow("Invite with QR", if (c.direct) "Works once, valid for 7 days" else "Anyone who scans it joins, for 7 days", LwIcons.QrCode, onClick = {
              runner.run {
                val qr = session.flows.inviteQr(c)
                withContext(Dispatchers.Main) {
                  open(QrKey(
                    if (c.direct) "Scan to chat" else title,
                    if (c.direct) "Works once, valid for 7 days." else "Anyone who scans this joins the group for 7 days.",
                    qr, avatarName = if (c.direct) session.identity.username else title, group = group,
                  ))
                }
              }
            })
          }
        }

        SectionCard {
          SettingRow(
            if (c.encrypted) "End-to-end encrypted" else "Not encrypted",
            when {
              c.encrypted && !hasKey -> "This phone has no key for this chat. Tap to enter it, or scan the chat's QR code."
              c.encrypted && keyChanged -> "The key was changed. Tap to enter the new key."
              c.encrypted -> "Locked with a key only members hold. Tap to see, copy, enter or change the key."
              else -> "Messages in this chat are readable by the server."
            },
            if (c.encrypted) LwIcons.Lock else LwIcons.Info,
            onClick = if (c.encrypted) ({ open(com.linkwell.app.ChatKeyKey(chatId)) }) else null,
          )
        }

        SectionCard {
          Text(
            if (group) "Members" else "People", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
          )
          val list = members
          if (list == null) {
            Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
          } else list.forEach { mem ->
            val canEdit = isOwner && group && !c.gone && mem.role != "owner" && mem.username != session.identity.username
            Row(
              Modifier.fillMaxWidth().then(if (canEdit) Modifier.clickable { manage { picked = mem } } else Modifier).padding(horizontal = 16.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Avatar(mem.username, 40.dp)
              Spacer(Modifier.width(14.dp))
              Text(mem.username + if (mem.username == session.identity.username) " (you)" else "", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              if (mem.role != "member") Text(if (mem.role == "readonly") "read only" else mem.role, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
              if (canEdit) Icon(LwIcons.More, "Manage ${mem.username}", Modifier.padding(start = 8.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        }

        SectionCard {
          SettingRow("Media and files", "Photos, documents and voice messages in this chat", LwIcons.Image, onClick = { open(com.linkwell.app.MediaFilesKey(chatId)) }, trailing = {
            Icon(LwIcons.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
          })
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          SettingRow("Wallpaper", if (prefs?.wallpaper != null) "Own background" else "Same as your other chats", LwIcons.DarkMode, onClick = { open(com.linkwell.app.WallpaperKey(chatId)) })
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          SettingRow("Starred messages", if (starred.isEmpty()) "None yet. Long-press a message to star it." else "${starred.size} starred", LwIcons.Star, onClick = { open(StarredKey(chatId)) }, trailing = {
            Icon(LwIcons.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
          })
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          SettingRow("Export chat", "${com.linkwell.app.ui.common.plural(count, "message")} on this phone · save as a text file", LwIcons.Export, onClick = { exporter.launch(exportFileName(title)) })
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          SettingRow("Clear history", "Delete this chat's messages from this phone only", LwIcons.Clean, tint = lw.danger, onClick = { confirmClear = true })
        }

        SectionCard {
          SettingRow(if (archived) "Unarchive" else "Archive", if (archived) "Show it in your chat list again" else "Hide it from your chat list", if (archived) LwIcons.Unarchive else LwIcons.Archive, onClick = {
            AppScope.launch { dao.updatePrefs(chatId) { it.copy(archived = !archived, pinnedAt = null) } }
          })
          HorizontalDivider(Modifier.padding(start = 70.dp), color = lw.divider)
          when {
            c.gone -> SettingRow("Remove from this phone", "This chat is no longer available. Delete it and its history here.", LwIcons.Delete, tint = lw.danger, titleColor = lw.danger, onClick = {
              runner.run(onDone = closeChat) { container.deleteChatLocally(chatId) }
            })
            isOwner -> SettingRow(
              if (group) "Delete group for everyone" else "Delete chat for everyone", "Switches the chat off for all members. Your copy stays until you remove it.",
              LwIcons.Delete, tint = lw.danger, titleColor = lw.danger, onClick = { manage { confirmDelete = true } },
            )
            else -> SettingRow(if (group) "Leave group" else "Leave chat", "You'll stop getting messages", LwIcons.Logout, tint = lw.danger, titleColor = lw.danger, onClick = { manage { confirmLeave = true } })
          }
        }
        Spacer(Modifier.height(24.dp))
      }
    }
  }

  if (renameMine) {
    TextInputDialog(
      title = "Rename for me",
      body = "Only you see this name, on this phone. Leave it empty to use \"${c.title}\" again.",
      label = "Name", initial = prefs?.customName.orEmpty(), icon = LwIcons.Edit, allowEmpty = true,
      onDismiss = { renameMine = false },
    ) { name -> AppScope.launch { dao.updatePrefs(chatId) { it.copy(customName = name.ifEmpty { null }) } } }
  }
  if (renameGroup) {
    TextInputDialog(
      title = "Group name",
      body = "Everyone in the group will see the new name.",
      label = "Group name", initial = c.sharedName ?: c.title, icon = LwIcons.Group,
      onDismiss = { renameGroup = false },
    ) { name -> runner.run { session.engine.renameGroup(chatId, name) } }
  }
  if (confirmClear) {
    AlertDialog(
      onDismissRequest = { confirmClear = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Clear history?") },
      text = { Text("All ${com.linkwell.app.ui.common.plural(count, "message")} of this chat are deleted from this phone. Others keep theirs. This can't be undone.") },
      confirmButton = {
        TextButton(onClick = { confirmClear = false; runner.run(onDone = { snackbar.showSnackbar("History cleared") }) { container.clearHistory(chatId) } }) {
          Text("Clear", color = lw.danger)
        }
      },
      dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
  }
  picked?.let { mem ->
    val readOnly = mem.role == "readonly"
    AlertDialog(
      onDismissRequest = { picked = null },
      shape = RoundedCornerShape(28.dp),
      title = { Text(mem.username) },
      text = { Text(if (readOnly) "Can read this group but not send." else "Can read and send in this group.") },
      confirmButton = {
        Column(horizontalAlignment = Alignment.End) {
          TextButton(onClick = {
            picked = null
            runner.run(onDone = { membersVersion++ }) { session.flows.setReadOnly(chatId, mem.accountId, !readOnly) }
          }) { Text(if (readOnly) "Allow to send" else "Make read only") }
          TextButton(onClick = { picked = null; confirmRemove = mem }) { Text("Remove from group", color = lw.danger) }
        }
      },
      dismissButton = { TextButton(onClick = { picked = null }) { Text("Cancel") } },
    )
  }
  confirmRemove?.let { mem ->
    AlertDialog(
      onDismissRequest = { confirmRemove = null },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Remove ${mem.username}?") },
      text = { Text("They stop getting messages and can't send any. They keep what they already have. Messages already sent stay readable to them, and so does the key: change the key if they should not read new messages.") },
      confirmButton = {
        TextButton(onClick = {
          confirmRemove = null
          runner.run(onDone = { membersVersion++; snackbar.showSnackbar("${mem.username} removed") }) { session.flows.removeMember(chatId, mem.accountId) }
        }) { Text("Remove", color = lw.danger) }
      },
      dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } },
    )
  }
  if (confirmDelete) {
    AlertDialog(
      onDismissRequest = { confirmDelete = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text(if (group) "Delete group for everyone?" else "Delete chat for everyone?") },
      text = { Text("Nobody can send or receive in it anymore. Everyone keeps the messages already on their phone. This can't be undone.") },
      confirmButton = {
        TextButton(onClick = {
          confirmDelete = false
          runner.run(onDone = closeChat) {
            session.flows.deleteForEveryone(chatId)
            session.engine.refreshChats()
            container.deleteChatLocally(chatId)
          }
        }) { Text("Delete", color = lw.danger) }
      },
      dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
  }
  if (needAccount) {
    AlertDialog(
      onDismissRequest = { needAccount = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Can't do this on this phone") },
      text = { Text("This phone was added with a QR code and this hub doesn't let it manage chats. Do it on the phone where you signed in with your username and password, or sign out here and sign in.") },
      confirmButton = { TextButton(onClick = { needAccount = false }) { Text("OK") } },
    )
  }
  if (confirmLeave) {
    AlertDialog(
      onDismissRequest = { confirmLeave = false },
      shape = RoundedCornerShape(28.dp),
      title = { Text(if (group) "Leave group?" else "Leave chat?") },
      text = { Text("You'll stop getting messages. Your copy of the history stays on this phone.") },
      confirmButton = {
        TextButton(onClick = {
          confirmLeave = false
          runner.run(onDone = closeChat) { session.flows.leave(chatId); session.engine.refreshChats() }
        }) { Text("Leave", color = lw.danger) }
      },
      dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
    )
  }
}
