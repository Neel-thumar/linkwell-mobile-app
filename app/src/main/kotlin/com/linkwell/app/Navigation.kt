package com.linkwell.app

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.linkwell.app.ui.auth.SignInScreen
import com.linkwell.app.ui.chat.ChatScreen
import com.linkwell.app.ui.chats.ChatListScreen
import com.linkwell.app.ui.agent.AgentJoinScreen
import com.linkwell.app.ui.agent.AgentRoomScreen
import com.linkwell.app.ui.agent.AgentRoomsScreen
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import com.linkwell.app.ui.chat.ChatInfoScreen
import com.linkwell.app.ui.chat.StarredScreen
import com.linkwell.app.ui.settings.StorageScreen
import com.linkwell.app.ui.share.SharePickerScreen
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.qr.QrScreen
import com.linkwell.app.ui.settings.SettingsScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

// Screens. Add a key here and an entry below to add a screen.
@Serializable data object ChatsKey : NavKey
/** [focus]: local id of a message to scroll to and flash (from search or starred). */
@Serializable data class ChatKey(val chatId: String, val focus: String? = null) : NavKey
@Serializable data class ChatInfoKey(val chatId: String) : NavKey
/** The chat's encryption key: show, copy, enter, change. */
@Serializable data class ChatKeyKey(val chatId: String) : NavKey
/** Setup details for a script (pairing code and chat key are secrets: held only in memory with this key). */
@Serializable data class ScriptSetupKey(val chatId: String, val title: String, val server: String, val code: String, val key: String, val phoneDeviceId: String) : NavKey
/** Starred messages of one chat, or of all chats when [chatId] is null. */
@Serializable data class StarredKey(val chatId: String? = null) : NavKey
@Serializable data object ArchivedKey : NavKey
@Serializable data object StorageKey : NavKey
/** Pick a chat for text shared from another app (or forwarded). The text becomes that chat's draft. */
@Serializable data class ShareKey(val text: String, val title: String = "Send to…") : NavKey
/** Shows a QR. [qr] holds secrets (invite token, keys); it lives only in this app's memory. */
@Serializable data class QrKey(
  val title: String,
  val hint: String,
  val qr: String,
  val openChatId: String? = null,
  /** Name for the avatar above the code (the chat, or the person showing it). */
  val avatarName: String = title,
  val group: Boolean = false,
) : NavKey
@Serializable data object SettingsKey : NavKey
/** Full-screen photo of message [localId]. */
@Serializable data class MediaKey(val chatId: String, val localId: String) : NavKey
/** Chat wallpaper; [chatId] null = the default for all chats. */
@Serializable data class WallpaperKey(val chatId: String? = null) : NavKey
@Serializable data class MediaFilesKey(val chatId: String) : NavKey
@Serializable data object UpdateKey : NavKey
@Serializable data object AgentRoomsKey : NavKey
@Serializable data class AgentRoomKey(val key: String) : NavKey
/** [secret] is the one-time phone link secret; it lives only in this app's memory (like QrKey). */
@Serializable data class AgentJoinKey(val hub: String, val secret: String) : NavKey

@Composable
fun AppNavigation() {
  val container = LocalContext.current.app.container
  val session by container.session.collectAsStateWithLifecycle()
  val signedOut by container.signedOutByHub.collectAsStateWithLifecycle()

  val agentLink by container.pendingAgentLink.collectAsStateWithLifecycle()
  if (session == null) {
    // Agent rooms need no account: a guest stack on top of the sign-in screen.
    var guest by remember { mutableStateOf(false) }
    if (guest || agentLink != null) GuestAgentNavigation(onExit = { guest = false })
    else SignInScreen(onAgentRooms = { guest = true })
    return
  }
  if (signedOut) {
    AlertDialog(
      onDismissRequest = {},
      title = { Text("Signed out") },
      text = { Text("The server no longer accepts this phone's sign-in (it was signed out, expired, or the password changed). Sign in again to keep chatting.") },
      confirmButton = { TextButton(onClick = { AppScope.launch { container.signOut() } }) { Text("Sign in again") } },
    )
  }
  // A new back stack per signed-in identity.
  key(session!!.identity.deviceId) {
    val backStack = rememberNavBackStack(ChatsKey)
    val share by container.pendingShare.collectAsStateWithLifecycle()
    val openChat by container.pendingOpenChat.collectAsStateWithLifecycle()
    LaunchedEffect(agentLink) {
      val link = agentLink ?: return@LaunchedEffect
      container.pendingAgentLink.value = null
      backStack.add(AgentJoinKey(link.hub, link.secret))
    }
    // From outside the app: a launcher shortcut, a direct-share target, or plain shared text.
    LaunchedEffect(share, openChat) {
      val text = share
      val chatId = openChat
      if (text == null && chatId == null) return@LaunchedEffect
      container.pendingShare.value = null
      container.pendingOpenChat.value = null
      if (chatId != null && container.store.chat(chatId) != null) {
        if (text != null) container.db.chats().updatePrefs(chatId) { it.copy(draft = text) }
        while (backStack.size > 1) backStack.removeLastOrNull()
        backStack.add(ChatKey(chatId))
      } else if (text != null) {
        backStack.add(ShareKey(text))
      }
    }
    NavDisplay(
      backStack = backStack,
      onBack = { backStack.removeLastOrNull() },
      // Push: new screen slides in from the right; pop (and predictive back): the reverse.
      transitionSpec = {
        (slideInHorizontally(tween(320)) { it } + fadeIn(tween(220))) togetherWith
          (slideOutHorizontally(tween(320)) { -it / 4 } + fadeOut(tween(220)))
      },
      popTransitionSpec = {
        (slideInHorizontally(tween(320)) { -it / 4 } + fadeIn(tween(220))) togetherWith
          (slideOutHorizontally(tween(320)) { it } + fadeOut(tween(220)))
      },
      predictivePopTransitionSpec = {
        (slideInHorizontally(tween(320)) { -it / 4 } + fadeIn(tween(220))) togetherWith
          (slideOutHorizontally(tween(320)) { it } + fadeOut(tween(220)))
      },
      entryProvider = entryProvider {
        entry<ChatsKey> { ChatListScreen(open = { backStack.add(it) }) }
        entry<ChatKey> { k -> ChatScreen(k.chatId, k.focus, open = { backStack.add(it) }, back = { backStack.removeLastOrNull() }) }
        entry<ChatInfoKey> { k ->
          ChatInfoScreen(k.chatId, open = { backStack.add(it) }, back = { backStack.removeLastOrNull() }, closeChat = {
            // Left the chat: go back to the list.
            while (backStack.size > 1) backStack.removeLastOrNull()
          })
        }
        entry<ScriptSetupKey> { k -> com.linkwell.app.ui.chat.ScriptSetupScreen(k, openChat = { id -> backStack.removeLastOrNull(); backStack.add(ChatKey(id)) }, back = { backStack.removeLastOrNull() }) }
        entry<ChatKeyKey> { k -> com.linkwell.app.ui.chat.ChatKeyScreen(k.chatId, back = { backStack.removeLastOrNull() }) }
        entry<StarredKey> { k -> StarredScreen(k.chatId, open = { backStack.add(it) }, back = { backStack.removeLastOrNull() }) }
        entry<ArchivedKey> { ChatListScreen(open = { backStack.add(it) }, archived = true, back = { backStack.removeLastOrNull() }) }
        entry<StorageKey> { StorageScreen(open = { backStack.add(it) }, back = { backStack.removeLastOrNull() }) }
        entry<ShareKey> { k ->
          SharePickerScreen(k, back = { backStack.removeLastOrNull() }, picked = { chatId ->
            backStack.removeLastOrNull()
            backStack.add(ChatKey(chatId))
          })
        }
        entry<QrKey> { k ->
          QrScreen(k, done = {
            backStack.removeLastOrNull()
            k.openChatId?.let { id -> if (backStack.lastOrNull() != ChatKey(id)) backStack.add(ChatKey(id)) }
          })
        }
        agentEntries(backStack)
        entry<UpdateKey> { com.linkwell.app.ui.settings.UpdateScreen(back = { backStack.removeLastOrNull() }) }
        entry<WallpaperKey> { k -> com.linkwell.app.ui.chat.WallpaperScreen(k.chatId, back = { backStack.removeLastOrNull() }) }
        entry<MediaFilesKey> { k -> com.linkwell.app.ui.chat.MediaFilesScreen(k.chatId, open = { backStack.add(it) }, back = { backStack.removeLastOrNull() }) }
        entry<MediaKey> { k -> com.linkwell.app.ui.chat.PhotoViewerScreen(k.chatId, k.localId, back = { backStack.removeLastOrNull() }) }
        entry<SettingsKey> { SettingsScreen(open = { backStack.add(it) }, back = { backStack.removeLastOrNull() }) }
      },
    )
  }
}

/** Agent room screens, shared by the signed-in stack and the guest stack. */
fun EntryProviderScope<NavKey>.agentEntries(backStack: NavBackStack<NavKey>) {
  entry<AgentRoomsKey> { AgentRoomsScreen(open = { backStack.add(it) }, back = { backStack.removeLastOrNull() }) }
  entry<AgentRoomKey> { k -> AgentRoomScreen(k.key, back = { backStack.removeLastOrNull() }) }
  entry<AgentJoinKey> { k ->
    AgentJoinScreen(k.hub, k.secret, back = { backStack.removeLastOrNull() }, joined = { roomKey ->
      backStack.removeLastOrNull()
      backStack.add(AgentRoomKey(roomKey))
    })
  }
}

/** Signed out: agent rooms only. Leaving the rooms list returns to sign-in. */
@Composable
private fun GuestAgentNavigation(onExit: () -> Unit) {
  val container = LocalContext.current.app.container
  val agentLink by container.pendingAgentLink.collectAsStateWithLifecycle()
  val backStack = rememberNavBackStack(AgentRoomsKey)
  LaunchedEffect(agentLink) {
    val link = agentLink ?: return@LaunchedEffect
    container.pendingAgentLink.value = null
    backStack.add(AgentJoinKey(link.hub, link.secret))
  }
  NavDisplay(
    backStack = backStack,
    onBack = { if (backStack.size > 1) backStack.removeLastOrNull() else onExit() },
    entryProvider = entryProvider {
      entry<AgentRoomsKey> { AgentRoomsScreen(open = { backStack.add(it) }, back = onExit) }
      entry<AgentRoomKey> { k -> AgentRoomScreen(k.key, back = { backStack.removeLastOrNull() }) }
      entry<AgentJoinKey> { k ->
        AgentJoinScreen(k.hub, k.secret, back = { if (backStack.size > 1) backStack.removeLastOrNull() else onExit() }, joined = { roomKey ->
          backStack.removeLastOrNull()
          backStack.add(AgentRoomKey(roomKey))
        })
      }
    },
  )
}
