package com.linkwell.app

import androidx.activity.compose.BackHandler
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
import com.linkwell.app.ui.auth.GoogleNameScreen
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
import com.linkwell.app.ui.qr.InviteScreen
import com.linkwell.app.ui.qr.JoinChatScreen
import com.linkwell.app.ui.qr.MyCodeScreen
import com.linkwell.app.ui.qr.NotForYouDialog
import com.linkwell.app.ui.qr.PhoneCodeScreen
import com.linkwell.app.ui.settings.AddPhoneScreen
import com.linkwell.app.ui.settings.AdvancedScreen
import com.linkwell.app.ui.settings.HelpScreen
import com.linkwell.app.ui.settings.LookScreen
import com.linkwell.app.ui.settings.PhonesScreen
import com.linkwell.app.ui.settings.NotificationsScreen
import com.linkwell.app.ui.settings.PrivacyScreen
import com.linkwell.app.ui.settings.SignOutScreen
import com.linkwell.app.ui.settings.StorageScreen
import com.linkwell.app.ui.settings.UpdateScreen
import com.linkwell.app.ui.settings.YouScreen
import com.linkwell.app.ui.share.SharePickerScreen
import com.linkwell.app.ui.share.joinDraft
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.voice.VoiceScreen
import com.linkwell.app.ui.voice.VoiceSettingsScreen
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

/** The moves a screen can make. Screens get only the ones they need, as lambdas. */
private class Navigator(private val stack: NavBackStack<NavKey>) {
  /** Opens a screen; a double tap does not open it twice. */
  fun open(key: NavKey) { if (!same(stack.lastOrNull(), key)) stack.add(key) }
  /** Back to [key] when it is open already, else opens it. */
  fun bringUp(key: NavKey) { if (key in stack) while (stack.last() != key) stack.removeAt(stack.lastIndex) else open(key) }
  private fun same(a: NavKey?, b: NavKey) = a == b || (a is ChatKey && b is ChatKey && a.copy(visit = 0) == b.copy(visit = 0))
  /** Android's own back. Never empties the stack: the root's own back leaves the app. */
  fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
  /** What a screen calls to leave itself. Says nothing about the screen under it, so the second half of a double tap goes nowhere. */
  fun leave(from: NavKey): () -> Unit = { if (stack.lastOrNull() == from) back() }
  /** The screen [from] is finished; [key] takes its place, so back does not return to it. */
  fun replace(from: NavKey, key: NavKey) { if (stack.lastOrNull() == from) { back(); open(key) } }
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
  val computerCode by container.pendingComputer.collectAsStateWithLifecycle()
  LaunchedEffect(computerCode, signedIn) { if (computerCode != null && signedIn) go.bringUp(ComputersKey) }
  val agentLink by container.pendingAgentLink.collectAsStateWithLifecycle()
  val chatCode by container.pendingChatCode.collectAsStateWithLifecycle()
  // The link stays in the container (memory) until its question is answered; a held chat code survives signing in.
  LaunchedEffect(agentLink) { if (agentLink != null && AgentJoinKey !in stack) go.open(AgentJoinKey) }
  LaunchedEffect(chatCode) { if (chatCode != null && JoinChatKey !in stack) go.open(JoinChatKey) }
  // Taken by the sign-up page, or by the sentence below when there is an account already.
  val signUp by container.pendingSignUp.collectAsStateWithLifecycle()
  LaunchedEffect(signUp) { if (signUp != null && !signedIn) go.bringUp(SignUpKey) }
  val newPerson by container.newGooglePerson.collectAsStateWithLifecycle()
  LaunchedEffect(newPerson) { if (newPerson != null && !signedIn) go.bringUp(GoogleNameKey) }
  if (signUp != null && signedIn) NotForYouDialog { container.pendingSignUp.value = null }
  if (!signedIn) return
  val voice by container.pendingVoice.collectAsStateWithLifecycle()
  LaunchedEffect(voice) {
    if (voice) { if (stack.none { it is VoiceKey }) go.open(VoiceKey()) else go.bringUp(stack.first { it is VoiceKey }); container.pendingVoice.value = false }
  }
  // One after the other, and what waits is taken away only once it is done: clearing it first would lose it when this is cut off (the lock).
  LaunchedEffect(Unit) {
    combine(container.pendingShare, container.pendingOpenChat) { _, _ -> }.collect {
      val text = container.pendingShare.value
      val chatId = container.pendingOpenChat.value
      if (text == null && chatId == null) return@collect
      val known = chatId != null && container.store.chat(chatId) != null
      withContext(NonCancellable) {
        val short = text?.let(::shortened)
        if (known && short != null) {
          container.db.chats().updatePrefs(chatId) { it.copy(draft = joinDraft(it.draft, short)) }
          if (short.length < text.length) ArrivalNote.leave(chatId, SHARED_CUT)
        } else if (short != null) go.open(shareKey(short, forward = false, cut = short.length < text.length))
        if (known) go.chat(chatId)
        if (text != null) container.pendingShare.compareAndSet(text, null)
        if (chatId != null) container.pendingOpenChat.compareAndSet(chatId, null)
      }
    }
  }
}

private fun EntryProviderScope<NavKey>.signedOutEntries(go: Navigator) {
  entry<StartKey> { StartScreen(open = go::open) }
  entry<SignUpKey> { k -> SignUpScreen(open = go::open, back = go.leave(k)) }
  entry<SignInKey> { k -> SignInScreen(back = go.leave(k)) }
  entry<GoogleNameKey> { k ->
    val container = LocalContext.current.app.container
    val waiting by container.newGooglePerson.collectAsStateWithLifecycle()
    val person = remember { waiting }
    val leave = { container.newGooglePerson.value = null; go.leave(k)() }
    if (person == null) Gone(go, k) else {
      BackHandler { leave() }
      GoogleNameScreen(person, usePassword = { leave(); go.open(SignInKey) }, back = leave)
    }
  }
}

/** Signed in or out: the question about a scanned chat code. */
private fun EntryProviderScope<NavKey>.connectEntries(go: Navigator) {
  entry<JoinChatKey> { k ->
    val container = LocalContext.current.app.container
    val link by container.pendingChatCode.collectAsStateWithLifecycle()
    // The code is forgotten when the person says no, or has joined; it stays while they set up an account.
    val code = latest(link)
    if (code == null) Gone(go, k) else JoinChatScreen(
      code, open = go::open,
      back = { container.pendingChatCode.value = null; go.leave(k)() },
      joined = { chatId -> container.pendingChatCode.value = null; go.chat(chatId) },
    )
  }
}

private fun EntryProviderScope<NavKey>.homeEntries(go: Navigator) {
  entry<ChatsKey> { ChatListScreen(open = go::open) }
  entry<ArchivedKey> { k -> ChatListScreen(open = go::open, archived = true, back = go.leave(k)) }
  entry<NewGroupKey> { k -> NewGroupScreen(back = go.leave(k), created = { chatId -> go.replace(k, ChatCodeKey(chatId, justMade = true)) }) }
  entry<MyCodeKey> { k -> MyCodeScreen(back = go.leave(k), invite = { go.open(InviteKey) }, joined = go::chat) }
  entry<InviteKey> { k -> InviteScreen(back = go.leave(k)) }
  entry<ChatCodeKey> { k -> ChatCodeScreen(k.chatId, back = { if (k.justMade) go.chat(k.chatId) else go.leave(k)() }, invite = { go.open(InviteKey) }, openChat = { go.chat(k.chatId) }) }
  entry<PhoneCodeKey> { k -> PhoneCodeScreen(back = go.leave(k)) }
  entry<ShareKey> { k ->
    val content = remember(k) { Handoff.get(k.ticket) as? ShareContent }
    if (content == null) Gone(go, k) else SharePickerScreen(content, back = go.leave(k), picked = go::chat)
  }
}

private fun EntryProviderScope<NavKey>.chatEntries(go: Navigator) {
  entry<ChatKey> { k -> ChatScreen(k.chatId, k.focus, open = go::open, back = go.leave(k)) }
  entry<SendPreviewKey> { k ->
    val content = remember(k) { Handoff.get(k.ticket) as? SendContent }
    if (content == null) Gone(go, k) else SendPreviewScreen(k.chatId, content, back = go.leave(k), sent = go.leave(k))
  }
  entry<ChatInfoKey> { k -> ChatInfoScreen(k.chatId, open = go::open, back = go.leave(k), closeChat = go::home) }
  entry<ChatPrivacyKey> { k -> ChatPrivacyScreen(k.chatId, k.enterKey, open = go::open, back = go.leave(k)) }
  entry<MediaKey> { k -> PhotoViewerScreen(k.chatId, k.localId, back = go.leave(k)) }
  entry<MediaFilesKey> { k -> MediaFilesScreen(k.chatId, open = go::open, back = go.leave(k)) }
  entry<StarredKey> { k -> StarredScreen(k.chatId, open = go::open, back = go.leave(k)) }
  entry<WallpaperKey> { k -> WallpaperScreen(k.chatId, back = go.leave(k)) }
  entry<VoiceKey> { k -> VoiceScreen(k.chatId, openChat = go::chat, settings = { go.open(VoiceSettingsKey) }, back = go.leave(k)) }
  entry<VoiceSettingsKey> { k -> VoiceSettingsScreen(back = go.leave(k)) }
}

private fun EntryProviderScope<NavKey>.youEntries(go: Navigator) {
  entry<YouKey> { k -> YouScreen(open = go::open, back = go.leave(k)) }
  entry<AddPhoneKey> { k -> AddPhoneScreen(open = go::open, back = go.leave(k)) }
  entry<PhonesKey> { k -> PhonesScreen(open = go::open, back = go.leave(k)) }
  entry<LookKey> { k -> LookScreen(open = go::open, back = go.leave(k)) }
  entry<NotificationsKey> { k -> NotificationsScreen(back = go.leave(k)) }
  entry<PrivacyKey> { k -> PrivacyScreen(back = go.leave(k)) }
  entry<StorageKey> { k -> StorageScreen(open = go::open, back = go.leave(k)) }
  entry<AdvancedKey> { k -> AdvancedScreen(open = go::open, back = go.leave(k)) }
  entry<HelpKey> { k -> HelpScreen(k.topic, back = go.leave(k)) }
  entry<UpdateKey> { k -> UpdateScreen(back = go.leave(k)) }
  // Signing out empties the session, which switches to the signed-out stack by itself.
  entry<SignOutKey> { k -> SignOutScreen(open = go::open, back = go.leave(k)) }
  entry<ComputersKey> { k -> com.linkwell.app.ui.terminal.ComputersScreen(openTerminal = { go.open(TerminalKey(it)) }, back = go.leave(k)) }
  entry<TerminalKey> { k -> com.linkwell.app.ui.terminal.TerminalScreen(k.computerId, back = go.leave(k)) }
  entry<ComputerSetupKey> { k -> ComputerSetupScreen(k.chatId, back = go.leave(k), openChat = go::chat) }
}

/** AI chats: the same screens signed in and signed out. */
private fun EntryProviderScope<NavKey>.agentEntries(go: Navigator) {
  entry<AgentRoomsKey> { k -> AgentRoomsScreen(open = go::open, back = go.leave(k)) }
  entry<AgentRoomKey> { k -> AgentRoomScreen(k.key, back = go.leave(k)) }
  entry<AgentJoinKey> { k ->
    val container = LocalContext.current.app.container
    val link by container.pendingAgentLink.collectAsStateWithLifecycle()
    val one = latest(link)
    if (one == null) Gone(go, k) else AgentJoinScreen(
      one, back = { container.pendingAgentLink.value = null; go.leave(k)() },
      joined = { roomKey -> container.pendingAgentLink.value = null; go.replace(k, AgentRoomKey(roomKey)) },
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
private fun Gone(go: Navigator, k: NavKey) = LaunchedEffect(Unit) { go.leave(k)() }

/** A short slide with a fade; the reverse on the way back. Nothing moves with reduced motion. */
@Composable
private fun screenChange(forward: Boolean): ContentTransform {
  if (Motion.reduced) return EnterTransition.None togetherWith ExitTransition.None
  val slide = tween<androidx.compose.ui.unit.IntOffset>(Motion.SCREEN, easing = Motion.easing)
  val way = if (forward) 1 else -1
  return (slideInHorizontally(slide) { way * it / 8 } + fadeIn(tween(Motion.STANDARD))) togetherWith
    (slideOutHorizontally(slide) { -way * it / 8 } + fadeOut(tween(Motion.QUICK)))
}
