package com.linkwell.app.ui.chat

import android.content.ClipData
import android.content.ClipDescription
import android.os.PersistableBundle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.AppContainer
import com.linkwell.app.ChatCodeKey
import com.linkwell.app.Session
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.sync.Connection
import com.linkwell.app.ui.auth.rememberAccountGate
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.ButtonStack
import com.linkwell.app.ui.components.ConfirmDialog
import com.linkwell.app.ui.components.InputDialog
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.PageIntro
import com.linkwell.app.ui.components.SettingItem
import com.linkwell.app.ui.components.SettingSection
import com.linkwell.app.ui.components.SlowNote
import com.linkwell.app.ui.qr.rememberCodeScanner
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.MonoStyle
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.account.ChatRole
import com.linkwell.core.crypto.Enc1Key
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** This phone's keys against the one the hub says the chat uses. */
internal enum class KeyMatch {
  Fine,
  /** Someone made a key this phone does not have: new messages stay locked here. */
  NewerElsewhere,
  /** This phone writes with another key than the one the chat uses, which it does have. */
  WritesWithAnother,
}

/** [mine]: ids of this phone's keys, the one in use first. [hub] null = the hub does not say. */
internal fun keyMatch(mine: List<String>, hub: String?): KeyMatch = when {
  hub == null || mine.isEmpty() || mine.first() == hub -> KeyMatch.Fine
  hub in mine -> KeyMatch.WritesWithAnother
  else -> KeyMatch.NewerElsewhere
}

/** The id of the key [chatId] uses, as published by whoever made it. Never the key. */
internal suspend fun hubKeyId(session: Session, chatId: String): String? = session.hub.session().channels.firstOrNull { it.id == chatId }?.keyId

/**
 * May this phone make a new key? Where the hub names the chat's key, only its owner can publish a new one; a key made by anybody
 * else is not adopted by those who scan its code, and people would lock each other out.
 */
// TODO(merge): use container.canMakeKey(chatId) from the core agent instead of this function.
private suspend fun mayMakeKey(container: AppContainer, session: Session, chatId: String, connected: Boolean): Boolean =
  !session.caps.keyId || (connected && container.chatRole(chatId) == ChatRole.OWNER)

/** Publishes the new key's id first and checks that it arrived, so after any failure the old key is still the chat's key everywhere. */
private suspend fun makeKey(container: AppContainer, session: Session, chatId: String) {
  val fresh = Enc1Key.generate()
  if (session.caps.keyId) {
    val before = hubKeyId(session, chatId) ?: container.keys.key(chatId)?.keyId
    session.flows.publishKeyId(chatId, fresh.keyId) // best effort: it does not say whether it worked
    if (runCatching { hubKeyId(session, chatId) }.getOrNull() != fresh.keyId) {
      before?.let { session.flows.publishKeyId(chatId, it) }
      error("The new key was not published")
    }
  }
  session.engine.changeKey(chatId, fresh)
}

internal data class ChatPrivacyState(
  val encrypted: Boolean = true,
  /** Ids of this phone's keys, the one in use first. Empty = this phone can't open the chat. */
  val keys: List<String> = emptyList(),
  val match: KeyMatch = KeyMatch.Fine,
  val someLocked: Boolean = false,
  val advanced: Boolean = false,
  /** The key itself, only while it is shown. */
  val shownKey: String? = null,
  /** Null = not known yet. */
  val mayMakeKey: Boolean? = null,
  val making: Boolean = false,
  val saving: Boolean = false,
  /** Local data is read. */
  val ready: Boolean = true,
)

internal class ChatPrivacyEvents(
  val back: () -> Unit = {}, val scan: () -> Unit = {}, val advanced: () -> Unit = {}, val show: () -> Unit = {}, val copy: () -> Unit = {}, val enter: () -> Unit = {}, val make: () -> Unit = {},
)

/**
 * Privacy of one chat in plain words; behind "Advanced" the complete key tools. Why they exist: a computer or another person may need
 * the key by hand, and a leaked key must be replaceable. Old keys stay on this phone so past messages stay readable.
 * [enterKey]: come straight to "Type a chat key".
 */
@Composable
fun ChatPrivacyScreen(chatId: String, enterKey: Boolean, open: (NavKey) -> Unit, back: () -> Unit) {
  val app = LocalContext.current.app
  val container = app.container
  val session = container.session.collectAsStateWithLifecycle().value ?: return
  val chat by remember(chatId) { container.db.chats().chatFlow(chatId).map { it?.toModel() } }.collectAsStateWithLifecycle(null)
  val keyVersion by container.keys.version.collectAsStateWithLifecycle()
  val connection by app.sync.connection.collectAsStateWithLifecycle()
  val connected = connection == Connection.CONNECTED
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val withAccount = rememberAccountGate(snackbar)
  // Asks "Chat with …?" first: the scanned code may be of another chat. A chat I am in just opens, unlocked.
  val scan = rememberCodeScanner(snackbar)
  val clipboard = LocalClipboard.current
  val scope = rememberCoroutineScope()

  var advanced by rememberSaveable { mutableStateOf(enterKey) }
  // Keys only in plain memory, and shown only while this screen is in front.
  var keys by remember { mutableStateOf<List<Enc1Key>?>(null) }
  var reveal by remember { mutableStateOf(false) }
  LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { reveal = false }
  var locked by remember { mutableStateOf(false) }
  LaunchedEffect(chatId, keyVersion, runner.busy) {
    keys = container.keys.history(chatId)
    locked = withContext(Dispatchers.IO) { container.store.lockedMessages(chatId).isNotEmpty() }
  }
  var hubKey by remember { mutableStateOf<String?>(null) }
  var mayMake by remember { mutableStateOf<Boolean?>(null) }
  LaunchedEffect(chatId, keyVersion, connected) {
    withContext(Dispatchers.IO) {
      mayMake = runCatching { mayMakeKey(container, session, chatId, connected) }.getOrDefault(false)
      if (session.caps.keyId) runCatching { hubKeyId(session, chatId) }.onSuccess { hubKey = it }
    }
  }

  var typing by rememberSaveable { mutableStateOf(enterKey) }
  var confirmNew by remember { mutableStateOf(false) }
  // After a new key straight to the code others scan. Done here so it does not happen after the person went elsewhere.
  var made by remember { mutableStateOf(false) }
  LaunchedEffect(made) { if (made) { made = false; open(ChatCodeKey(chatId, justMade = true)) } }

  val ids = keys.orEmpty().map { it.keyId }
  val state = ChatPrivacyState(
    encrypted = chat?.encrypted != false, keys = ids, match = keyMatch(ids, hubKey), someLocked = locked, advanced = advanced, shownKey = if (reveal) keys?.firstOrNull()?.encoded else null,
    mayMakeKey = mayMake, making = runner.isBusy("make"), saving = runner.isBusy("save"), ready = keys != null && chat != null,
  )
  ChatPrivacyContent(state, snackbar, ChatPrivacyEvents(
    back = back, scan = scan, advanced = { advanced = !advanced; reveal = false }, show = { reveal = !reveal },
    copy = {
      keys?.firstOrNull()?.let { key ->
        scope.launch {
          val clip = ClipData.newPlainText("Chat key", key.encoded)
          clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
          clipboard.setClipEntry(ClipEntry(clip))
          snackbar.showSnackbar("Key copied. Clear your clipboard after use.")
        }
      }
    },
    enter = { typing = true }, make = { withAccount { confirmNew = true } },
  ))

  if (typing) InputDialog(
    "Type a chat key", "Chat key", "Use this key", { typing = false }, body = "43 letters and numbers, from someone in this chat. Keys this phone already has are kept.",
    maxLength = 64, mono = true, check = { if (Enc1Key.parse(it) == null) "This isn't a chat key. Check that nothing is missing." else null },
  ) { text ->
    val key = Enc1Key.parse(text) ?: return@InputDialog
    var left = 0
    runner.run(tag = "save", onDone = { snackbar.showSnackbar(if (left > 0) "Key saved. Some older messages can't be opened on this phone." else "Key saved") }) { left = session.engine.changeKey(chatId, key) }
  }
  if (confirmNew) ConfirmDialog("Make a new chat key?", "Others can't open new messages until they scan the new code.", "Make new key", { confirmNew = false }) {
    runner.run(
      tag = "make", onDone = { made = true },
      onError = { scope.launch { snackbar.showSnackbar("Couldn't make a new key. Nothing changed: the old key still works.") }; true },
    ) { makeKey(container, session, chatId) }
  }
}

@Composable
internal fun ChatPrivacyContent(s: ChatPrivacyState, snackbar: SnackbarHostState, on: ChatPrivacyEvents) = LwScreen(title = "Privacy", back = on.back, snackbar = snackbar) {
  if (!s.ready) return@LwScreen
  val hasKey = s.keys.isNotEmpty()
  if (!s.encrypted) {
    PageIntro("Not private", "LinkWell can read the messages in this chat. Don't write anything secret here.")
    return@LwScreen
  }
  if (hasKey) {
    PageIntro("Only people in this chat can read it", "The technical name for this is end-to-end encryption.")
    when {
      s.match == KeyMatch.NewerElsewhere -> Notice(
        "Ask someone in this chat to open it, tap the name, then Show code.", title = "The code of this chat changed", icon = LwIcons.Warning, action = "Scan the new code", onAction = on.scan,
      )
      s.someLocked -> Notice("Some older messages can't be opened on this phone.")
    }
  } else {
    PageIntro("This phone can't open this chat yet", "Ask someone in this chat to open it, tap the name, then Show code. Scan that code here.")
    ButtonStack(Modifier.padding(horizontal = Space.gutter)) {
      LwButton("Scan code", on.scan, Modifier.fillMaxWidth(), icon = LwIcons.Scan)
      LwButton("Type a chat key", on.enter, Modifier.fillMaxWidth(), ButtonKind.Secondary, busy = s.saving)
    }
  }

  SettingSection("Stays between you") {
    Fact(LwIcons.LockOutline, "Your messages, photos, files and voice messages")
    Fact(LwIcons.Call, "Calls: they go straight from phone to phone")
  }
  SettingSection("LinkWell can see") {
    Fact(LwIcons.Group, "Who is in this chat, and the name a group started with")
    Fact(LwIcons.Schedule, "When someone writes, reads or calls, and how big a file is")
    Fact(LwIcons.Person, "Your name, your profile photo and when you were online")
  }

  SettingItem(
    "Advanced", LwIcons.Advanced, Modifier.padding(top = Space.l), detail = "The chat key: see it, type one in or make a new one", onClick = on.advanced,
    trailing = { Icon(if (s.advanced) LwIcons.ArrowUp else LwIcons.ArrowDown, if (s.advanced) "Open" else "Closed", tint = LinkWellTheme.colors.inkSoft) },
  )
  AnimatedVisibility(s.advanced, enter = Motion.expand(), exit = Motion.collapse()) { KeyTools(s, on) }
}

@Composable
private fun KeyTools(s: ChatPrivacyState, on: ChatPrivacyEvents) = Column {
  val c = LinkWellTheme.colors
  Say("Everyone in this chat, and every computer, uses the same chat key. It is part of the code you show. Never send it in a message.")
  if (s.match == KeyMatch.WritesWithAnother) Notice("This phone writes with another key than the chat uses. Others may not be able to open your messages.", icon = LwIcons.Warning)
  if (s.keys.isNotEmpty()) {
    SettingItem(if (s.shownKey != null) "Hide key" else "Show key", if (s.shownKey != null) LwIcons.VisibilityOff else LwIcons.Visibility, detail = "Anyone who sees it can read this chat", onClick = on.show)
    s.shownKey?.let {
      Text(it, style = MonoStyle, color = c.ink, modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.xs).background(c.sunken, Corners.control).padding(Space.l))
    }
    SettingItem("Copy key", LwIcons.Copy, detail = "Hidden from the clipboard preview", onClick = on.copy)
  }
  SettingItem("Type a chat key", LwIcons.Keyboard, detail = "When you can't scan the code", busy = s.saving, onClick = on.enter)
  when (s.mayMakeKey) {
    true -> {
      SettingItem("Make a new chat key", LwIcons.Key, detail = "If someone has the key who shouldn't. Everyone else has to scan the new code, and computers need the new key.", danger = true, busy = s.making, onClick = on.make)
      SlowNote(s.making, Modifier.padding(horizontal = Space.gutter))
    }
    false -> Say("Only the person who made this chat can make a new key, and only while connected.")
    null -> Unit
  }
  if (s.keys.isNotEmpty()) SettingSection("Keys on this phone") {
    s.keys.forEachIndexed { i, id ->
      Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.xs)) {
        Text(id, style = MonoStyle, color = c.ink)
        Text(if (i == 0) "In use now" else "Older: opens earlier messages", style = MaterialTheme.typography.bodySmall, color = c.inkSoft)
      }
    }
  }
}

@Composable
private fun Say(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.inkSoft, modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.s))

@Composable
private fun Fact(icon: Painter, text: String) = Row(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
  Icon(icon, null, Modifier.size(Sizes.icon), tint = LinkWellTheme.colors.inkSoft)
  Text(text, style = MaterialTheme.typography.bodyLarge, color = LinkWellTheme.colors.ink, modifier = Modifier.weight(1f))
}
