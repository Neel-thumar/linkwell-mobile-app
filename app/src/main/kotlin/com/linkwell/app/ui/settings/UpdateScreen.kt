package com.linkwell.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.ui.common.MarkdownText
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.GradientButton
import com.linkwell.app.ui.components.LinkWellMark
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.ScreenHeader
import com.linkwell.app.ui.components.TonalButton
import com.linkwell.app.update.UpdateState
import com.linkwell.core.update.AppRelease

/** Current version, "Check for updates", and for a newer version: what's new, download, install. */
@Composable
fun UpdateScreen(back: () -> Unit) {
  val context = LocalContext.current
  val updates = context.app.updates
  val state by updates.state.collectAsStateWithLifecycle()
  val uri = LocalUriHandler.current
  // Re-read "Install unknown apps" when coming back from Android's settings.
  var canInstall by remember { mutableStateOf(updates.canInstall()) }
  val lifecycle = LocalLifecycleOwner.current
  DisposableEffect(lifecycle) {
    val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) canInstall = updates.canInstall() }
    lifecycle.lifecycle.addObserver(o)
    onDispose { lifecycle.lifecycle.removeObserver(o) }
  }

  Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    ScreenHeader("App updates", back)
    Column(
      Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // This version.
      Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        LinkWellMark(72.dp)
        Spacer(Modifier.height(12.dp))
        Text("LinkWell ${updates.currentVersion}", style = MaterialTheme.typography.headlineSmall)
        Text(
          when (val s = state) {
            is UpdateState.UpToDate -> "You're on the latest version"
            is UpdateState.Available, is UpdateState.Downloading, is UpdateState.Ready -> "A newer version is available"
            UpdateState.Checking -> "Checking…"
            else -> "Installed version"
          },
          style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      when (val s = state) {
        UpdateState.Idle, is UpdateState.UpToDate -> {
          TonalButton("Check for updates", { updates.checkNow() }, Modifier.fillMaxWidth(), icon = LwIcons.Download)
          Text(
            "LinkWell checks quietly by itself about once a day and only shows a small note when there is something new.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
          )
        }
        UpdateState.Checking -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is UpdateState.Failed -> {
          Text(s.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
          s.release?.let { ReleaseCard(it) }
          TonalButton("Try again", { s.release?.let(updates::download) ?: updates.checkNow() }, Modifier.fillMaxWidth())
        }
        is UpdateState.Available -> {
          ReleaseCard(s.release)
          GradientButton("Download and install", { updates.download(s.release) }, Modifier.fillMaxWidth(), icon = LwIcons.Download)
          TextButton(onClick = { uri.openUri(s.release.pageUrl) }, modifier = Modifier.fillMaxWidth()) { Text("Open the release page") }
        }
        is UpdateState.Downloading -> {
          ReleaseCard(s.release)
          Text("Downloading… ${(s.progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
          LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth().height(8.dp), drawStopIndicator = {})
        }
        is UpdateState.Ready -> {
          ReleaseCard(s.release)
          if (!canInstall) {
            Text(
              "One more step: allow LinkWell to install updates. Android asks this once.",
              style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            GradientButton("Allow updates", { context.startActivity(updates.permissionIntent()) }, Modifier.fillMaxWidth(), icon = LwIcons.Shield)
          } else {
            GradientButton("Install update", { context.startActivity(updates.installIntent(s.file)) }, Modifier.fillMaxWidth(), icon = LwIcons.Check)
            Text(
              "Android shows its installer: tap Install. Your chats, keys and settings stay as they are.",
              style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }
      Spacer(Modifier.height(24.dp))
    }
  }
}

@Composable
private fun ReleaseCard(r: AppRelease) {
  val context = LocalContext.current
  Column(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(24.dp)).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(10.dp).background(Color(0xFF22C55E), CircleShape))
      Text("  LinkWell ${r.version}", style = MaterialTheme.typography.titleLarge)
    }
    Text(
      listOfNotNull(
        r.publishedAt.takeIf { it.isNotBlank() }?.let { "Released " + shortTime(it) },
        android.text.format.Formatter.formatShortFileSize(context, r.sizeBytes).takeIf { r.sizeBytes > 0 },
      ).joinToString(" · "),
      style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    if (r.notes.isNotBlank()) MarkdownText(r.notes)
    else Text("Bug fixes and improvements.", style = MaterialTheme.typography.bodyMedium)
  }
}
