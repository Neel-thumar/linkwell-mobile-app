package com.linkwell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Top row of a pushed screen: back arrow, title (+ optional subtitle), actions. */
@Composable
fun ScreenHeader(title: String, back: () -> Unit, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
  Row(Modifier.statusBarsPadding().fillMaxWidth().padding(top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(onClick = back) { Icon(LwIcons.ArrowBack, "Back") }
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
      subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    actions()
  }
}

/** One action row in a bottom sheet. */
@Composable
fun SheetAction(label: String, icon: Painter, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 15.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(icon, null, Modifier.size(22.dp), tint = tint)
    Spacer(Modifier.width(18.dp))
    Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
  }
}

/**
 * Dialog with one text field (rename and similar). [confirm] gets the trimmed text;
 * an empty result is allowed only when [allowEmpty] (e.g. "clear my custom name").
 */
@Composable
fun TextInputDialog(
  title: String,
  body: String?,
  label: String,
  initial: String,
  icon: Painter,
  confirmText: String = "Save",
  allowEmpty: Boolean = false,
  maxLength: Int = 80,
  onDismiss: () -> Unit,
  confirm: (String) -> Unit,
) {
  var text by remember { mutableStateOf(initial) }
  AlertDialog(
    onDismissRequest = onDismiss,
    shape = RoundedCornerShape(28.dp),
    title = { Text(title) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        body?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        LwTextField(text, { text = it.take(maxLength) }, label, icon)
      }
    },
    confirmButton = {
      TextButton(enabled = allowEmpty || text.isNotBlank(), onClick = { onDismiss(); confirm(text.trim()) }) { Text(confirmText) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

private val URL = Regex("""(?i)\b((?:https?://|www\.)[^\s<>"']+[^\s<>"'.,;:!?)\]}])""")

/**
 * Message text with tappable links and the search [query] highlighted.
 * Links open in the browser (LinkAnnotation.Url uses the platform UriHandler).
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

/** Small green "online" dot with a ring in the surface colour; place at an avatar's bottom end. */
@Composable
fun OnlineDot(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 14.dp) {
  androidx.compose.foundation.layout.Box(
    modifier.size(size).background(MaterialTheme.colorScheme.background, androidx.compose.foundation.shape.CircleShape)
      .padding(2.dp).background(Color(0xFF22C55E), androidx.compose.foundation.shape.CircleShape),
  )
}
