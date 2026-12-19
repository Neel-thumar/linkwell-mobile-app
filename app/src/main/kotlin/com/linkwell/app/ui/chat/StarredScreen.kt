package com.linkwell.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ChatKey
import com.linkwell.app.app
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.EmptyState
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.app.ui.components.richText
import kotlinx.coroutines.launch

/** Starred messages of one chat ([chatId]) or of every chat (null). Tap to jump to the message. */
@Composable
fun StarredScreen(chatId: String?, open: (NavKey) -> Unit, back: () -> Unit) {
  val dao = LocalContext.current.app.container.db.chats()
  val list by remember(chatId) { dao.starred(chatId) }.collectAsStateWithLifecycle(emptyList())
  val colors = MaterialTheme.colorScheme
  Column(Modifier.fillMaxSize().background(colors.background)) {
    ScreenHeader("Starred messages", back, subtitle = if (list.isEmpty()) null else "${list.size} starred")
    if (list.isEmpty()) {
      Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState("No starred messages", "Long-press a message and tap Star to find it here later.")
      }
      return@Column
    }
    LazyColumn(contentPadding = PaddingValues(16.dp)) {
      items(list, key = { it.localId }) { hit ->
        Column(
          Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(20.dp)).background(colors.surface)
            .clickable { open(ChatKey(hit.chatId, focus = hit.localId)) }.padding(14.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(if (hit.mine) "You" else hit.senderName, 28.dp)
            Spacer(Modifier.width(10.dp))
            Text(
              (if (hit.mine) "You" else hit.senderName) + if (chatId == null) "  ›  ${hit.chatTitle}" else "",
              style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Text(shortTime(hit.createdAt), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            IconButton(onClick = { AppScope.launch { dao.unstar(hit.localId) } }, Modifier.size(32.dp)) {
              Icon(LwIcons.StarFill, "Unstar", Modifier.size(18.dp), tint = colors.primary)
            }
          }
          Spacer(Modifier.height(6.dp))
          Text(richText(hit.body, null, colors.primary, colors.primaryContainer), style = MaterialTheme.typography.bodyLarge, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
      }
    }
  }
}
