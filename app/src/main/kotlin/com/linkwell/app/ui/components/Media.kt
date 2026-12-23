package com.linkwell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.CallColors
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space
import com.linkwell.app.ui.theme.voiceTrack

/** Where a photo, voice message or file is on its way. */
sealed interface Transfer {
  data object Ready : Transfer
  /** [progress] 0..1, null when unknown. */
  data class Moving(val progress: Float? = null, val sending: Boolean = false) : Transfer
  /** Will be sent later: nothing moves, but it can be taken back. */
  data object Waiting : Transfer
  /** On the server; [size] as text ("2.4 MB"). */
  data class ToDownload(val size: String) : Transfer
  data object Failed : Transfer
  data object Expired : Transfer
}

/** A picture in a bubble, grid or preview. [ratio] is kept while loading, so nothing jumps. The state is written on it. */
@Composable
fun MediaFrame(
  label: String, ratio: Float, transfer: Transfer, modifier: Modifier = Modifier, onCancel: (() -> Unit)? = null, onClick: () -> Unit, picture: @Composable BoxScope.() -> Unit,
) {
  Box(
    modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(0.6f, 1.9f)).clip(Corners.media).background(LinkWellTheme.colors.sunken)
      .clickable(role = Role.Image, onClick = onClick).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
  ) {
    picture()
    when (transfer) {
      Transfer.Ready -> Unit
      is Transfer.Moving -> ProgressDisc(transfer.progress, onCancel)
      Transfer.Waiting -> if (onCancel != null) ProgressDisc(0f, onCancel)
      is Transfer.ToDownload -> MediaTag(LwIcons.Download, transfer.size)
      Transfer.Failed -> MediaTag(LwIcons.Refresh, "Try again")
      Transfer.Expired -> MediaTag(LwIcons.Block, "No longer available")
    }
  }
}

/** Words on a picture, on a dark plate so any picture works. */
@Composable
fun MediaTag(icon: Painter, text: String, modifier: Modifier = Modifier) = Row(
  modifier.background(CallColors.scrim, Corners.inset).padding(horizontal = Space.m, vertical = Space.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
  Icon(icon, null, Modifier.size(Sizes.iconSmall), tint = Color.White)
  Text(text, style = MaterialTheme.typography.titleSmall, color = Color.White)
}

@Composable
private fun ProgressDisc(progress: Float?, onCancel: (() -> Unit)?) = Box(
  Modifier.size(Space.target).clip(Corners.round).background(CallColors.scrim).then(if (onCancel != null) Modifier.clickable(role = Role.Button, onClick = onCancel) else Modifier),
  contentAlignment = Alignment.Center,
) {
  if (progress != null) CircularProgressIndicator({ progress }, Modifier.size(36.dp), color = Color.White, trackColor = Color.White.copy(alpha = 0.3f), strokeWidth = 3.dp)
  else Spinner(36.dp, Color.White)
  if (onCancel != null) Icon(LwIcons.Close, "Stop sending", Modifier.size(18.dp), tint = Color.White)
}

/** Colours inside a bubble. */
private data class Inset(val fill: Color, val ink: Color, val soft: Color, val track: Color)

@Composable
private fun inset(mine: Boolean): Inset = LinkWellTheme.colors.let { if (mine) Inset(it.mineInset, it.onMine, it.onMineSoft, it.voiceTrack(true)) else Inset(it.theirsInset, it.onTheirs, it.onTheirsSoft, it.voiceTrack(false)) }

/** The round button at the start of a file or voice message: what a tap does, or how far it is. */
@Composable
private fun TransferButton(transfer: Transfer, ready: Painter, readyLabel: String, tone: Inset, onClick: () -> Unit, onCancel: (() -> Unit)?) {
  val moving = transfer as? Transfer.Moving
  val tap = if (moving != null || (transfer == Transfer.Waiting && onCancel != null)) onCancel else if (transfer == Transfer.Expired) null else onClick
  Box(Modifier.size(44.dp).clip(Corners.round).background(tone.ink).then(if (tap != null) Modifier.clickable(role = Role.Button, onClick = tap) else Modifier), contentAlignment = Alignment.Center) {
    val on = tone.fill
    when (transfer) {
      Transfer.Ready -> Icon(ready, readyLabel, Modifier.size(Sizes.icon), tint = on)
      is Transfer.Moving -> {
        transfer.progress?.let { CircularProgressIndicator({ it }, Modifier.size(34.dp), color = on, trackColor = on.copy(alpha = 0.3f), strokeWidth = 2.5.dp) } ?: Spinner(34.dp, on)
        if (onCancel != null) Icon(LwIcons.Close, "Stop sending", Modifier.size(Sizes.iconTiny), tint = on)
      }
      Transfer.Waiting -> if (onCancel != null) Icon(LwIcons.Close, "Stop sending", Modifier.size(Sizes.icon), tint = on) else Icon(ready, readyLabel, Modifier.size(Sizes.icon), tint = on)
      is Transfer.ToDownload -> Icon(LwIcons.Download, "Download", Modifier.size(Sizes.icon), tint = on)
      Transfer.Failed -> Icon(LwIcons.Refresh, "Try again", Modifier.size(Sizes.icon), tint = on)
      Transfer.Expired -> Icon(LwIcons.Block, "No longer available", Modifier.size(Sizes.icon), tint = on)
    }
  }
}

/**
 * A voice message in a bubble. [progress] 0..1 of what was heard; [time] is the length, or the position while playing.
 * [meta]: when it was sent and its ticks, beside the length.
 * My own can be heard while it is sent, so [onCancel] then has a button of its own at the end.
 */
@Composable
fun VoiceBar(mine: Boolean, transfer: Transfer, playing: Boolean, progress: Float, time: String, onTap: () -> Unit, modifier: Modifier = Modifier, onCancel: (() -> Unit)? = null, meta: (@Composable () -> Unit)? = null) {
  val tone = inset(mine)
  Row(modifier.widthIn(min = 200.dp, max = 260.dp).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
    TransferButton(transfer, if (playing) LwIcons.Pause else LwIcons.Play, if (playing) "Pause voice message" else "Play voice message", tone, onTap, onCancel)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      LinearProgressIndicator({ progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp).clip(Corners.round), color = tone.ink, trackColor = tone.track, drawStopIndicator = {})
      // Wraps when both do not fit beside each other: large text, or while it plays.
      FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(if (transfer == Transfer.Expired) "No longer available" else time, style = MaterialTheme.typography.labelMedium, color = tone.soft)
        meta?.invoke()
      }
    }
    if (transfer == Transfer.Ready && onCancel != null) LwIconButton(LwIcons.Close, "Stop sending", onCancel, tint = tone.soft)
  }
}

/** A document in a bubble, a list or a preview. [detail]: "PDF · 2.4 MB", or what is happening. */
@Composable
fun FileTile(name: String, detail: String, mine: Boolean, transfer: Transfer, onTap: () -> Unit, modifier: Modifier = Modifier, onCancel: (() -> Unit)? = null) {
  val tone = inset(mine)
  Row(
    modifier.widthIn(min = 200.dp, max = 280.dp).fillMaxWidth().clip(Corners.control).background(tone.fill).clickable(enabled = transfer != Transfer.Expired, onClick = onTap).heightIn(min = 60.dp).padding(10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
  ) {
    TransferButton(transfer, LwIcons.FileDoc, "Open", tone, onTap, onCancel)
    Column(Modifier.weight(1f)) {
      Text(name, style = MaterialTheme.typography.titleSmall, color = tone.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Text(detail, style = MaterialTheme.typography.labelMedium, color = tone.soft)
    }
  }
}

/** A picked photo or file before sending, with a remove button in its corner. */
@Composable
fun Removable(label: String, onRemove: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Box(modifier) {
  content()
  Box(Modifier.align(Alignment.TopEnd).size(Space.target).clickable(role = Role.Button, onClick = onRemove), contentAlignment = Alignment.Center) {
    Box(Modifier.size(30.dp).background(CallColors.scrim, Corners.round), contentAlignment = Alignment.Center) { Icon(LwIcons.Close, "Remove $label", Modifier.size(18.dp), tint = Color.White) }
  }
}
