package com.linkwell.app.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable
import com.linkwell.app.ui.components.richText
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.linkwell.app.data.db.ReactionEntity
import com.linkwell.app.ui.common.clockTime
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.theme.BrandGradient
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.SenderColors
import com.linkwell.app.ui.theme.stableIndex
import com.linkwell.core.chat.ChatMessage
import com.linkwell.core.chat.Content
import com.linkwell.core.chat.SendState
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Centered day label ("Today", "Yesterday", ...). */
@Composable
fun DayChip(label: String) {
  Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), tonalElevation = 1.dp) {
      Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
    }
  }
}

/**
 * One message: bubble with optional sender name, reply quote, reactions and status.
 * Swipe right to reply, long press for actions, tap a failed message to retry.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageRow(
  item: ChatItem.Msg,
  group: Boolean,
  replied: ChatMessage?,
  reactions: List<ReactionEntity>,
  read: Boolean,
  canReply: Boolean,
  onReply: () -> Unit,
  onLongPress: () -> Unit,
  onTap: () -> Unit,
  highlight: String? = null,
  senderAvatarVersion: String? = null,
  attachment: com.linkwell.core.chat.Attachment? = null,
  /** Text for the quoted message when it is a photo or file without a caption. */
  quoteText: String? = null,
  onOpenAttachment: () -> Unit = {},
  onFetchAttachment: () -> Unit = {},
  starred: Boolean = false,
  /** Briefly marks this message (after jumping to it). */
  flash: Boolean = false,
  onQuoteTap: () -> Unit = {},
) {
  val m = item.m
  val lw = LinkWellTheme.colors
  val colors = MaterialTheme.colorScheme
  val haptics = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  val offset = remember { Animatable(0f) }
  val threshold = with(LocalDensity.current) { 64.dp.toPx() }
  val senderColor = SenderColors[stableIndex(m.senderDeviceId, SenderColors.size)]
  val flashAlpha by androidx.compose.animation.core.animateFloatAsState(if (flash) 1f else 0f, androidx.compose.animation.core.tween(400), label = "flash")

  val r = 20.dp; val tight = 6.dp
  val shape = if (m.mine) RoundedCornerShape(r, if (item.first) r else tight, if (item.last) 4.dp else tight, r)
  else RoundedCornerShape(if (item.first) r else tight, r, r, if (item.last) 4.dp else tight)

  Box(
    Modifier.fillMaxWidth().padding(top = if (item.first) 6.dp else 1.5.dp)
      .background(colors.primary.copy(alpha = 0.14f * flashAlpha), RoundedCornerShape(12.dp))
      .pointerInput(m.localId, canReply) {
        if (!canReply) return@pointerInput
        var fired = false
        detectHorizontalDragGestures(
          onDragStart = { fired = false },
          onDragEnd = { scope.launch { offset.animateTo(0f, spring(dampingRatio = 0.6f)) } },
          onDragCancel = { scope.launch { offset.animateTo(0f) } },
        ) { change, delta ->
          val next = (offset.value + delta * 0.6f).coerceIn(0f, threshold * 1.3f)
          if (next > 0f) change.consume()
          scope.launch { offset.snapTo(next) }
          if (!fired && next >= threshold) {
            fired = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onReply()
          }
        }
      },
  ) {
    // Reply hint revealed by the swipe.
    Box(
      Modifier.align(Alignment.CenterStart).padding(start = 8.dp)
        .graphicsLayer { alpha = (offset.value / threshold).coerceIn(0f, 1f); scaleX = alpha; scaleY = alpha }
        .size(32.dp).clip(CircleShape).background(colors.surface),
      contentAlignment = Alignment.Center,
    ) { Icon(LwIcons.Reply, null, Modifier.size(18.dp), tint = colors.primary) }

    Row(
      Modifier.fillMaxWidth().offset { IntOffset(offset.value.roundToInt(), 0) },
      horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start,
      verticalAlignment = Alignment.Bottom,
    ) {
      if (group && !m.mine) {
        if (item.last) com.linkwell.app.ui.components.PeerAvatar(m.senderDeviceId, senderAvatarVersion, m.senderName, 30.dp) else Spacer(Modifier.width(30.dp))
        Spacer(Modifier.width(8.dp))
      }
      Column(horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start, modifier = Modifier.widthIn(max = 300.dp)) {
        val bubbleBg = if (m.mine) Modifier.background(BrandGradient, shape) else Modifier.background(lw.bubbleTheirs, shape)
        val textColor = if (m.mine) lw.onBubbleMine else lw.onBubbleTheirs
        val meta = if (m.mine) lw.metaMine else colors.onSurfaceVariant
        Column(
          Modifier.clip(shape).then(bubbleBg)
            .combinedClickable(
              onClick = onTap,
              onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress() },
            )
            .padding(start = 14.dp, end = 12.dp, top = 9.dp, bottom = 7.dp),
        ) {
          if (group && !m.mine && item.first) {
            Text(m.senderName, style = MaterialTheme.typography.labelLarge, color = senderColor, modifier = Modifier.padding(bottom = 2.dp))
          }
          if (m.replyTo != null && !m.deleted) Box(Modifier.clickable(enabled = replied != null, onClick = onQuoteTap)) { ReplyQuote(replied, m.mine, senderColor, quoteText) }
          if (attachment != null && !m.deleted) {
            Box(Modifier.padding(top = 2.dp, bottom = if (m.body.isNullOrBlank()) 2.dp else 6.dp)) {
              AttachmentContent(attachment, m.mine, onOpenAttachment, onFetchAttachment)
            }
          }
          val body: String
          var italic = false
          when {
            m.deleted -> { body = "This message was deleted"; italic = true }
            m.content == Content.LOCKED -> { body = "Encrypted message. Scan this chat's QR to read it."; italic = true }
            m.content == Content.TOO_NEW -> { body = "Update LinkWell to see this message."; italic = true }
            else -> body = m.body.orEmpty()
          }
          val showText = italic || !(m.content == Content.MEDIA && body.isBlank())
          val linkColor = if (m.mine) Color.White else colors.primary
          val hl = if (m.mine) Color.White.copy(alpha = 0.32f) else colors.primaryContainer
          if (showText) Text(
            if (italic || (m.content != Content.TEXT && m.content != Content.MEDIA)) androidx.compose.ui.text.AnnotatedString(body) else richText(body, highlight, linkColor, hl),
            style = if (m.content == Content.OTHER) MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            else MaterialTheme.typography.bodyLarge,
            color = if (italic) meta else textColor,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
          )
          Row(Modifier.align(Alignment.End).padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (starred) {
              Icon(LwIcons.StarFill, "Starred", Modifier.size(12.dp), tint = meta)
              Spacer(Modifier.width(3.dp))
            }
            if (m.edited && !m.deleted) Text("edited · ", style = MaterialTheme.typography.labelSmall, color = meta)
            Text(clockTime(m.createdAt), style = MaterialTheme.typography.labelSmall, color = meta)
            if (m.mine && !m.deleted) {
              Spacer(Modifier.width(4.dp))
              when (m.state) {
                SendState.SENDING -> Icon(LwIcons.Schedule, "Sending", Modifier.size(14.dp), tint = meta)
                SendState.FAILED -> Icon(LwIcons.Error, "Not sent", Modifier.size(15.dp), tint = Color(0xFFFFD1D3))
                SendState.SENT -> Icon(if (read) LwIcons.DoneAll else LwIcons.Check, if (read) "Read" else "Sent", Modifier.size(15.dp), tint = if (read) lw.readTick else meta)
              }
            }
          }
        }
        if (m.state == SendState.FAILED) {
          Text("Not sent · tap to retry", style = MaterialTheme.typography.labelSmall, color = colors.error, modifier = Modifier.padding(top = 3.dp, end = 4.dp))
        }
        if (reactions.isNotEmpty() && !m.deleted) Reactions(reactions)
      }
    }
  }
}

@Composable
private fun ReplyQuote(replied: ChatMessage?, mine: Boolean, accent: Color, quoteText: String? = null) {
  val bar = if (mine) Color.White else if (replied != null) SenderColors[stableIndex(replied.senderDeviceId, SenderColors.size)] else accent
  val bg = if (mine) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant
  val fg = if (mine) Color.White else MaterialTheme.colorScheme.onSurface
  Row(Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp)).background(bg).height(IntrinsicSize.Min)) {
    Box(Modifier.width(3.dp).fillMaxHeight().background(bar))
    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
      if (replied != null) {
        Text(if (replied.mine) "You" else replied.senderName, style = MaterialTheme.typography.labelMedium, color = if (mine) Color.White else bar)
        Text(
          when { replied.deleted -> "Message deleted"; replied.content == Content.LOCKED -> "Encrypted message"; else -> replied.body?.takeIf { it.isNotBlank() } ?: quoteText.orEmpty() },
          style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
      } else {
        Text("Original message is no longer available", style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = fg.copy(alpha = 0.7f))
      }
    }
  }
}

@Composable
private fun Reactions(reactions: List<ReactionEntity>) {
  Surface(
    shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp,
    modifier = Modifier.offset(y = (-4).dp).padding(horizontal = 6.dp)
      .border(2.dp, LinkWellTheme.colors.chatBackground, CircleShape),
  ) {
    Text(
      reactions.groupBy { it.emoji }.entries.joinToString(" ") { (e, l) -> if (l.size > 1) "$e${l.size}" else e },
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelLarge,
    )
  }
}

/** Shown in an empty chat. */
@Composable
fun EncryptedNotice(encrypted: Boolean) {
  Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)) {
      Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(LwIcons.Lock, null, Modifier.size(14.dp).alpha(0.8f), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(
          if (encrypted) "Messages are end-to-end encrypted. Only people in this chat can read them."
          else "This chat is not encrypted.",
          style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
