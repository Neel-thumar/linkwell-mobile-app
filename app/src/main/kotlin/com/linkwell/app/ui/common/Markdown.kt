package com.linkwell.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space

/**
 * The small part of markdown release notes use: `#`/`##`/`###` headings, `-`/`*` bullets,
 * blank lines, and **bold**. Everything else shows as plain text.
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
  val c = LinkWellTheme.colors
  val body = MaterialTheme.typography.bodyLarge
  val lines = remember(text) { text.trim().lines().map(::markdownLine) }
  Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
    for (line in lines) when (line) {
      MdLine.Gap -> Spacer(Modifier.height(Space.xs))
      is MdLine.Heading -> Text(line.text, style = MaterialTheme.typography.titleMedium, color = c.ink, modifier = Modifier.padding(top = Space.s).semantics { heading() })
      is MdLine.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Text("•", style = body, color = c.inkSoft)
        Text(line.text, style = body, color = c.ink, modifier = Modifier.weight(1f))
      }
      is MdLine.Plain -> Text(line.text, style = body, color = c.ink)
    }
  }
}

internal sealed interface MdLine {
  data object Gap : MdLine
  data class Heading(val text: AnnotatedString) : MdLine
  data class Bullet(val text: AnnotatedString) : MdLine
  data class Plain(val text: AnnotatedString) : MdLine
}

internal fun markdownLine(raw: String): MdLine {
  val line = raw.trim()
  return when {
    line.isEmpty() -> MdLine.Gap
    line.startsWith("#") -> MdLine.Heading(inline(line.trimStart('#').trim()))
    line.startsWith("- ") || line.startsWith("* ") -> MdLine.Bullet(inline(line.drop(2).trim()))
    else -> MdLine.Plain(inline(line))
  }
}

/** `**bold**` → bold; backticks dropped. */
private fun inline(s: String): AnnotatedString = buildAnnotatedString {
  s.replace("`", "").split("**").forEachIndexed { i, part ->
    if (i % 2 == 1) { pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold)); append(part); pop() } else append(part)
  }
}
