package com.linkwell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import com.linkwell.app.ui.theme.isLargeText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.CallColors
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space

/** Who I am talking to: name big, state or time under it. White on [CallColors.background] or on a dimmed video. */
@Composable
fun CallHeader(name: String, status: String, modifier: Modifier = Modifier, avatar: @Composable (() -> Unit)? = null) = Column(
  modifier.fillMaxWidth().padding(horizontal = Space.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.s),
) {
  avatar?.let { Box(Modifier.padding(bottom = Space.m)) { it() } }
  Text(name, style = MaterialTheme.typography.displaySmall, color = CallColors.on, textAlign = TextAlign.Center, maxLines = 2)
  Text(status, style = MaterialTheme.typography.titleMedium, color = CallColors.onSoft, textAlign = TextAlign.Center)
}

enum class CallButtonKind { Control, Answer, End }

/**
 * Round call button with its word under it. [on]: a switch that is active (muted, speaker): it turns white.
 * End and Answer are bigger. Lay controls in [CallControls]; End goes alone under them, bottom centre.
 */
@Composable
fun CallButton(icon: Painter, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: CallButtonKind = CallButtonKind.Control, on: Boolean? = null, size: Dp = if (kind == CallButtonKind.Control) 60.dp else 72.dp) {
  val fill: Color; val ink: Color
  when (kind) {
    CallButtonKind.Answer -> { fill = CallColors.answer; ink = CallColors.on }
    CallButtonKind.End -> { fill = CallColors.end; ink = CallColors.on }
    CallButtonKind.Control -> if (on == true) { fill = CallColors.controlOn; ink = CallColors.onControlOn } else { fill = CallColors.control; ink = CallColors.on }
  }
  Column(modifier.width(if (isLargeText) 108.dp else 88.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Surface(onClick = onClick, shape = Corners.round, color = fill, contentColor = ink, modifier = Modifier.size(size).semantics { on?.let { stateDescription = if (it) "On" else "Off" } }) {
      Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(if (kind == CallButtonKind.Control) Sizes.icon + 2.dp else 32.dp)) }
    }
    Text(label, style = MaterialTheme.typography.titleSmall, color = CallColors.on, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
      autoSize = TextAutoSize.StepBased(minFontSize = if (isLargeText) 9.sp else 12.sp, maxFontSize = 14.sp), // one word, never split
      modifier = Modifier.clearAndSetSemantics {})
  }
}

@Composable
fun CallControls(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
  Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top, content = content)
