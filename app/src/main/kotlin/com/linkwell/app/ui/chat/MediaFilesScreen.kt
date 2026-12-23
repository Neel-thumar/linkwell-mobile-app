package com.linkwell.app.ui.chat

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.MediaKey
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.ImageSizes
import com.linkwell.app.ui.common.clock
import com.linkwell.app.ui.common.rememberCachedImage
import com.linkwell.app.ui.common.sizeText
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.FilterToggle
import com.linkwell.app.ui.components.LwIconButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwRow
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.listPadding
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.chat.Attachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal class SharedItems(val photos: List<Attachment>, val files: List<Attachment>)

/** Everything shared in one chat that is on this phone, newest first: a photo grid, or a list of files and voice messages. */
@Composable
fun MediaFilesScreen(chatId: String, open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val dao = context.app.container.db.chats()
  val items by remember(chatId) {
    dao.readyAttachments(chatId).map { l -> l.map { it.toModel() }.partition { it.isImage }.let { (p, f) -> SharedItems(p, f) } }.flowOn(Dispatchers.Default)
  }.collectAsStateWithLifecycle(null)
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  // Changes when a voice message starts, stops or pauses, not with every tick of its position.
  val playing by remember { VoicePlayer.state.map { s -> s.id.takeIf { s.playing } }.distinctUntilChanged() }.collectAsStateWithLifecycle(null)
  MediaFilesContent(
    items, playing, snackbar, back, onPhoto = { open(MediaKey(chatId, it.messageLocalId)) },
    onFile = { a ->
      if (a.isAudio) a.path?.let { VoicePlayer.toggle(a.messageLocalId, it) }
      else if (!FileActions.open(context, a)) scope.launch { snackbar.showSnackbar("No app on this phone can open this file.") }
    },
    onShare = { FileActions.share(context, it, null) },
  ) { rememberCachedImage(it.path, ImageSizes.GRID) }
}

/** [picture] is a slot, so previews need no files. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaFilesContent(
  items: SharedItems?, playing: String?, snackbar: SnackbarHostState, back: () -> Unit, onPhoto: (Attachment) -> Unit, onFile: (Attachment) -> Unit, onShare: (Attachment) -> Unit,
  startWithFiles: Boolean = false, picture: @Composable (Attachment) -> ImageBitmap?,
) {
  // Null until chosen: then the kind that has something is shown first.
  var chosen by rememberSaveable { mutableStateOf<Boolean?>(null) }
  LwScreen(title = "Photos and files", back = back, snackbar = snackbar, scroll = false) {
    if (items == null) return@LwScreen
    if (items.photos.isEmpty() && items.files.isEmpty()) {
      Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { EmptyState("No photos or files yet", "What you share in this chat shows up here once it is on this phone.") }
      return@LwScreen
    }
    val files = chosen ?: (startWithFiles || items.photos.isEmpty())
    FlowRow(Modifier.padding(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
      FilterToggle("Photos (${items.photos.size})", !files, { chosen = false })
      FilterToggle("Files and voice (${items.files.size})", files, { chosen = true })
    }
    if (!files) {
      if (items.photos.isEmpty()) NothingHere("No photos yet", "Photos from this chat show up here.")
      else LazyVerticalGrid(
        GridCells.Adaptive(110.dp), Modifier.weight(1f).padding(top = Space.s), contentPadding = listPadding(),
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        itemsIndexed(items.photos, key = { _, a -> a.messageLocalId }, contentType = { _, _ -> "photo" }) { i, a ->
          val img = picture(a)
          Box(
            Modifier.aspectRatio(1f).background(LinkWellTheme.colors.sunken).clickable(role = Role.Image, onClickLabel = "Open") { onPhoto(a) }
              .semantics { contentDescription = "Photo ${i + 1} of ${items.photos.size}" },
          ) { img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
        }
      }
    } else {
      if (items.files.isEmpty()) NothingHere("No files yet", "Files and voice messages from this chat show up here.")
      else LazyColumn(Modifier.weight(1f), contentPadding = listPadding(top = Space.s)) {
        items(items.files, key = { it.messageLocalId }, contentType = { "file" }) { a -> FileRow(a, a.messageLocalId == playing, { onFile(a) }, { onShare(a) }) }
      }
    }
  }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.NothingHere(title: String, body: String) =
  Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { EmptyState(title, body) }

@Composable
private fun FileRow(a: Attachment, playing: Boolean, onClick: () -> Unit, onShare: () -> Unit) {
  val c = LinkWellTheme.colors
  LwRow(
    if (a.isAudio) "Voice message" else a.name.ifBlank { "File" }, fileDetail(LocalContext.current, a), onClick = onClick,
    leading = {
      Box(Modifier.size(44.dp).background(c.sunken, Corners.control), contentAlignment = Alignment.Center) {
        Icon(
          when { !a.isAudio -> LwIcons.FileDoc; playing -> LwIcons.Pause; else -> LwIcons.Play }, if (!a.isAudio) null else if (playing) "Pause" else "Play",
          Modifier.size(Sizes.icon), tint = c.ink,
        )
      }
    },
    trailing = { LwIconButton(LwIcons.Share, if (a.isAudio) "Share voice message" else "Share ${a.name}", onShare, tint = c.inkSoft) },
  )
}

/** "PDF · 2.4 MB", "0:14 · 58 kB". */
internal fun fileDetail(context: Context, a: Attachment): String =
  listOfNotNull(if (a.isAudio) clock(a.durationMs) else fileKind(a.name), sizeText(context, a.size)).joinToString(" · ")

/** The ending of a file name as people know it ("PDF"); null when there is none that reads like one. */
internal fun fileKind(name: String): String? = name.substringAfterLast('.', "").takeIf { e -> e.length in 1..5 && e.all { it.isLetterOrDigit() } }?.uppercase()
