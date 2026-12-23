package com.linkwell.app.ui.share

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.ShareContent
import com.linkwell.app.app
import com.linkwell.app.data.db.updatePrefs
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwTextField
import com.linkwell.app.ui.components.ScreenHeader
import kotlinx.coroutines.launch

/**
 * Pick a chat for shared or forwarded text. The text becomes the chat's draft (added
 * to any existing draft), so the user still sees and sends it: nothing goes out unseen.
 */
@Composable
fun SharePickerScreen(content: ShareContent, back: () -> Unit, picked: (String) -> Unit) {
  val dao = LocalContext.current.app.container.db.chats()
  val rows by remember { dao.chatRows() }.collectAsStateWithLifecycle(emptyList())
  var query by remember { mutableStateOf("") }
  val usable = rows.filter { !it.gone && !it.readOnly && (query.isBlank() || it.title.contains(query.trim(), ignoreCase = true)) }
  val colors = MaterialTheme.colorScheme
  Column(Modifier.fillMaxSize().background(colors.background)) {
    ScreenHeader(if (content.forward) "Forward to…" else "Send to…", back)
    Text(
      content.text, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
      modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant).padding(14.dp),
    )
    LwTextField(query, { query = it }, "Search chats", LwIcons.Search, modifier = Modifier.padding(16.dp))
    LazyColumn {
      items(usable, key = { it.id }) { row ->
        Row(
          Modifier.fillMaxWidth().clickable {
            AppScope.launch { dao.updatePrefs(row.id) { p -> p.copy(draft = listOfNotNull(p.draft?.takeIf { it.isNotBlank() }, content.text).joinToString("\n")) } }
            picked(row.id)
          }.padding(horizontal = 20.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Avatar(row.title, 48.dp, icon = if (row.direct) null else LwIcons.Group)
          Spacer(Modifier.width(14.dp))
          Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
    }
  }
}
