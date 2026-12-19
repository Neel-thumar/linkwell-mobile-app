package com.linkwell.app.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.navigation3.runtime.NavKey
import com.linkwell.app.ChatInfoKey
import com.linkwell.app.app
import com.linkwell.app.data.db.ChatUsage
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.Avatar
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.app.ui.theme.LinkWellTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What LinkWell keeps on this phone: database size and messages per chat (biggest first).
 * Sizes per chat are estimates from stored text; the total is the real database file size.
 * Media will show here once the hub relays files (bridge request R-2).
 */
@Composable
fun StorageScreen(open: (NavKey) -> Unit, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val usage by remember { container.db.chats().usage() }.collectAsStateWithLifecycle(emptyList())
  var dbBytes by remember { mutableLongStateOf(0L) }
  var clear by remember { mutableStateOf<ChatUsage?>(null) }
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val lw = LinkWellTheme.colors
  LaunchedEffect(usage) {
    dbBytes = withContext(Dispatchers.IO) {
      listOf("linkwell.db", "linkwell.db-wal", "linkwell.db-shm").sumOf { context.getDatabasePath(it).length() } + container.media.totalBytes()
    }
  }
  val total = usage.sumOf { it.bytes }.coerceAtLeast(1)
  val messages = usage.sumOf { it.messages }

  Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
    Column(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
      ScreenHeader("Storage", back)
      LazyColumn(contentPadding = PaddingValues(16.dp)) {
        item {
          Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface).padding(20.dp)) {
            Text(Formatter.formatShortFileSize(context, dbBytes), style = MaterialTheme.typography.headlineMedium)
            Text("${com.linkwell.app.ui.common.plural(messages, "message")} and their files in ${com.linkwell.app.ui.common.plural(usage.size, "chat")} on this phone", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Text(
              "Your history lives only here: the server keeps just the newest messages for a short time. Export a chat from its info page to keep a copy.",
              style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Text(
            "Chats by size", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp),
          )
        }
        items(usage, key = { it.chatId }) { u ->
          Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { open(ChatInfoKey(u.chatId)) }.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Avatar(u.title, 44.dp, icon = if (u.direct) null else LwIcons.Group)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
              Row {
                Text(u.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("≈ " + Formatter.formatShortFileSize(context, u.bytes), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              Spacer(Modifier.height(6.dp))
              LinearProgressIndicator(
                progress = { u.bytes.toFloat() / total }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                drawStopIndicator = {},
              )
              Spacer(Modifier.height(4.dp))
              Text(com.linkwell.app.ui.common.plural(u.messages, "message"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { clear = u }, enabled = u.messages > 0) { Text("Clear", color = lw.danger) }
          }
        }
      }
    }
  }

  clear?.let { u ->
    AlertDialog(
      onDismissRequest = { clear = null },
      shape = RoundedCornerShape(28.dp),
      title = { Text("Clear ${u.title}?") },
      text = { Text("Its ${com.linkwell.app.ui.common.plural(u.messages, "message")} are deleted from this phone only. Others keep theirs.") },
      confirmButton = { TextButton(onClick = { clear = null; runner.run { container.clearHistory(u.chatId) } }) { Text("Clear", color = lw.danger) } },
      dismissButton = { TextButton(onClick = { clear = null }) { Text("Cancel") } },
    )
  }
}
