package com.linkwell.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The small part of markdown release notes use: `#`/`##`/`###` headings, `-`/`*` bullets,
 * blank lines, and **bold**. Everything else shows as plain text.
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
  val colors = MaterialTheme.colorScheme
  Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    for (raw in text.lines()) {
      val line = raw.trimEnd()
      when {
        line.isBlank() -> Spacer(Modifier.height(4.dp))
        line.startsWith("#") -> Text(
          inline(line.trimStart('#').trim()), style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
          modifier = Modifier.padding(top = 6.dp),
        )
        line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> Row(Modifier.padding(start = 4.dp)) {
          Text("•", style = MaterialTheme.typography.bodyMedium, color = colors.primary)
          Spacer(Modifier.width(10.dp))
          Text(inline(line.trimStart().drop(2)), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        }
        else -> Text(inline(line), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
      }
    }
  }
}

/** `**bold**` → bold; backticks dropped. */
private fun inline(s: String): AnnotatedString = buildAnnotatedString {
  val parts = s.replace("`", "").split("**")
  parts.forEachIndexed { i, part ->
    if (i % 2 == 1) { pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold)); append(part); pop() } else append(part)
  }
}
