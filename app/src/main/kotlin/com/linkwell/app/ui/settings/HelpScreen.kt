package com.linkwell.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.linkwell.app.app
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.linkwell.app.HelpTopic
import com.linkwell.app.ui.common.TAP_YOU
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*

/** Question and answer paragraphs. True for the app as built: change them together with the app. [alerts]: this server can send notifications. */
private fun help(topic: HelpTopic, alerts: Boolean): Pair<String, List<String>> = when (topic) {
  HelpTopic.Alerts -> if (alerts) "Why don't I get notifications?" to listOf(
    "Look under You, then Notifications. It says whether your phone allows them, and it can send you a test.",
    "Is one chat silent? It may be muted. Press and hold it in your chat list to turn its notifications on.",
    "Some phones stop apps to save battery. Then notifications come late, or only when you open LinkWell. Your messages wait for you.",
    "A notification never says who wrote or what. Open LinkWell to read it.",
  ) else "Why don't I get alerts?" to listOf(
    "LinkWell can't alert you yet. It gets messages only while it is open on your screen.",
    "Nothing is wrong: messages wait for you and appear when you open LinkWell. If a chat gets a very large number while you are away, the oldest ones can be lost.",
    "Calls ring only while LinkWell is open, too.",
  )
  HelpTopic.Codes -> "How do I start a chat?" to listOf(
    "Sit next to your friend. One of you taps “Show my code”, the other “Scan a code”. If you don't see these, tap “New chat” first.",
    "Is your friend new? They need a sign-up link first. Tap “New chat”, then “Invite someone new”. If you don't see that, ask the person who runs LinkWell for a link.",
    "There is no search for people: only someone who scans your code can chat with you.",
    "A code opens the chat, so don't send a picture of it to anyone. A code for one friend works once. A group's code works for everyone who scans it, until it runs out.",
  )
  HelpTopic.Ticks -> "What do the ticks mean?" to listOf(
    "A clock: your message is still on this phone. Keep LinkWell open to send it.",
    "One tick: sent. Two ticks: read. In some other apps two ticks only mean that a message arrived; here they mean that it was read.",
    "To see it in words, press and hold your message.",
  )
  HelpTopic.LostPhone -> "I lost my phone. What now?" to listOf(
    "On another phone with your account, $TAP_YOU, then My phones, and sign the lost phone out. It then stops getting and sending messages.",
    "Chats already on the lost phone stay on it. LinkWell can't delete them from far away. The phone's own lock protects them.",
    "No other phone? Install LinkWell on a new one and sign in with your username and password. Then sign the lost phone out. Your chats stay locked on the new phone until someone in them shows you the chat's code.",
  )
  HelpTopic.Privacy -> "Who can read my messages?" to listOf(
    "In private chats, only the people in the chat. Messages, photos and files are locked on your phone and opened on theirs. This is called end-to-end encryption.",
    "LinkWell can still see who is in a chat with you and when you send something.",
    "LinkWell can read AI chats, and chats marked “Not private”.",
  )
  HelpTopic.Calls -> "Why doesn't a call work?" to listOf(
    if (alerts) "The other phone needs the internet, and notifications turned on for LinkWell. If it doesn't ring, send a message."
    else "Both of you need LinkWell open on the screen. Send a message first and agree on a time.",
    "Calls work in chats of two people, not in groups.",
    "Sound and video go straight from phone to phone. Some networks, often at work or in hotels, block that. Try another Wi-Fi or mobile internet.",
  )
}

/** Six short answers; [topic] starts open and in view. */
@Composable
fun HelpScreen(topic: HelpTopic?, back: () -> Unit) {
  val alerts by LocalContext.current.app.push.available.collectAsStateWithLifecycle()
  HelpContent(topic, alerts, back)
}

@Composable
internal fun HelpContent(topic: HelpTopic?, alerts: Boolean, back: () -> Unit) = LwScreen(title = "Help", back = back) {
  HelpTopic.entries.forEach { t -> Question(t, alerts, startsOpen = t == topic) }
}

@Composable
private fun Question(topic: HelpTopic, alerts: Boolean, startsOpen: Boolean) {
  val c = LinkWellTheme.colors
  val (question, answer) = help(topic, alerts)
  var open by rememberSaveable { mutableStateOf(startsOpen) }
  val view = remember { BringIntoViewRequester() }
  LaunchedEffect(Unit) { if (startsOpen) view.bringIntoView() }
  Column(Modifier.fillMaxWidth().bringIntoViewRequester(view)) {
    Row(
      Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (open) "Close the answer" else "Open the answer") { open = !open }
        .semantics { stateDescription = if (open) "Open" else "Closed" }.heightIn(min = 64.dp).padding(horizontal = Space.gutter, vertical = Space.m),
      verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
      Text(question, style = MaterialTheme.typography.titleMedium, color = c.ink, modifier = Modifier.weight(1f))
      Icon(if (open) LwIcons.ArrowUp else LwIcons.ArrowDown, null, Modifier.size(Sizes.icon), tint = c.inkSoft)
    }
    AnimatedVisibility(open, enter = Motion.expand(), exit = Motion.collapse()) {
      Column(Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        answer.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = c.inkSoft) }
      }
    }
    HorizontalDivider(Modifier.padding(horizontal = Space.gutter), color = c.line)
  }
}
