package com.linkwell.app.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.ui.common.ImageSizes
import com.linkwell.app.ui.common.rememberCachedImage
import com.linkwell.app.ui.common.rememberCachedThumb
import com.linkwell.app.ui.components.FileTile
import com.linkwell.app.ui.components.MediaFrame
import com.linkwell.app.ui.components.Transfer
import com.linkwell.app.ui.components.VoiceBar
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Attachment
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** A picture file scaled to about [maxSide] px, from the shared cache. */
@Composable
fun rememberFileImage(path: String?, maxSide: Int): ImageBitmap? = rememberCachedImage(path, maxSide)

/** What the row shows of a file on its way. [waiting]: my message waits for the connection, nothing moves yet. */
@Composable
internal fun transferOf(a: Attachment, waiting: Boolean): Transfer = when (a.state) {
  AttState.READY -> Transfer.Ready
  AttState.UPLOADING -> if (waiting) Transfer.Ready else Transfer.Moving(sending = true)
  AttState.DOWNLOADING -> Transfer.Moving()
  AttState.REMOTE -> Transfer.ToDownload(sizeWords(a.size))
  AttState.FAILED -> Transfer.Failed
  AttState.EXPIRED -> Transfer.Expired
}

@Composable
private fun sizeWords(bytes: Long): String {
  val context = LocalContext.current
  return remember(bytes) { FileActions.sizeText(context, bytes) }
}

private fun ratioOf(a: Attachment) = if (a.width > 0 && a.height > 0) a.width.toFloat() / a.height else 1.33f

/** Upright pictures are narrower, so they do not fill the screen. */
internal fun photoWidth(a: Attachment): Dp = if (ratioOf(a) < 0.9f) 210.dp else 272.dp

@Composable
internal fun PhotoContent(a: Attachment, label: String, waiting: Boolean, onTap: () -> Unit) {
  // Previews have no app container.
  val here = a.path.takeIf { a.state == AttState.READY || a.state == AttState.UPLOADING || a.state == AttState.FAILED }
  val inPreview = LocalInspectionMode.current
  val full = if (inPreview) null else rememberCachedImage(here, ImageSizes.BUBBLE)
  val thumb = if (inPreview || full != null) null else rememberCachedThumb(a.messageLocalId, a.thumb)
  MediaFrame(label, ratioOf(a), transferOf(a, waiting), Modifier.width(photoWidth(a)), onClick = onTap) {
    (full ?: thumb)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
  }
}

/** Only the row that plays follows the player, which ticks several times a second. */
@Composable
internal fun VoiceContent(a: Attachment, mine: Boolean, waiting: Boolean, onTap: () -> Unit) {
  // My own recording can be heard while it is on its way.
  val transfer = if (mine && a.path != null && a.state != AttState.FAILED) Transfer.Ready else transferOf(a, waiting)
  val active by remember(a.messageLocalId) { VoicePlayer.state.map { it.id == a.messageLocalId }.distinctUntilChanged() }
    .collectAsStateWithLifecycle(VoicePlayer.state.value.id == a.messageLocalId)
  if (active) PlayingVoice(a, mine, transfer, onTap)
  else VoiceBar(mine, transfer, playing = false, progress = 0f, time = remember(a.durationMs) { clock(a.durationMs) }, onTap = onTap)
}

@Composable
private fun PlayingVoice(a: Attachment, mine: Boolean, transfer: Transfer, onTap: () -> Unit) {
  val play by VoicePlayer.state.collectAsStateWithLifecycle()
  val total = if (play.durationMs > 0) play.durationMs else a.durationMs
  VoiceBar(
    mine, transfer, playing = play.playing, progress = if (total > 0) play.positionMs.toFloat() / total else 0f,
    time = clock(play.positionMs) + " / " + clock(total), onTap = onTap,
  )
}

@Composable
internal fun FileContent(a: Attachment, mine: Boolean, waiting: Boolean, onTap: () -> Unit) {
  val size = sizeWords(a.size)
  val detail = when (a.state) {
    AttState.READY -> fileKind(a.name)?.let { "$it · $size" } ?: size
    AttState.UPLOADING -> if (waiting) size else "$size · sending"
    AttState.DOWNLOADING -> "$size · downloading"
    AttState.REMOTE -> "$size · tap to download"
    AttState.FAILED -> "$size · tap to try again"
    AttState.EXPIRED -> "No longer available"
  }
  FileTile(a.name.ifBlank { "File" }, detail, mine, transferOf(a, waiting), onTap)
}

/** "PDF" from "Tickets.pdf"; null without a usual ending. */
internal fun fileKind(name: String): String? = name.substringAfterLast('.', "").takeIf { it.length in 1..5 }?.uppercase()
