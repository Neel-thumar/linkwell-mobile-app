package com.linkwell.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import com.linkwell.app.ui.components.richText
import com.linkwell.app.ui.theme.Corners
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.MonoStyle
import com.linkwell.app.ui.theme.Space

/**
 * The small part of markdown that release notes and AI agents use: headings, bullets, blank lines, code blocks, **bold**, `code`
 * and links to tap. Everything else shows as it was written. [ink], [soft] and [inset] are for a bubble, which has its own colours.
 */
@Composable
fun MarkdownText(
  text: String, modifier: Modifier = Modifier,
  ink: Color = LinkWellTheme.colors.ink, soft: Color = LinkWellTheme.colors.inkSoft, inset: Color = LinkWellTheme.colors.sunken,
) {
  val link = LinkWellTheme.colors.accent
  val body = MaterialTheme.typography.bodyLarge
  val lines = remember(text, link) { markdown(text, link) }
  Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
    for (line in lines) when (line) {
      MdLine.Gap -> Spacer(Modifier.height(Space.xs))
      is MdLine.Heading -> Text(line.text, style = MaterialTheme.typography.titleMedium, color = ink, modifier = Modifier.padding(top = Space.s).semantics { heading() })
      is MdLine.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Text("•", style = body, color = soft)
        Text(line.text, style = body, color = ink, modifier = Modifier.weight(1f, fill = false))
      }
      is MdLine.Code -> Text(
        line.text, style = MonoStyle, color = ink, softWrap = false,
        modifier = Modifier.background(inset, Corners.inset).horizontalScroll(rememberScrollState()).padding(Space.s),
      )
      is MdLine.Plain -> Text(line.text, style = body, color = ink)
    }
  }
}

internal sealed interface MdLine {
  data object Gap : MdLine
  data class Heading(val text: AnnotatedString) : MdLine
  data class Bullet(val text: AnnotatedString) : MdLine
  data class Code(val text: String) : MdLine
  data class Plain(val text: AnnotatedString) : MdLine
}

internal fun markdown(text: String, link: Color): List<MdLine> = buildList {
  var code: MutableList<String>? = null
  fun close() { code?.let { if (it.isNotEmpty()) add(MdLine.Code(it.joinToString("\n"))) }; code = null }
  for (raw in text.trim().lines()) {
    val open = code
    when {
      raw.trimStart().startsWith("```") -> if (open == null) code = mutableListOf() else close()
      open != null -> open.add(raw)
      else -> add(markdownLine(raw, link))
    }
  }
  close() // an answer that was cut off
}

private val HEADING = Regex("^#{1,6} +")

private fun markdownLine(raw: String, link: Color): MdLine {
  val line = raw.trim()
  return when {
    line.isEmpty() -> MdLine.Gap
    HEADING.containsMatchIn(line) -> MdLine.Heading(inline(line.replace(HEADING, ""), link))
    line.startsWith("- ") || line.startsWith("* ") -> MdLine.Bullet(inline(line.drop(2).trim(), link))
    else -> MdLine.Plain(inline(line, link))
  }
}

private val INLINE = Regex("""\[([^\]]+)]\((https?://[^\s)]+)\)|\*\*(.+?)\*\*|`([^`]+)`""")

private fun inline(s: String, link: Color): AnnotatedString = buildAnnotatedString {
  var from = 0
  fun plain(t: String) { append(richText(t, null, link, Color.Transparent)) }
  for (m in INLINE.findAll(s)) {
    plain(s.substring(from, m.range.first))
    from = m.range.last + 1
    val (label, url, bold, code) = m.destructured
    when {
      url.isNotEmpty() -> withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)))) { append(label) }
      bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(inline(bold, link)) }
      else -> withStyle(MonoStyle.toSpanStyle().copy(fontSize = TextUnit.Unspecified)) { append(code) }
    }
  }
  plain(s.substring(from))
}
