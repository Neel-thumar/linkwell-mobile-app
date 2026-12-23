package com.linkwell.app

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreProvider
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.agent.AgentJoinScreen
import com.linkwell.app.ui.agent.AgentRoomScreen
import com.linkwell.app.ui.agent.AgentRoomsScreen
import com.linkwell.app.ui.auth.UnreadableSignInScreen
import com.linkwell.app.ui.calls.CallOverlay
import com.linkwell.app.ui.lock.LockGate
import com.linkwell.app.ui.settings.ComputerSetupScreen
import com.linkwell.app.ui.auth.SignInAgainGate
import com.linkwell.app.ui.auth.SignInScreen
import com.linkwell.app.ui.auth.SignUpScreen
import com.linkwell.app.ui.auth.StartScreen
import com.linkwell.app.ui.chat.ChatInfoScreen
import com.linkwell.app.ui.chat.ChatPrivacyScreen
import com.linkwell.app.ui.chat.ChatScreen
import com.linkwell.app.ui.chat.MediaFilesScreen
import com.linkwell.app.ui.chat.PhotoViewerScreen
import com.linkwell.app.ui.chat.SendPreviewScreen
import com.linkwell.app.ui.chat.StarredScreen
import com.linkwell.app.ui.chat.WallpaperScreen
import com.linkwell.app.ui.chats.ChatListScreen
import com.linkwell.app.ui.chats.NewGroupScreen
import com.linkwell.app.ui.qr.ChatCodeScreen
import com.linkwell.app.ui.qr.JoinChatScreen
import com.linkwell.app.ui.qr.MyCodeScreen
import com.linkwell.app.ui.qr.PhoneCodeScreen
import com.linkwell.app.ui.settings.AddPhoneScreen
import com.linkwell.app.ui.settings.AdvancedScreen
import com.linkwell.app.ui.settings.HelpScreen
import com.linkwell.app.ui.settings.LookScreen
import com.linkwell.app.ui.settings.PhonesScreen
import com.linkwell.app.ui.settings.PrivacyScreen
import com.linkwell.app.ui.settings.SignOutScreen
import com.linkwell.app.ui.settings.StorageScreen
import com.linkwell.app.ui.settings.UpdateScreen
import com.linkwell.app.ui.settings.YouScreen
import com.linkwell.app.ui.share.SharePickerScreen
import com.linkwell.app.ui.share.joinDraft
import com.linkwell.app.ui.theme.Motion

/** The moves a screen can make. Screens get only the ones they need, as lambdas. */
private class Navigator(private val stack: NavBackStack<NavKey>) {
  /** Opens a screen; a double tap does not open it twice. */
  fun open(key: NavKey) { if (stack.lastOrNull() != key) stack.add(key) }
  /** Never empties the stack: the root's own back leaves the app. */
  fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
  /** The present screen is finished; [key] takes its place, so back does not return to it. */
  fun replace(key: NavKey) { if (stack.size > 1) stack.removeAt(stack.lastIndex); open(key) }
  fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
  /** A chat, straight above the home screen. */
  fun chat(chatId: String) {
    // Already in front: its screen stays. A second one of the same chat would open while the first leaves, and the leaving one
    // would tell the container that the chat is closed.
    if ((stack.lastOrNull() as? ChatKey)?.chatId == chatId) { while (stack.size > 2) stack.removeAt(1); return }
    home(); open(ChatKey(chatId))
  }
}

/**
 * Everything behind the app lock. A new back stack per signed-in identity, and one for signed out; signing in again keeps the
 * identity, so the stack stays.
 */
@Composable
fun AppContent() {
  val session by LocalContext.current.app.container.session.collectAsStateWithLifecycle()
  val id = session?.identity?.deviceId
  key(id) {
    // Above the lock: the lock takes the screens away, and the default store of NavDisplay would end every view model with them
    // (a voice recording, a half-filled sign-up, the one-time code for a computer).
    val models = rememberViewModelStoreProvider()
    LockGate {
      val unreadable by LocalContext.current.app.container.unreadableSignIn.collectAsStateWithLifecycle()
      val lost = unreadable
      // Waiting codes, links and shared text stay in the container and are answered once the sign-in is back.
      if (id == null && lost != null) UnreadableSignInScreen(lost) else AppNavigation(id, models)
      CallOverlay()
    }
  }
}

@Composable
private fun AppNavigation(id: String?, models: ViewModelStoreProvider) {
  val signedOutByHub by LocalContext.current.app.container.signedOutByHub.collectAsStateWithLifecycle()
  val stack = rememberNavBackStack(if (id == null) StartKey else ChatsKey)
  val go = remember(stack) { Navigator(stack) }
  FromOutside(stack, go, signedIn = id != null)
  LaunchedEffect(stack) {
    snapshotFlow { stack.filterIsInstance<HasTicket>().map { it.ticket }.toSet() }.collect { Handoff.keepOnly(it) }
  }
  val forward = screenChange(forward = true)
  val backward = screenChange(forward = false)
  NavDisplay(
    backStack = stack,
    onBack = go::back,
    entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator(models)),
    transitionSpec = { forward },
    popTransitionSpec = { backward },
    predictivePopTransitionSpec = { backward },
    entryProvider = entryProvider {
      connectEntries(go)
      agentEntries(go)
      if (id == null) signedOutEntries(go) else { homeEntries(go); chatEntries(go); youEntries(go) }
    },
  )
  if (id != null && signedOutByHub) SignInAgainGate(useAnotherAccount = { go.open(SignOutKey) }, hidden = stack.lastOrNull() == SignOutKey)
}

/** Things that arrive from outside the screens: scanned or tapped links, shared text, launcher shortcuts. */
@Composable
private fun FromOutside(stack: NavBackStack<NavKey>, go: Navigator, signedIn: Boolean) {
  val container = LocalContext.current.app.container
  val agentLink by container.pendingAgentLink.collectAsStateWithLifecycle()
  val chatCode by container.pendingChatCode.collectAsStateWithLifecycle()
  // The link stays in the container (memory) until its question is answered; a held chat code survives signing in.
  LaunchedEffect(agentLink) { if (agentLink != null && AgentJoinKey !in stack) go.open(AgentJoinKey) }
  LaunchedEffect(chatCode) { if (chatCode != null && JoinChatKey !in stack) go.open(JoinChatKey) }
  if (!signedIn) return
  val share by container.pendingShare.collectAsStateWithLifecycle()
  val openChat by container.pendingOpenChat.collectAsStateWithLifecycle()
  LaunchedEffect(share, openChat) {
    val text = share
    val chatId = openChat
    if (text == null && chatId == null) return@LaunchedEffect
    container.pendingShare.value = null
    container.pendingOpenChat.value = null
    if (chatId != null && container.store.chat(chatId) != null) {
      if (text != null) container.db.chats().updatePrefs(chatId) { it.copy(draft = joinDraft(it.draft, text)) }
      go.chat(chatId)
    } else if (text != null) {
      go.open(shareKey(text, forward = false))
    }
  }
}

private fun EntryProviderScope<NavKey>.signedOutEntries(go: Navigator) {
  entry<StartKey> { StartScreen(open = go::open) }
  entry<SignUpKey> { SignUpScreen(open = go::open, back = go::back) }
  entry<SignInKey> { SignInScreen(back = go::back) }
}

/** Signed in or out: the question about a scanned chat code. */
private fun EntryProviderScope<NavKey>.connectEntries(go: Navigator) {
  entry<JoinChatKey> {
    val container = LocalContext.current.app.container
    val link by container.pendingChatCode.collectAsStateWithLifecycle()
    // The code is forgotten when the person says no, or has joined; it stays while they set up an account.
    val code = latest(link)
    if (code == null) Gone(go) else JoinChatScreen(
      code, open = go::open,
      back = { container.pendingChatCode.value = null; go.back() },
      joined = { chatId -> container.pendingChatCode.value = null; go.chat(chatId) },
    )
  }
}

private fun EntryProviderScope<NavKey>.homeEntries(go: Navigator) {
  entry<ChatsKey> { ChatListScreen(open = go::open) }
  entry<ArchivedKey> { ChatListScreen(open = go::open, archived = true, back = go::back) }
  entry<NewGroupKey> { NewGroupScreen(back = go::back, created = { chatId -> go.replace(ChatCodeKey(chatId, justMade = true)) }) }
  entry<MyCodeKey> { MyCodeScreen(back = go::back, joined = go::chat) }
  entry<ChatCodeKey> { k -> ChatCodeScreen(k.chatId, back = { if (k.justMade) go.chat(k.chatId) else go.back() }, openChat = { go.chat(k.chatId) }) }
  entry<PhoneCodeKey> { PhoneCodeScreen(back = go::back) }
  entry<ShareKey> { k ->
    val content = remember(k) { Handoff.get(k.ticket) as? ShareContent }
    if (content == null) Gone(go) else SharePickerScreen(content, back = go::back, picked = go::chat)
  }
}

private fun EntryProviderScope<NavKey>.chatEntries(go: Navigator) {
  entry<ChatKey> { k -> ChatScreen(k.chatId, k.focus, open = go::open, back = go::back) }
  entry<SendPreviewKey> { k ->
    val content = remember(k) { Handoff.get(k.ticket) as? SendContent }
    if (content == null) Gone(go) else SendPreviewScreen(k.chatId, content, back = go::back, sent = go::back)
  }
  entry<ChatInfoKey> { k -> ChatInfoScreen(k.chatId, open = go::open, back = go::back, closeChat = go::home) }
  entry<ChatPrivacyKey> { k -> ChatPrivacyScreen(k.chatId, k.enterKey, open = go::open, back = go::back) }
  entry<MediaKey> { k -> PhotoViewerScreen(k.chatId, k.localId, back = go::back) }
  entry<MediaFilesKey> { k -> MediaFilesScreen(k.chatId, open = go::open, back = go::back) }
  entry<StarredKey> { k -> StarredScreen(k.chatId, open = go::open, back = go::back) }
  entry<WallpaperKey> { k -> WallpaperScreen(k.chatId, back = go::back) }
}

private fun EntryProviderScope<NavKey>.youEntries(go: Navigator) {
  entry<YouKey> { YouScreen(open = go::open, back = go::back) }
  entry<AddPhoneKey> { AddPhoneScreen(open = go::open, back = go::back) }
  entry<PhonesKey> { PhonesScreen(open = go::open, back = go::back) }
  entry<LookKey> { LookScreen(open = go::open, back = go::back) }
  entry<PrivacyKey> { PrivacyScreen(back = go::back) }
  entry<StorageKey> { StorageScreen(open = go::open, back = go::back) }
  entry<AdvancedKey> { AdvancedScreen(open = go::open, back = go::back) }
  entry<HelpKey> { k -> HelpScreen(k.topic, back = go::back) }
  entry<UpdateKey> { UpdateScreen(back = go::back) }
  // Signing out empties the session, which switches to the signed-out stack by itself.
  entry<SignOutKey> { SignOutScreen(open = go::open, back = go::back) }
  entry<ComputerSetupKey> { k -> ComputerSetupScreen(k.chatId, back = go::back, openChat = go::chat) }
}

/** AI chats: the same screens signed in and signed out. */
private fun EntryProviderScope<NavKey>.agentEntries(go: Navigator) {
  entry<AgentRoomsKey> { AgentRoomsScreen(open = go::open, back = go::back) }
  entry<AgentRoomKey> { k -> AgentRoomScreen(k.key, back = go::back) }
  entry<AgentJoinKey> {
    val container = LocalContext.current.app.container
    val link by container.pendingAgentLink.collectAsStateWithLifecycle()
    val one = latest(link)
    if (one == null) Gone(go) else AgentJoinScreen(
      one, back = { container.pendingAgentLink.value = null; go.back() },
      joined = { roomKey -> container.pendingAgentLink.value = null; go.replace(AgentRoomKey(roomKey)) },
    )
  }
}

/** The last link that was there: another one tapped meanwhile replaces it, but answering (which empties the container) does not blank the page. */
@Composable
private fun <T : Any> latest(link: T?): T? {
  val last = remember { mutableStateOf(link) }
  if (link != null) last.value = link
  return last.value
}

/** The content of this screen was only in memory and Android ended the app since: step back instead of showing an empty page. */
@Composable
private fun Gone(go: Navigator) = LaunchedEffect(Unit) { go.back() }

/** A short slide with a fade; the reverse on the way back. Nothing moves with reduced motion. */
@Composable
private fun screenChange(forward: Boolean): ContentTransform {
  if (Motion.reduced) return EnterTransition.None togetherWith ExitTransition.None
  val slide = tween<androidx.compose.ui.unit.IntOffset>(Motion.SCREEN, easing = Motion.easing)
  val way = if (forward) 1 else -1
  return (slideInHorizontally(slide) { way * it / 8 } + fadeIn(tween(Motion.STANDARD))) togetherWith
    (slideOutHorizontally(slide) { -way * it / 8 } + fadeOut(tween(Motion.QUICK)))
}
