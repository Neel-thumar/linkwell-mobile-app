package com.linkwell.app.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.ui.common.ImageSizes
import com.linkwell.app.ui.common.clock
import com.linkwell.app.ui.common.rememberCachedImage
import com.linkwell.app.ui.common.rememberCachedThumb
import com.linkwell.app.ui.common.sizeText
import com.linkwell.app.ui.components.FileTile
import com.linkwell.app.ui.components.MediaFrame
import com.linkwell.app.ui.components.Transfer
import com.linkwell.app.ui.components.VoiceBar
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.SendState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map


/** My file on its way. [waiting]: for the connection, nothing moves yet. [cancel] null while that is already being asked. */
@Immutable
internal class Sending(val waiting: Boolean, val progress: Float?, val cancel: (() -> Unit)?)

/** Follows only this file, so a percent more redraws one bubble. Null when nothing is being sent. */
@Composable
internal fun rememberSending(m: ChatMessage, uploads: StateFlow<Map<String, Float>>, stopping: Boolean, cancel: (ChatMessage) -> Unit): Sending? {
  if (!m.mine || m.state != SendState.SENDING) return null
  val first = remember(m.localId, uploads) { uploads.value[m.localId] }
  val progress by remember(m.localId, uploads) { uploads.map { it[m.localId] }.distinctUntilChanged() }.collectAsStateWithLifecycle(first)
  return Sending(m.queued, progress, if (stopping) null else ({ cancel(m) }))
}

/** What the row shows of a file on its way. */
@Composable
internal fun transferOf(a: Attachment, sending: Sending?): Transfer = when (a.state) {
  AttState.READY -> Transfer.Ready
  AttState.UPLOADING -> if (sending?.waiting == true) Transfer.Waiting else Transfer.Moving(sending?.progress, sending = true)
  AttState.DOWNLOADING -> Transfer.Moving()
  AttState.REMOTE -> Transfer.ToDownload(sizeWords(a.size))
  AttState.FAILED -> Transfer.Failed
  AttState.EXPIRED -> Transfer.Expired
}

@Composable
private fun sizeWords(bytes: Long): String {
  val context = LocalContext.current
  return remember(bytes) { sizeText(context, bytes) }
}

private fun ratioOf(a: Attachment) = if (a.width > 0 && a.height > 0) a.width.toFloat() / a.height else 1.33f

/** Upright pictures are narrower, so they do not fill the screen. */
internal fun photoWidth(a: Attachment): Dp = if (ratioOf(a) < 0.9f) 210.dp else 272.dp

@Composable
internal fun PhotoContent(a: Attachment, label: String, sending: Sending?, onTap: () -> Unit) {
  // Previews have no app container.
  val here = a.path.takeIf { a.state == AttState.READY || a.state == AttState.UPLOADING || a.state == AttState.FAILED }
  val inPreview = LocalInspectionMode.current
  val full = if (inPreview) null else rememberCachedImage(here, ImageSizes.BUBBLE)
  val thumb = if (inPreview || full != null) null else rememberCachedThumb(a.messageLocalId, a.thumb)
  MediaFrame(label, ratioOf(a), transferOf(a, sending), Modifier.width(photoWidth(a)), onCancel = sending?.cancel, onClick = onTap) {
    (full ?: thumb)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
  }
}

/** Only the row that plays follows the player, which ticks several times a second. */
@Composable
internal fun VoiceContent(a: Attachment, mine: Boolean, sending: Sending?, meta: (@Composable () -> Unit)? = null, onTap: () -> Unit) {
  // My own recording can be heard while it is on its way.
  val transfer = if (mine && a.path != null && a.state != AttState.FAILED) Transfer.Ready else transferOf(a, sending)
  val first = remember(a.messageLocalId) { VoicePlayer.state.value.id == a.messageLocalId }
  val active by remember(a.messageLocalId) { VoicePlayer.state.map { it.id == a.messageLocalId }.distinctUntilChanged() }.collectAsStateWithLifecycle(first)
  val cancel = sending?.cancel
  if (active) PlayingVoice(a, mine, transfer, cancel, meta, onTap)
  else VoiceBar(mine, transfer, playing = false, progress = 0f, time = remember(a.durationMs) { clock(a.durationMs) }, onTap = onTap, onCancel = cancel, meta = meta)
}

@Composable
private fun PlayingVoice(a: Attachment, mine: Boolean, transfer: Transfer, cancel: (() -> Unit)?, meta: (@Composable () -> Unit)?, onTap: () -> Unit) {
  val play by VoicePlayer.state.collectAsStateWithLifecycle()
  val total = if (play.durationMs > 0) play.durationMs else a.durationMs
  VoiceBar(
    mine, transfer, playing = play.playing, progress = if (total > 0) play.positionMs.toFloat() / total else 0f,
    time = clock(play.positionMs) + " / " + clock(total), onTap = onTap, onCancel = cancel, meta = meta,
  )
}

@Composable
internal fun FileContent(a: Attachment, mine: Boolean, sending: Sending?, onTap: () -> Unit) {
  val size = sizeWords(a.size)
  val detail = when (a.state) {
    AttState.READY -> fileKind(a.name)?.let { "$it · $size" } ?: size
    AttState.UPLOADING -> if (sending?.waiting == true) size else "$size · sending" + sending?.progress?.let { " ${(it * 100).toInt()}%" }.orEmpty()
    AttState.DOWNLOADING -> "$size · downloading"
    AttState.REMOTE -> "$size · tap to download"
    AttState.FAILED -> "$size · tap to try again"
    AttState.EXPIRED -> "No longer available"
  }
  FileTile(a.name.ifBlank { "File" }, detail, mine, transferOf(a, sending), onTap, onCancel = sending?.cancel)
}
