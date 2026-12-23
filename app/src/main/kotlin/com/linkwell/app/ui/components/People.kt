package com.linkwell.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linkwell.app.app
import com.linkwell.app.ui.theme.Atkinson
import com.linkwell.app.ui.theme.Brand
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Sizes
import kotlin.math.acos

/** Round is one person. Squared is anything else, so a list can be read by shape as well as by name. */
enum class AvatarKind { Person, Group, Computer, Agent }

/**
 * A person or chat: letters (or a symbol) on their own soft colour, the same everywhere for the same [name].
 * Decorative: the name is always written beside it. Letters do not grow with the text size, the circle would not hold them.
 */
@Composable
fun Avatar(
  name: String,
  size: Dp = Sizes.avatarRow,
  /** A symbol instead of the letters, for what is no chat of any [kind]: a phone, a code that waits. */
  icon: Painter? = null,
  modifier: Modifier = Modifier,
  kind: AvatarKind = AvatarKind.Person,
  photo: ImageBitmap? = null,
  online: Boolean = false,
) {
  val c = LinkWellTheme.colors
  val tone = c.person(name)
  val symbol = icon ?: when (kind) {
    AvatarKind.Person -> null
    AvatarKind.Group -> LwIcons.GroupFill
    AvatarKind.Computer -> LwIcons.ComputerFill
    AvatarKind.Agent -> LwIcons.AgentFill
  }
  Box(modifier.size(size)) {
    Box(Modifier.size(size).clip(if (symbol == null) Corners.round else Corners.squared).background(tone.soft), contentAlignment = Alignment.Center) {
      when {
        photo != null -> Image(photo, null, Modifier.size(size), contentScale = ContentScale.Crop)
        symbol != null -> Icon(symbol, null, Modifier.size(size * 0.54f), tint = tone.onSoft)
        else -> {
          val px = with(LocalDensity.current) { (size * 0.38f).toSp() }
          Text(initials(name), color = tone.onSoft, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = Atkinson, fontWeight = FontWeight.Bold, fontSize = px), modifier = Modifier.clearAndSetSemantics {})
        }
      }
    }
    if (online) OnlineDot(Modifier.align(Alignment.BottomEnd), size * 0.3f)
  }
}

/** [Avatar] with the person's own photo when they have one ([version] is the hub's `avatarVersion`); loaded once, cached by version. */
@Composable
fun PeerAvatar(
  deviceId: String?,
  version: String?,
  name: String,
  size: Dp = Sizes.avatarRow,
  icon: Painter? = null,
  modifier: Modifier = Modifier,
  kind: AvatarKind = AvatarKind.Person,
  online: Boolean = false,
) {
  // Previews have no app container.
  if (deviceId == null || version == null || LocalInspectionMode.current) { Avatar(name, size, icon, modifier, kind, online = online); return }
  val cache = LocalContext.current.app.container.avatars
  // One already in memory is there in the first frame, without a flash of letters.
  val image by produceState(remember(deviceId, version) { cache.peek(deviceId, version) }, deviceId, version) { value = runCatching { cache.get(deviceId, version) }.getOrNull() }
  Avatar(name, size, icon, modifier, kind, photo = image, online = online)
}

fun initials(name: String): String {
  val parts = name.trim().split(Regex("[\\s_.\\-]+")).filter { it.isNotEmpty() }
  return when {
    parts.isEmpty() -> "?"
    parts.size == 1 -> parts[0].take(2).uppercase()
    else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
  }
}

/** "Has LinkWell open now." Sits on an avatar's lower right; also say "Online" in words somewhere (chat top bar). */
@Composable
fun OnlineDot(modifier: Modifier = Modifier, size: Dp = 14.dp) {
  Box(
    modifier.size(size).background(LinkWellTheme.colors.paper, Corners.round).padding(size * 0.16f).background(LinkWellTheme.colors.online, Corners.round)
      .clearAndSetSemantics { contentDescription = "Online" },
  )
}

/** How many new messages; [count] 0 draws a dot ("marked as unread"). */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  if (count <= 0) {
    Box(modifier.size(12.dp).background(c.accent, Corners.round).clearAndSetSemantics { contentDescription = "Marked as unread" })
  } else {
    Box(
      modifier.background(c.accent, Corners.round).defaultMinSize(22.dp, 22.dp).padding(horizontal = 7.dp, vertical = 2.dp)
        .clearAndSetSemantics { contentDescription = "$count new" },
      contentAlignment = Alignment.Center,
    ) { Text(if (count > 99) "99+" else "$count", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = c.onAccent) }
  }
}

/** The app mark: two linked rings, mine (marigold) and yours, on the leaf green. Same drawing as the launcher icon. */
@Composable
fun LinkWellMark(size: Dp = 72.dp, modifier: Modifier = Modifier) {
  Box(modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Brand.Leaf), contentAlignment = Alignment.Center) {
    LinkRings(Modifier.size(size * 0.8f), under = Brand.Leaf)
  }
}

/** Only the rings. [under] is the colour behind them (it draws the gap where one ring passes over the other). [apart] 0 = linked, 1 = far apart. */
@Composable
fun LinkRings(modifier: Modifier = Modifier, under: Color, mine: Color = Brand.Marigold, yours: Color = Brand.Petal, apart: () -> Float = { 0f }) {
  Canvas(modifier) { linkRings(mine, yours, under, apart()) }
}

/** Ring geometry shared with res/drawable/ic_launcher_foreground.xml: radius 15.5, half distance 9, line 6 of a 66 unit square. */
private fun DrawScope.linkRings(mine: Color, yours: Color, under: Color, apart: Float) {
  val u = size.minDimension / 66f
  val r = 15.5f * u
  val half = (9f + 24f * apart) * u
  val line = Stroke(6f * u)
  val gap = Stroke(10f * u)
  val left = Offset(center.x - half, center.y)
  val right = Offset(center.x + half, center.y)
  fun arc(color: Color, c: Offset, middle: Float, sweep: Float, s: Stroke) =
    drawArc(color, middle - sweep / 2, sweep, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = s)
  drawCircle(mine, r, left, style = line)
  if (half >= r) { drawCircle(yours, r, right, style = line); return }
  val cross = Math.toDegrees(acos((half / r).toDouble())).toFloat()
  arc(under, right, 180f + cross, 40f, gap)
  drawCircle(yours, r, right, style = line)
  arc(under, left, cross, 40f, gap)
  arc(mine, left, cross, 46f, line)
}
