package com.linkwell.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

private val URL = Regex("""(?i)\b((?:https?://|www\.)[^\s<>"']+[^\s<>"'.,;:!?)\]}])""")

/**
 * Message text with tappable links and the search [query] highlighted.
 * Links open in the browser (LinkAnnotation.Url uses the platform UriHandler).
 * In my bubble use `onMine` for [linkColor] and `mineInset` for [highlight]; elsewhere `accent` and `accentSoft`.
 */
fun richText(text: String, query: String?, linkColor: Color, highlight: Color): AnnotatedString = buildAnnotatedString {
  append(text)
  for (m in URL.findAll(text)) {
    val raw = m.value
    val url = if (raw.startsWith("www.", ignoreCase = true)) "https://$raw" else raw
    addLink(
      LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))),
      m.range.first, m.range.last + 1,
    )
  }
  val q = query?.trim().orEmpty()
  if (q.isNotEmpty()) {
    var i = text.indexOf(q, ignoreCase = true)
    while (i >= 0) {
      addStyle(SpanStyle(background = highlight, fontWeight = FontWeight.SemiBold), i, i + q.length)
      i = text.indexOf(q, i + q.length, ignoreCase = true)
    }
  }
}
