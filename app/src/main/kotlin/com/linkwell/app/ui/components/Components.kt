package com.linkwell.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linkwell.app.app
import androidx.compose.runtime.getValue
import com.linkwell.app.ui.theme.AvatarGradients
import com.linkwell.app.ui.theme.BrandGradient
import com.linkwell.app.ui.theme.stableIndex

/** Gradient circle with initials (or [icon]); colour is stable per [name]. */
@Composable
fun Avatar(name: String, size: Dp = 52.dp, icon: Painter? = null, modifier: Modifier = Modifier) {
  val colors = AvatarGradients[stableIndex(name, AvatarGradients.size)]
  Box(
    modifier.size(size).clip(CircleShape).background(Brush.linearGradient(colors)),
    contentAlignment = Alignment.Center,
  ) {
    if (icon != null) {
      Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.48f))
    } else {
      Text(
        initials(name), color = Color.White, fontWeight = FontWeight.SemiBold,
        fontSize = (size.value * 0.38f).sp, maxLines = 1,
      )
    }
  }
}

fun initials(name: String): String {
  val parts = name.trim().split(Regex("[\\s_.\\-]+")).filter { it.isNotEmpty() }
  return when {
    parts.isEmpty() -> "?"
    parts.size == 1 -> parts[0].take(2).uppercase()
    else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
  }
}

/** The LinkWell mark: two linked rings on the brand gradient. */
@Composable
fun LinkWellMark(size: Dp = 72.dp, modifier: Modifier = Modifier) {
  Box(
    modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(BrandGradient),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(Modifier.size(size * 0.62f)) {
      val r = this.size.minDimension * 0.27f
      val stroke = Stroke(width = this.size.minDimension * 0.1f)
      drawCircle(Color.White, radius = r, center = Offset(center.x - r * 0.62f, center.y), style = stroke)
      drawCircle(Color.White.copy(alpha = 0.85f), radius = r, center = Offset(center.x + r * 0.62f, center.y), style = stroke)
    }
  }
}

/** Main call-to-action: brand gradient, pill shape, optional spinner. */
@Composable
fun GradientButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  loading: Boolean = false,
  icon: Painter? = null,
) {
  Box(
    modifier
      .heightIn(min = 54.dp)
      .clip(CircleShape)
      .background(BrandGradient)
      .alpha(if (enabled) 1f else 0.45f)
      .clickable(enabled = enabled && !loading, onClick = onClick)
      .padding(horizontal = 24.dp),
    contentAlignment = Alignment.Center,
  ) {
    if (loading) {
      CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
    } else {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        icon?.let { Icon(it, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
      }
    }
  }
}

/** Secondary action: tinted pill. */
@Composable
fun TonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Painter? = null, enabled: Boolean = true) {
  Surface(
    onClick = onClick, enabled = enabled, shape = CircleShape,
    color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    modifier = modifier.heightIn(min = 54.dp),
  ) {
    Row(
      Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      icon?.let { Icon(it, null, modifier = Modifier.size(20.dp)) }
      Text(text, style = MaterialTheme.typography.labelLarge)
    }
  }
}

/** Filled, borderless text field with a leading icon; optional password toggle. */
@Composable
fun LwTextField(
  value: String,
  onValueChange: (String) -> Unit,
  label: String,
  icon: Painter,
  modifier: Modifier = Modifier,
  password: Boolean = false,
  keyboardType: KeyboardType = KeyboardType.Text,
  imeAction: ImeAction = ImeAction.Next,
  onDone: () -> Unit = {},
) {
  var shown by remember { mutableStateOf(false) }
  TextField(
    value = value,
    onValueChange = onValueChange,
    label = { Text(label) },
    singleLine = true,
    leadingIcon = { Icon(icon, null, modifier = Modifier.size(20.dp)) },
    trailingIcon = if (password) {
      { IconButton(onClick = { shown = !shown }) { Icon(if (shown) LwIcons.VisibilityOff else LwIcons.Visibility, if (shown) "Hide password" else "Show password", Modifier.size(20.dp)) } }
    } else null,
    visualTransformation = if (password && !shown) PasswordVisualTransformation() else VisualTransformation.None,
    keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType, imeAction = imeAction),
    keyboardActions = KeyboardActions(onDone = { onDone() }),
    shape = RoundedCornerShape(18.dp),
    colors = TextFieldDefaults.colors(
      focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
      focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    ),
    modifier = modifier.fillMaxWidth(),
  )
}

/** Small rounded label with an optional icon or pulsing dot. */
@Composable
fun StatusPill(text: String, icon: Painter? = null, pulsing: Boolean = false, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
  Surface(shape = CircleShape, color = color) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      if (pulsing) {
        val t = rememberInfiniteTransition(label = "pulse")
        val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
        Box(Modifier.size(8.dp).alpha(a).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        Spacer(Modifier.width(8.dp))
      }
      icon?.let { Icon(it, null, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp)) }
      Text(text, style = MaterialTheme.typography.labelMedium)
    }
  }
}

/** Centered illustration + text + actions, for empty screens. */
@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, art: @Composable () -> Unit = { BubbleArt() }, actions: @Composable () -> Unit = {}) {
  Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    art()
    Spacer(Modifier.height(28.dp))
    Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(28.dp))
    actions()
  }
}

/** Two overlapping chat bubbles: the empty-state illustration. */
@Composable
fun BubbleArt() {
  Box(Modifier.size(width = 168.dp, height = 128.dp)) {
    Box(
      Modifier.padding(top = 8.dp).size(width = 120.dp, height = 72.dp)
        .clip(RoundedCornerShape(24.dp, 24.dp, 24.dp, 6.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
      Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(70.dp, 8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
        Box(Modifier.size(46.dp, 8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
      }
    }
    Box(
      Modifier.align(Alignment.BottomEnd).size(width = 112.dp, height = 64.dp)
        .clip(RoundedCornerShape(24.dp, 24.dp, 6.dp, 24.dp)).background(BrandGradient),
    ) {
      Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(60.dp, 8.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.8f)))
        Box(Modifier.size(36.dp, 8.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
      }
    }
  }
}

/** Big tappable tile with a tinted icon (the + sheet). */
@Composable
fun ActionTile(title: String, subtitle: String, icon: Painter, onClick: () -> Unit, modifier: Modifier = Modifier) {
  Surface(onClick = onClick, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = modifier) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(BrandGradient), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
      }
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2)
    }
  }
}

/** Rounded group of rows (settings, info). */
@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxWidth()) {
    Column(Modifier.padding(vertical = 6.dp)) { content() }
  }
}

/** One row inside a [SectionCard]. */
@Composable
fun SettingRow(
  title: String,
  subtitle: String? = null,
  icon: Painter,
  tint: Color = MaterialTheme.colorScheme.primary,
  titleColor: Color = MaterialTheme.colorScheme.onSurface,
  onClick: (() -> Unit)? = null,
  trailing: @Composable (() -> Unit)? = null,
) {
  Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
      .padding(horizontal = 16.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
      Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
    }
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleSmall, color = titleColor)
      subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    trailing?.invoke()
  }
}

/** Standard screen padding for scrolling content. */
val ScreenPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)

/** A moving highlight for loading placeholders. */
@Composable
fun shimmerBrush(): Brush {
  val base = MaterialTheme.colorScheme.surfaceVariant
  val hi = MaterialTheme.colorScheme.surfaceContainerHigh
  val t = rememberInfiniteTransition(label = "shimmer")
  val x by t.animateFloat(-400f, 1400f, infiniteRepeatable(tween(1300)), label = "x")
  return Brush.linearGradient(listOf(base, hi, base), start = Offset(x, 0f), end = Offset(x + 400f, 200f))
}

/** Placeholder chat row shown while the first sync runs. */
@Composable
fun SkeletonChatRow(brush: Brush, titleWidth: Dp = 140.dp) {
  Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(54.dp).clip(CircleShape).background(brush))
    Spacer(Modifier.width(14.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Box(Modifier.size(width = titleWidth, height = 14.dp).clip(CircleShape).background(brush))
      Box(Modifier.size(width = 210.dp, height = 12.dp).clip(CircleShape).background(brush))
    }
  }
}

/**
 * Avatar that shows the person's profile photo when they have one ([version] is the hub's
 * `avatarVersion`), else the gradient initials. Photos load once and are cached by version.
 */
@Composable
fun PeerAvatar(
  deviceId: String?,
  version: String?,
  name: String,
  size: Dp = 52.dp,
  icon: Painter? = null,
  modifier: Modifier = Modifier,
) {
  val cache = androidx.compose.ui.platform.LocalContext.current.app.container.avatars
  val image by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, deviceId, version) {
    value = if (deviceId != null && version != null) runCatching { cache.get(deviceId, version) }.getOrNull() else null
  }
  val img = image
  if (img != null) {
    androidx.compose.foundation.Image(
      img, name, modifier.size(size).clip(CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
    )
  } else {
    Avatar(name, size, icon, modifier)
  }
}
