package com.linkwell.app.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.MediaKey
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.core.chat.Attachment
import kotlinx.coroutines.flow.map

/** Everything shared in one chat that is on this phone: a photo grid, and a list of files and voice messages. */
@Composable
fun MediaFilesScreen(chatId: String, open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val dao = context.app.container.db.chats()
  val all by remember(chatId) { dao.readyAttachments(chatId).map { l -> l.map { it.toModel() } } }.collectAsStateWithLifecycle(emptyList())
  val photos = all.filter { it.isImage }
  val files = all.filterNot { it.isImage }
  var tab by remember { mutableIntStateOf(0) }

  Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    ScreenHeader("Media and files", back, subtitle = "${photos.size} photos · ${files.size} files on this phone")
    PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
      Tab(tab == 0, { tab = 0 }, text = { Text("Photos") })
      Tab(tab == 1, { tab = 1 }, text = { Text("Files and voice") })
    }
    if (tab == 0) {
      if (photos.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState("No photos yet", "Photos shared in this chat show up here once they are on your phone.")
      } else LazyVerticalGrid(
        GridCells.Fixed(3), contentPadding = PaddingValues(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        items(photos, key = { it.messageLocalId }) { a ->
          val img = rememberFileImage(a.path, 360)
          Box(
            Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant)
              .clickable { open(MediaKey(chatId, a.messageLocalId)) },
          ) { img?.let { Image(it, a.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
        }
      }
    } else {
      if (files.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState("No files yet", "Documents and voice messages from this chat show up here.")
      } else LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        items(files, key = { it.messageLocalId }) { a -> FileRow(a) }
      }
    }
  }
}

@Composable
private fun FileRow(a: Attachment) {
  val context = LocalContext.current
  Row(
    Modifier.fillMaxWidth().clickable {
      if (a.isAudio) a.path?.let { VoicePlayer.toggle(a.messageLocalId, it) } else FileActions.open(context, a)
    }.padding(horizontal = 20.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
      contentAlignment = Alignment.Center,
    ) { Icon(if (a.isAudio) LwIcons.Mic else LwIcons.FileDoc, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Text(if (a.isAudio) "Voice message" else a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(
        FileActions.sizeText(context, a.size) + if (a.isAudio) " · " + clock(a.durationMs) else "",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Icon(LwIcons.Share, "Share", Modifier.size(20.dp).clickable { FileActions.share(context, a, null) }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}
