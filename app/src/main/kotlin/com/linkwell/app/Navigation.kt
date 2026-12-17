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
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.qr.QrScreen
import com.linkwell.app.ui.settings.SettingsScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

// Screens. Add a key here and an entry below to add a screen.
@Serializable data object ChatsKey : NavKey
@Serializable data class ChatKey(val chatId: String) : NavKey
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

@Composable
fun AppNavigation() {
  val container = LocalContext.current.app.container
  val session by container.session.collectAsStateWithLifecycle()
  val signedOut by container.signedOutByHub.collectAsStateWithLifecycle()

  if (session == null) {
    SignInScreen()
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
        entry<ChatKey> { k -> ChatScreen(k.chatId, open = { backStack.add(it) }, back = { backStack.removeLastOrNull() }) }
        entry<QrKey> { k ->
          QrScreen(k, done = {
            backStack.removeLastOrNull()
            k.openChatId?.let { id -> if (backStack.lastOrNull() != ChatKey(id)) backStack.add(ChatKey(id)) }
          })
        }
        entry<SettingsKey> { SettingsScreen(open = { backStack.add(it) }, back = { backStack.removeLastOrNull() }) }
      },
    )
  }
}
