package com.linkwell.app.ui.chat

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.core.chat.AttState
import com.linkwell.core.chat.Attachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The attachment part of a message bubble: photo, voice message, or file card. */
@Composable
fun AttachmentContent(a: Attachment, mine: Boolean, onOpen: () -> Unit, onFetch: () -> Unit) {
  when {
    a.isImage -> PhotoContent(a, onOpen, onFetch)
    a.isAudio -> VoiceContent(a, mine, onFetch)
    else -> FileContent(a, mine, onOpen, onFetch)
  }
}

/** Decodes a picture file scaled to about [maxSide] px, off the main thread. */
@Composable
fun rememberFileImage(path: String?, maxSide: Int): ImageBitmap? {
  val img by produceState<ImageBitmap?>(null, path, maxSide) {
    value = path?.let { p ->
      withContext(Dispatchers.IO) {
        runCatching {
          val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
          BitmapFactory.decodeFile(p, bounds)
          var sample = 1
          while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
          BitmapFactory.decodeFile(p, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }.getOrNull()
      }
    }
  }
  return img
}

@Composable
private fun rememberThumb(b64: String?): ImageBitmap? = remember(b64) {
  b64?.let { runCatching { Base64.decode(it, Base64.DEFAULT).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } }.getOrNull() }
}

@Composable
private fun PhotoContent(a: Attachment, onOpen: () -> Unit, onFetch: () -> Unit) {
  val full = rememberFileImage(a.path.takeIf { a.state == AttState.READY || a.state == AttState.UPLOADING || a.state == AttState.FAILED }, 900)
  val thumb = rememberThumb(a.thumb)
  val ratio = if (a.width > 0 && a.height > 0) (a.width.toFloat() / a.height).coerceIn(0.6f, 1.8f) else 1.33f
  Box(
    Modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(14.dp))
      .background(Color.Black.copy(alpha = 0.25f))
      .clickable { if (a.state == AttState.READY) onOpen() else if (a.state == AttState.REMOTE || a.state == AttState.FAILED) onFetch() },
    contentAlignment = Alignment.Center,
  ) {
    when {
      full != null -> Image(full, "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
      thumb != null -> Image(thumb, "Photo preview", Modifier.fillMaxSize().blur(6.dp), contentScale = ContentScale.Crop)
    }
    StateBadge(a)
  }
}

/** Spinner / download / expired / retry overlay for pictures and file cards. */
@Composable
private fun StateBadge(a: Attachment) {
  val ctx = LocalContext.current
  when (a.state) {
    AttState.READY -> Unit
    AttState.UPLOADING, AttState.DOWNLOADING -> Box(Modifier.size(48.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape), contentAlignment = Alignment.Center) {
      CircularProgressIndicator(Modifier.size(30.dp), color = Color.White, strokeWidth = 3.dp)
    }
    AttState.REMOTE, AttState.FAILED -> Row(
      Modifier.background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 7.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(LwIcons.Download, null, Modifier.size(18.dp), tint = Color.White)
      Spacer(Modifier.width(6.dp))
      Text(if (a.state == AttState.FAILED) "Retry" else FileActions.sizeText(ctx, a.size), color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
    AttState.EXPIRED -> Text(
      "Expired · ask them to send it again", color = Color.White, style = MaterialTheme.typography.labelMedium,
      modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 7.dp),
    )
  }
}

@Composable
private fun VoiceContent(a: Attachment, mine: Boolean, onFetch: () -> Unit) {
  val play by VoicePlayer.state.collectAsStateWithLifecycle()
  val current = play.id == a.messageLocalId
  val fg = if (mine) Color.White else MaterialTheme.colorScheme.primary
  val ready = a.state == AttState.READY || (mine && a.path != null)
  Row(Modifier.width(230.dp).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(
      Modifier.size(40.dp).clip(CircleShape).background(fg.copy(alpha = 0.18f)).clickable {
        when {
          ready -> a.path?.let { VoicePlayer.toggle(a.messageLocalId, it) }
          a.state == AttState.REMOTE || a.state == AttState.FAILED -> onFetch()
        }
      },
      contentAlignment = Alignment.Center,
    ) {
      when {
        a.state == AttState.DOWNLOADING || a.state == AttState.UPLOADING -> CircularProgressIndicator(Modifier.size(22.dp), color = fg, strokeWidth = 2.dp)
        ready -> Icon(if (current && play.playing) LwIcons.Pause else LwIcons.Play, if (current && play.playing) "Pause" else "Play", Modifier.size(24.dp), tint = fg)
        a.state == AttState.EXPIRED -> Icon(LwIcons.Error, "Expired", Modifier.size(22.dp), tint = fg)
        else -> Icon(LwIcons.Download, "Download", Modifier.size(22.dp), tint = fg)
      }
    }
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      val total = if (current && play.durationMs > 0) play.durationMs else a.durationMs
      LinearProgressIndicator(
        progress = { if (current && total > 0) (play.positionMs.toFloat() / total).coerceIn(0f, 1f) else 0f },
        modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape), color = fg, trackColor = fg.copy(alpha = 0.25f),
        drawStopIndicator = {},
      )
      Spacer(Modifier.height(5.dp))
      Text(
        if (a.state == AttState.EXPIRED) "Expired" else if (current) clock(play.positionMs) + " / " + clock(total) else clock(a.durationMs),
        style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.85f),
      )
    }
  }
}

@Composable
private fun FileContent(a: Attachment, mine: Boolean, onOpen: () -> Unit, onFetch: () -> Unit) {
  val ctx = LocalContext.current
  val fg = if (mine) Color.White else MaterialTheme.colorScheme.onSurface
  Row(
    Modifier.widthIn(min = 200.dp, max = 260.dp).clip(RoundedCornerShape(12.dp)).background(fg.copy(alpha = 0.08f))
      .clickable { if (a.state == AttState.READY) onOpen() else if (a.state == AttState.REMOTE || a.state == AttState.FAILED) onFetch() }
      .padding(10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Start,
  ) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(fg.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
      when (a.state) {
        AttState.UPLOADING, AttState.DOWNLOADING -> CircularProgressIndicator(Modifier.size(22.dp), color = fg, strokeWidth = 2.dp)
        AttState.REMOTE, AttState.FAILED -> Icon(LwIcons.Download, "Download", Modifier.size(22.dp), tint = fg)
        else -> Icon(LwIcons.FileDoc, null, Modifier.size(22.dp), tint = fg)
      }
    }
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text(a.name.ifBlank { "File" }, color = fg, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Text(
        FileActions.sizeText(ctx, a.size) + " · " + when (a.state) {
          AttState.READY -> a.name.substringAfterLast('.', "file").uppercase().take(6)
          AttState.EXPIRED -> "expired"
          AttState.FAILED -> "tap to retry"
          AttState.UPLOADING -> "sending…"
          AttState.DOWNLOADING -> "downloading…"
          AttState.REMOTE -> "tap to download"
        },
        color = fg.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall,
      )
    }
  }
}
