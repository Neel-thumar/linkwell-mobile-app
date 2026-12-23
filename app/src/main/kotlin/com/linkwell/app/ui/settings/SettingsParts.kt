package com.linkwell.app.ui.settings

import android.content.ClipData
import android.content.ClipDescription
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.theme.Sizes
import com.linkwell.app.ui.theme.Space

// Small pieces shared by the pages under You.

/** A sentence about how something went, with a sign so it does not depend on colour. */
@Composable
internal fun ResultLine(text: String, icon: Painter?, color: Color, modifier: Modifier = Modifier) =
  Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
    icon?.let { Icon(it, null, Modifier.padding(top = 1.dp).size(Sizes.iconSmall), tint = color) }
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.weight(1f, fill = false))
  }

/** For keys and codes: Android then hides the text in its clipboard preview. */
internal fun sensitiveClip(label: String, value: String): ClipEntry {
  val clip = ClipData.newPlainText(label, value)
  clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
  return ClipEntry(clip)
}
