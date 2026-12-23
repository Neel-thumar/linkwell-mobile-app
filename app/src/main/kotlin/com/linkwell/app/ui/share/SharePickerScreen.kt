package com.linkwell.app.ui.share

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.SHARED_CUT
import com.linkwell.app.ShareContent
import com.linkwell.app.app
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.chats.ChatLine
import com.linkwell.app.ui.chats.Face
import com.linkwell.app.ui.chats.FaceAvatar
import com.linkwell.app.ui.chats.HomeModel
import com.linkwell.app.ui.chats.named
import com.linkwell.app.ui.components.AvatarKind
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwRow
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.LwTopBar
import com.linkwell.app.ui.components.SearchField
import com.linkwell.app.ui.components.listPadding
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.launch

/**
 * Pick a chat for shared or forwarded text. The text becomes the chat's draft (added to any existing draft), so the person still sees
 * and sends it: nothing goes out unseen. Forwarding from a chat also offers other apps, as the last row.
 */
@Composable
fun SharePickerScreen(content: ShareContent, back: () -> Unit, picked: (String) -> Unit) {
  val context = LocalContext.current
  val dao = context.app.container.db.chats()
  val model = viewModel { HomeModel(context.applicationContext) }
  val state by model.state.collectAsStateWithLifecycle()
  val faces = model.faces.collectAsStateWithLifecycle()
  val usable = remember(state) { state.all?.filter { it.canWrite } }
  val scope = rememberCoroutineScope()
  val once = remember { booleanArrayOf(false) }
  SharePickerContent(
    content.text, content.forward, usable, faces, back, cut = content.cut,
    pick = { line ->
      if (!once[0]) {
        once[0] = true
        // First the draft, then the chat: opened too early, it would show the old one.
        scope.launch { dao.updatePrefs(line.id) { it.copy(draft = joinDraft(it.draft, content.text)) }; picked(line.id) }
      }
    },
    otherApp = { sendToOtherApp(context, content.text); back() },
  )
}

private val ChatLine.canWrite get() = !gone && !readOnly && !locked && !waiting

internal fun joinDraft(old: String?, text: String): String = listOfNotNull(old?.takeIf { it.isNotBlank() }, text).joinToString("\n")

private fun sendToOtherApp(context: Context, text: String) {
  runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
}

/** [chats] null = still reading them. */
@Composable
internal fun SharePickerContent(
  text: String, forward: Boolean, chats: List<ChatLine>?, faces: State<Map<String, Face>>, back: () -> Unit, pick: (ChatLine) -> Unit, otherApp: () -> Unit, cut: Boolean = false,
) = LwScreen(scroll = false, top = { LwTopBar(if (forward) "Forward to" else "Send to", back, subtitle = "You can change the text before you send it.") }) {
  var query by rememberSaveable { mutableStateOf("") }
  val shown = remember(chats, query) { chats?.named(query) }
  val c = LinkWellTheme.colors
  Column(Modifier.padding(horizontal = Space.gutter).padding(bottom = Space.s)) {
    Text(
      text, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = c.ink,
      modifier = Modifier.fillMaxWidth().padding(bottom = Space.m).clip(Corners.card).background(c.sunken).padding(Space.l),
    )
    if (cut) Text(SHARED_CUT, style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.padding(bottom = Space.m))
    if (!chats.isNullOrEmpty()) SearchField(query, { query = it }, "Search")
  }
  LazyColumn(Modifier.weight(1f), contentPadding = listPadding()) {
    items(shown.orEmpty(), key = { it.id }, contentType = { "chat" }) { line ->
      LwRow(line.title, leading = { FaceAvatar(line.id, line.title, line.kind, faces, online = false) }) { pick(line) }
    }
    if (shown?.isEmpty() == true) item(key = "none", contentType = "words") {
      Text(
        if (chats.isNullOrEmpty()) "You have no chats to send this to yet." else "No chat with this name.", style = MaterialTheme.typography.bodyLarge, color = c.inkSoft,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(Space.xxl),
      )
    }
    if (forward && query.isBlank()) item(key = "other", contentType = "other") {
      LwRow("Another app", leading = { Box(Modifier.size(Sizes.avatarRow), contentAlignment = Alignment.Center) { Icon(LwIcons.Share, null, Modifier.size(Sizes.icon), tint = c.inkSoft) } }, onClick = otherApp)
    }
  }
}

private val sample = listOf(
  ChatLine("1", "Aunt Meena", "", "", AvatarKind.Person), ChatLine("2", "Priya Shah", "", "", AvatarKind.Person), ChatLine("3", "Goa trip", "", "", AvatarKind.Group),
)
@Composable private fun Sample() = SharePickerContent("The train leaves at 7 from platform 4. Please be there by half past six, and bring the tickets I sent you last week.", true, sample, remember { mutableStateOf(emptyMap()) }, {}, {}, {})
@Preview(widthDp = 360, heightDp = 640) @Composable fun ShareLight() = LinkWellTheme(false, true) { Sample() }
@Preview(widthDp = 360, heightDp = 640) @Composable fun ShareDark() = LinkWellTheme(true, true) { Sample() }
@Preview(widthDp = 360, heightDp = 800, fontScale = 2f) @Composable fun ShareBig() = LinkWellTheme(false, true) { Sample() }
