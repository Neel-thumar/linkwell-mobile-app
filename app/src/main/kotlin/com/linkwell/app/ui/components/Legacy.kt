package com.linkwell.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.LinkWellTheme

// Old components, drawn with the new ones, kept only until every screen is rebuilt (redesign, 2026-12).
// Delete this file when nothing uses it: the compiler's deprecation warnings list what is left.

@Deprecated("Use LwTopBar, or LwScreen(title, back)")
@Composable
fun ScreenHeader(title: String, back: () -> Unit, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) = LwTopBar(title, back, subtitle = subtitle, actions = actions)

@Deprecated("Use SheetRow")
@Composable
fun SheetAction(label: String, icon: Painter, tint: Color = Color.Unspecified, onClick: () -> Unit) = SheetRow(label, icon, danger = tint == LinkWellTheme.colors.danger, onClick = onClick)

@Deprecated("Use InputDialog")
@Composable
fun TextInputDialog(
  title: String, body: String?, label: String, initial: String, @Suppress("UNUSED_PARAMETER") icon: Painter, confirmText: String = "Save",
  allowEmpty: Boolean = false, maxLength: Int = 80, onDismiss: () -> Unit, confirm: (String) -> Unit,
) = InputDialog(title, label, confirmText, onDismiss, body, initial, allowEmpty = allowEmpty, maxLength = maxLength, onConfirm = confirm)

@Deprecated("Use LwButton")
@Composable
fun GradientButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, icon: Painter? = null) =
  LwButton(text, onClick, modifier, ButtonKind.Primary, icon, enabled, loading)

@Deprecated("Use LwButton with ButtonKind.Secondary")
@Composable
fun TonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Painter? = null, enabled: Boolean = true) =
  LwButton(text, onClick, modifier, ButtonKind.Secondary, icon, enabled)

@Deprecated("Use LwField")
@Composable
fun LwTextField(
  value: String, onValueChange: (String) -> Unit, label: String, @Suppress("UNUSED_PARAMETER") icon: Painter, modifier: Modifier = Modifier, password: Boolean = false,
  keyboardType: KeyboardType = KeyboardType.Text, imeAction: ImeAction = ImeAction.Next, onDone: () -> Unit = {},
) = LwField(value, onValueChange, label, modifier, password = password, keyboardType = keyboardType, imeAction = imeAction, onDone = onDone)

@Deprecated("Use ConnectionLine or Notice")
@Composable
fun StatusPill(text: String, icon: Painter? = null, @Suppress("UNUSED_PARAMETER") pulsing: Boolean = false) = ChatNote(text, icon = icon)

@Deprecated("Use TwoBubbles") @Composable fun BubbleArt() = TwoBubbles()

@Deprecated("Use SettingSection: there are no cards")
@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = SettingSection(null, modifier, content)

@Deprecated("Use SettingItem or SettingSwitch")
@Composable
fun SettingRow(
  title: String, subtitle: String? = null, icon: Painter, @Suppress("UNUSED_PARAMETER") tint: Color = Color.Unspecified, titleColor: Color = Color.Unspecified,
  onClick: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null,
) = SettingItem(title, icon, detail = subtitle, danger = titleColor == LinkWellTheme.colors.danger, trailing = trailing, onClick = onClick)

@Deprecated("Use Space.gutter") val ScreenPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)

@Deprecated("Use SkeletonRows") @Composable fun shimmerBrush(): Brush = SolidColor(LinkWellTheme.colors.sunken)

@Deprecated("Use SkeletonRows") @Composable fun SkeletonChatRow(@Suppress("UNUSED_PARAMETER") brush: Brush, @Suppress("UNUSED_PARAMETER") titleWidth: Dp = 140.dp) = SkeletonRows(1)

@Deprecated("Actions have no colours of their own") object ActionColors {
  val Purple = emptyList<Color>(); val Pink = Purple; val Teal = Purple; val Blue = Purple; val Amber = Purple; val Green = Purple
}

@Deprecated("Use SheetRow")
@Composable
fun ActionCircle(label: String, icon: Painter, @Suppress("UNUSED_PARAMETER") colors: List<Color>, onClick: () -> Unit, modifier: Modifier = Modifier) =
  Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) { ComposerButton(icon, label, onClick); androidx.compose.material3.Text(label) }

@Deprecated("Use SheetRow with a detail")
@Composable
fun ActionRow(title: String, subtitle: String, icon: Painter, @Suppress("UNUSED_PARAMETER") colors: List<Color>, onClick: () -> Unit) = SheetRow(title, icon, detail = subtitle, onClick = onClick)
