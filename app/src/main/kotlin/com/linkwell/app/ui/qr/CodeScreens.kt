package com.linkwell.app.ui.qr

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.AppContainer
import com.linkwell.app.app
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.clock
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.CodeFrame
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwLink
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.components.Spinner
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LightColors
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.account.ChatCode
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// A code's text holds secrets: it lives in a ViewModel's memory only, is drawn, and is never saved, logged, copied or shared.
// (InviteScreen.kt is the exception: a sign-up link is made to be sent.)

/** What the frame shows. */
internal sealed interface Frame {
  data object Making : Frame
  class Ready(val qr: String) : Frame
  /** [again]: the button that helps. */
  class Problem(val words: String, val again: String = "Try again") : Frame
}

/** Makes a code once and keeps it while the screen exists, also when the phone is turned. */
internal class CodeModel<T : Any>(private val qr: (T) -> String, private val make: suspend () -> T) : ViewModel() {
  var frame by mutableStateOf<Frame>(Frame.Making)
    private set
  var made by mutableStateOf<T?>(null)
    private set
  private var busy = false

  init { load() }

  fun load() {
    if (busy) return
    busy = true
    frame = Frame.Making
    viewModelScope.launch {
      try {
        // Finishes even when the screen is left halfway, so no half-made chat stays behind.
        val m = AppScope.async { make() }.await()
        made = m
        frame = Frame.Ready(qr(m))
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        frame = Frame.Problem(makeError(e))
      } finally {
        busy = false
      }
    }
  }

  fun expire() { frame = Frame.Problem("This code is too old now.", "Make a new code") }
}

/** "Let your friend scan this": reuses or makes the one waiting chat and opens it when the friend joins. Spec 4.2. */
@Composable
fun MyCodeScreen(back: () -> Unit, invite: () -> Unit, joined: (chatId: String) -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val withAccount = rememberAccountGate(snackbar)
  // Only the id: after Android ended the app, look at the same chat again instead of making another code for a friend who already joined.
  var chatId by rememberSaveable { mutableStateOf<String?>(null) }
  val session by container.session.collectAsStateWithLifecycle()
  val model = viewModel(key = "my-code-${session?.identity?.deviceId}") {
    val before = chatId
    CodeModel({ c: ChatCode -> c.qr }) { before?.let { container.codeIfMine(it) } ?: container.directCode() }
  }
  LaunchedEffect(model.made) { model.made?.let { chatId = it.chatId } }
  val friend = rememberFriend(chatId, joined)
  PersonCode(model.frame, model.made?.expiresAt, friend, snackbar, back, invite.takeIf { rememberCanInvite() }) { withAccount { model.load() } }
}

/** The code of [chatId] when it is still there; joining is noticed by watching it. */
private suspend fun AppContainer.codeIfMine(chatId: String): ChatCode? = if (store.chat(chatId)?.gone == false) chatCode(chatId) else null

private class ChatCodeInfo(val code: ChatCode, val title: String, val kind: Kind) {
  enum class Kind {
    /** A two-person chat nobody has joined yet. */
    WAITING,
    /** The other person was in when the screen opened; the code opens the chat on their phone again. Stays open until it is left. */
    PAIR,
    GROUP,
  }
}

/** The code of a chat or group, with "3 people joined" while it is open; **Done** calls [openChat]. Spec 4.4. */
@Composable
fun ChatCodeScreen(chatId: String, back: () -> Unit, invite: () -> Unit, openChat: () -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val withAccount = rememberAccountGate(snackbar)
  val model = viewModel(key = "chat-code-$chatId") { CodeModel({ c: ChatCodeInfo -> c.code.qr }) { container.chatCodeInfo(chatId) } }
  val retry = { withAccount { model.load() } }
  val made = model.made
  val inviteNew = invite.takeIf { rememberCanInvite() }
  when (made?.kind) {
    ChatCodeInfo.Kind.WAITING -> PersonCode(model.frame, made.code.expiresAt, rememberFriend(chatId) { openChat() }, snackbar, back, inviteNew, retry)
    ChatCodeInfo.Kind.PAIR -> PairCode(made.title, model.frame, made.code.expiresAt, snackbar, back, openChat, retry)
    ChatCodeInfo.Kind.GROUP -> {
      var people by remember { mutableStateOf<List<String>?>(null) }
      var newest by remember { mutableStateOf<String?>(null) }
      val haptics = LocalHapticFeedback.current
      WatchJoins(chatId) { now ->
        // Compared with what was on screen, so someone who joined while the phone was asleep is noticed too.
        people?.let { old -> now.lastOrNull { it !in old } }?.let { newest = it; haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
        people = now
      }
      GroupCode(made.title, model.frame, made.code.expiresAt, people?.size, newest, snackbar, back, openChat, inviteNew, retry)
    }
    null -> CodePage("Show this code", null, model.frame, retry, snackbar, back)
  }
}

private suspend fun AppContainer.chatCodeInfo(chatId: String): ChatCodeInfo {
  val s = session.value ?: throw HubException.Unauthorized("Not signed in")
  // A group made a moment ago may not be in the list yet.
  var chat = store.chat(chatId) ?: run { s.engine.refreshChats(); store.chat(chatId) } ?: throw HubException.NotFound("chat")
  if (chat.gone) throw CodeProblem("You're no longer in this chat.")
  if (chat.encrypted && keys.key(chatId) == null) throw CodeProblem("This phone can't open this chat yet, so its code would not work. Show it on a phone that can.")
  if (!chat.gone && s.engine.waitingForOther(chat)) {
    // Someone may have joined unnoticed: then the saved code is used up, and the screen must stay open for them instead of closing at once.
    try { s.engine.refreshDirectTitle(chat) } catch (e: HubException) { /* offline: the saved code still shows */ }
    chat = store.chat(chatId) ?: chat
  }
  val kind = when { !chat.direct -> ChatCodeInfo.Kind.GROUP; s.engine.waitingForOther(chat) -> ChatCodeInfo.Kind.WAITING; else -> ChatCodeInfo.Kind.PAIR }
  return ChatCodeInfo(chatCode(chatId), chat.title, kind)
}

/** [endsAt]: this phone's time. */
private class NewPhoneCode(val qr: String, val leftOut: Int, val endsAt: Long)

/** "Scan with your new phone", countdown, then "Make a new code". Spec 4.8. */
@Composable
fun PhoneCodeScreen(back: () -> Unit) {
  val container = LocalContext.current.app.container
  val snackbar = remember { SnackbarHostState() }
  val withAccount = rememberAccountGate(snackbar)
  val session by container.session.collectAsStateWithLifecycle()
  val model = viewModel(key = "phone-code-${session?.identity?.deviceId}") { CodeModel({ c: NewPhoneCode -> c.qr }) { container.newPhoneCode() } }
  PhoneCodeContent(model.frame, model.made?.leftOut ?: 0, snackbar, back, { withAccount { model.load() } }) {
    model.made?.takeIf { model.frame is Frame.Ready }?.let { Countdown(it.endsAt, model::expire) }
  }
}

private suspend fun AppContainer.newPhoneCode(): NewPhoneCode {
  val s = session.value ?: throw HubException.Unauthorized("Not signed in")
  val code = s.flows.phoneCode("LinkWell · added phone")
  val newestFirst = db.chats().chatRows().first().filter { !it.gone }.sortedByDescending { it.lastAt.orEmpty() }.map { it.id }
  val (qr, leftOut) = fitPhoneCode(code.qr, newestFirst)
  return NewPhoneCode(qr, leftOut, code.expiresAt)
}

// ---- watching ----

/** Tells [onPeople] who else is in [chatId], now and as they come. Asks only while this screen is visible. */
@Composable
private fun WatchJoins(chatId: String, onPeople: (List<String>) -> Unit) {
  val container = LocalContext.current.app.container
  val tell by rememberUpdatedState(onPeople)
  val lifecycle = LocalLifecycleOwner.current
  LaunchedEffect(chatId, lifecycle) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        try {
          container.session.value?.engine?.watchJoins(chatId)?.collect { tell(it.joined) }
        } catch (e: HubException) {
          // Refused (signed out, chat gone): other parts of the app say so. Look again now and then.
        }
        delay(30_000)
      }
    }
  }
}

/** Name of the person who scanned my code, or null. Then says so for a moment and calls [arrived]. */
@Composable
private fun rememberFriend(chatId: String?, arrived: (String) -> Unit): String? {
  var friend by remember(chatId) { mutableStateOf<String?>(null) }
  val go by rememberUpdatedState(arrived)
  val haptics = LocalHapticFeedback.current
  if (chatId != null) {
    if (friend == null) WatchJoins(chatId) { people -> people.firstOrNull()?.let { friend = it } }
    LaunchedEffect(friend) {
      if (friend == null) return@LaunchedEffect
      haptics.performHapticFeedback(HapticFeedbackType.Confirm)
      delay(1_200)
      go(chatId)
    }
  }
  return friend
}

// ---- drawing ----

/** A home without chats shows the button itself, any other home has it one tap away. */
private fun whereToScan(who: String) = "$who LinkWell and ${if (who.endsWith("opens")) "taps" else "tap"} “Scan a code”. If they don't see it, they tap “New chat” first."

/** For the most common dead end: the friend has no account, and this code cannot give one. */
@Composable
private fun NewHere(who: String, invite: (() -> Unit)?) = Column(Modifier.fillMaxWidth().padding(horizontal = Space.xl), horizontalAlignment = Alignment.CenterHorizontally) {
  Text("Is $who new? They need a sign-up link first.", style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.inkSoft, textAlign = TextAlign.Center)
  invite?.let { LwLink("Invite someone new", it) }
}

@Composable
internal fun PersonCode(frame: Frame, expiresAt: Long?, friend: String?, snackbar: SnackbarHostState?, back: () -> Unit, invite: (() -> Unit)?, retry: () -> Unit) =
  CodePage("Let your friend scan this", "Works for one person, ${rememberLasting(expiresAt)}.", frame, retry, snackbar, back) {
    Tell(whereToScan("Your friend opens"))
    if (frame is Frame.Ready) LiveLine(if (friend != null) "$friend joined" else "Waiting for your friend…", done = friend != null)
    NewHere("your friend", invite)
  }

@Composable
internal fun PairCode(name: String, frame: Frame, expiresAt: Long?, snackbar: SnackbarHostState?, back: () -> Unit, done: () -> Unit, retry: () -> Unit) =
  CodePage("Let $name scan this", "It opens this chat on their phone. Works ${rememberLasting(expiresAt)}. Show it only to $name.", frame, retry, snackbar, back, done) {
    Tell(whereToScan("$name opens"))
  }

@Composable
internal fun GroupCode(
  name: String, frame: Frame, expiresAt: Long?, count: Int?, newest: String?, snackbar: SnackbarHostState?, back: () -> Unit, done: () -> Unit, invite: (() -> Unit)?, retry: () -> Unit,
) = CodePage(
  "Scan to join $name", "Anyone who scans this can join, ${rememberLasting(expiresAt)}. Show it only to people you trust.", frame, retry, snackbar, back, done,
) {
  if (frame is Frame.Ready && count != null) LiveLine(joinedLine(count, newest), done = count > 0)
  Tell(whereToScan("Your friends open"))
  NewHere("someone", invite)
}

@Composable
internal fun PhoneCodeContent(frame: Frame, leftOut: Int, snackbar: SnackbarHostState?, back: () -> Unit, retry: () -> Unit, countdown: @Composable () -> Unit) =
  CodePage("Scan with your new phone", "This code opens your chats. Show it to nobody else.", frame, retry, snackbar, back, back) {
    countdown()
    Tell("On the new phone, open LinkWell. Tap “I already use LinkWell”, then “Scan from my other phone”.")
    if (leftOut > 0) Tell("You have many chats, so the newest ones open right away. ${if (leftOut == 1) "One older chat stays" else "$leftOut older chats stay"} locked until you scan that chat's code.")
  }

/** Every code page: what it is, the code, what to say to the other person, [done] at the bottom. [send]: only for a code that may be sent. */
@Composable
internal fun CodePage(
  title: String, body: String?, frame: Frame, retry: () -> Unit, snackbar: SnackbarHostState?, back: () -> Unit, done: (() -> Unit)? = null,
  send: (() -> Unit)? = null, under: @Composable ColumnScope.() -> Unit = {},
) {
  if (frame is Frame.Ready) BrightScreen()
  LwScreen(
    title = "", back = back, closes = true, snackbar = snackbar,
    bottom = done?.let { d ->
      {
        send?.let { LwButton("Send the link", it, Modifier.fillMaxWidth(), icon = LwIcons.Share) }
        LwButton("Done", d, Modifier.fillMaxWidth(), if (send != null || frame is Frame.Problem) ButtonKind.Secondary else ButtonKind.Primary)
      }
    },
  ) {
    PageIntro(title, body)
    Box(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.s), contentAlignment = Alignment.Center) {
      when (frame) {
        // On white in both themes, so the spinner is always the light theme's.
        Frame.Making -> CodeFrame { Spinner(Space.huge, LightColors.accent) }
        is Frame.Ready -> CodeFrame { QrCode(frame.qr) }
        is Frame.Problem -> ProblemFrame(frame, retry)
      }
    }
    SlowNote(busy = frame is Frame.Making, Modifier.padding(horizontal = Space.gutter))
    if (frame !is Frame.Problem) Column(Modifier.fillMaxWidth().padding(top = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s), content = under)
  }
}

/** Takes the code's place; grows with the text instead of keeping the square. */
@Composable
private fun ProblemFrame(p: Frame.Problem, retry: () -> Unit) {
  Column(
    Modifier.widthIn(max = 320.dp).fillMaxWidth().border(1.dp, LinkWellTheme.colors.line, Corners.card).heightIn(min = 260.dp).padding(Space.xl),
    verticalArrangement = Arrangement.spacedBy(Space.xl, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(
      p.words, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.ink, textAlign = TextAlign.Center,
      modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    LwButton(p.again, retry, Modifier.fillMaxWidth())
  }
}

@Composable
internal fun Tell(text: String) = Text(
  text, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.ink, textAlign = TextAlign.Center,
  modifier = Modifier.fillMaxWidth().padding(horizontal = Space.xl),
)

/** What is happening now; read aloud when it changes. */
@Composable
private fun LiveLine(text: String, done: Boolean) {
  val c = LinkWellTheme.colors
  Row(
    Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.s).semantics { liveRegion = LiveRegionMode.Polite },
    horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
  ) {
    if (done) Icon(LwIcons.CheckCircle, null, Modifier.size(Sizes.icon), tint = c.accent) else Icon(LwIcons.Schedule, null, Modifier.size(Sizes.iconSmall), tint = c.inkSoft)
    Text(text, style = if (done) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, color = if (done) c.ink else c.inkSoft, modifier = Modifier.weight(1f, fill = false))
  }
}

@Composable
private fun Countdown(endsAt: Long, onEnd: () -> Unit) {
  val end by rememberUpdatedState(onEnd)
  fun left() = (endsAt - System.currentTimeMillis()).coerceAtLeast(0) / 1000
  val seconds by produceState(left(), endsAt) {
    while (true) {
      value = left()
      if (value == 0L) { end(); break }
      delay(1_000)
    }
  }
  CountdownLine(seconds)
}

@Composable
internal fun CountdownLine(seconds: Long) = Text(
  "Time left: ${clock(seconds * 1000)}", style = MaterialTheme.typography.titleMedium, color = LinkWellTheme.colors.accent, textAlign = TextAlign.Center,
  modifier = Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.s),
)

@Composable
private fun rememberLasting(expiresAt: Long?): String = remember(expiresAt) { lasting(expiresAt, System.currentTimeMillis()) }

/** Full brightness and no sleeping while a code can be scanned; both end when the screen is left or covered. */
@Composable
private fun BrightScreen() {
  val view = LocalView.current
  val window = LocalActivity.current?.window
  LifecycleResumeEffect(window) {
    fun brightness(value: Float) { window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = value } } }
    brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL)
    view.keepScreenOn = true
    onPauseOrDispose {
      brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
      view.keepScreenOn = false
    }
  }
}
