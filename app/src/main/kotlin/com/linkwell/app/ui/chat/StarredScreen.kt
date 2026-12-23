package com.linkwell.app.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ChatKey
import com.linkwell.app.app
import com.linkwell.app.data.db.ChatDao
import com.linkwell.app.data.db.SearchHit
import com.linkwell.app.data.db.StarredEntity
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.LwIconButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwRow
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.listPadding
import com.linkwell.app.ui.components.offerUndo
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Sizes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** One starred message as it is listed. [title]: who said it, and in which chat when the list has several. */
internal data class StarredRow(val localId: String, val chatId: String, val sender: String, val title: String, val text: String, val time: String)

internal fun starredRow(hit: SearchHit, oneChat: Boolean, media: String?): StarredRow {
  val who = if (hit.mine) "You" else hit.senderName
  return StarredRow(
    hit.localId, hit.chatId, hit.senderName, if (oneChat || who == hit.chatTitle) who else "$who · ${hit.chatTitle}",
    listOfNotNull(media, hit.body.takeIf { it.isNotBlank() }).joinToString(" · ").ifEmpty { "Message" }, shortTime(hit.createdAt),
  )
}

/** What a photo, voice message or file was, by message. */
private suspend fun mediaWords(dao: ChatDao, hits: List<SearchHit>): Map<String, String> =
  hits.map { it.localId }.chunked(900).flatMap { dao.attachmentsOf(it) }.associate { it.messageLocalId to it.toModel().preview }

/** Starred messages of one chat ([chatId]) or of every chat (null). Tap to jump to the message. */
@Composable
fun StarredScreen(chatId: String?, open: (NavKey) -> Unit, back: () -> Unit) {
  val dao = LocalContext.current.app.container.db.chats()
  val list by remember(chatId) {
    dao.starred(chatId).map { hits -> mediaWords(dao, hits).let { media -> hits.map { starredRow(it, chatId != null, media[it.localId]) } } }.flowOn(Dispatchers.Default)
  }.collectAsStateWithLifecycle(null)
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  StarredContent(list, snackbar, back, onOpen = { open(ChatKey(it.chatId, focus = it.localId)) }, onUnstar = { row ->
    AppScope.launch { dao.unstar(row.localId) }
    scope.launch { if (snackbar.offerUndo("Star removed")) AppScope.launch { dao.star(StarredEntity(row.localId, row.chatId, System.currentTimeMillis())) } }
  })
}

@Composable
internal fun StarredContent(list: List<StarredRow>?, snackbar: SnackbarHostState, back: () -> Unit, onOpen: (StarredRow) -> Unit, onUnstar: (StarredRow) -> Unit) =
  LwScreen(title = "Starred messages", back = back, snackbar = snackbar, scroll = false) {
    if (list == null) return@LwScreen
    if (list.isEmpty()) {
      Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { EmptyState("Nothing starred yet", "In a chat, press and hold a message, then tap Star. You find it here again.") }
      return@LwScreen
    }
    val still = Motion.reduced
    LazyColumn(Modifier.weight(1f), contentPadding = listPadding()) {
      items(list, key = { it.localId }, contentType = { "starred" }) { row ->
        LwRow(
          row.title, if (still) Modifier else Modifier.animateItem(), AnnotatedString(row.text), subtitleLines = 4, meta = row.time,
          leading = { Avatar(row.sender, Sizes.avatarSmall) }, onClick = { onOpen(row) },
          trailing = { LwIconButton(LwIcons.StarFill, "Remove star", { onUnstar(row) }, tint = LinkWellTheme.colors.accent) },
        )
      }
    }
  }
