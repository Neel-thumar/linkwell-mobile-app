package com.linkwell.app.ui.settings

import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linkwell.app.app
import com.linkwell.app.ui.common.MarkdownText
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.*
import com.linkwell.app.ui.theme.*
import com.linkwell.app.update.UpdateState
import com.linkwell.core.update.AppRelease
import kotlinx.coroutines.launch

/** This version, "Check for updates", and for a newer one: what's new, download, install. Checks are in UpdateManager. */
@Composable
fun UpdateScreen(back: () -> Unit) {
  val context = LocalContext.current
  val updates = context.app.updates
  val state by updates.state.collectAsStateWithLifecycle()
  val uri = LocalUriHandler.current
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  // Read again when coming back from Android's "Install unknown apps" page.
  var canInstall by remember { mutableStateOf(updates.canInstall()) }
  LifecycleResumeEffect(Unit) { canInstall = updates.canInstall(); onPauseOrDispose { } }
  fun say(text: String) { scope.launch { snackbar.showSnackbar(text) } }
  fun start(intent: () -> Intent) {
    if (runCatching { context.startActivity(intent()) }.isFailure) say("Your phone couldn't open that page. You can also get the update from the release page.")
  }
  UpdateContent(
    updates.currentVersion, state, canInstall, { Formatter.formatShortFileSize(context, it) }, snackbar,
    onCheck = { updates.checkNow() }, onDownload = updates::download,
    onPage = { r -> if (runCatching { uri.openUri(r.pageUrl) }.isFailure) say("This phone has no browser to open the page.") },
    onAllow = { start(updates::permissionIntent) },
    onInstall = { s ->
      // Android may empty the cache while a finished download waits.
      if (s.file.exists()) start { updates.installIntent(s.file) } else updates.download(s.release)
    },
    back = back,
  )
}

/** UpdateManager's own sentences pass; anything else is an exception's text and gets plain words. */
internal fun updateProblem(message: String): String =
  if (PROBLEMS.any { message.startsWith(it) }) message else "The download didn't finish. Check your internet and try again."

private val PROBLEMS = listOf(
  "Couldn't check for updates.", "The download was damaged.", "The downloaded file is not a valid app.", "This is the development build:",
  "The download is not LinkWell.", "The download is not newer", "The download is not signed by LinkWell.",
)

@Composable
internal fun UpdateContent(
  version: String, state: UpdateState, canInstall: Boolean, sizeText: (Long) -> String, snackbar: SnackbarHostState? = null,
  onCheck: () -> Unit, onDownload: (AppRelease) -> Unit, onPage: (AppRelease) -> Unit, onAllow: () -> Unit, onInstall: (UpdateState.Ready) -> Unit, back: () -> Unit,
) = LwScreen(title = "About and updates", back = back, snackbar = snackbar, bottom = updateActions(state, canInstall, onCheck, onDownload, onPage, onAllow, onInstall)) {
  val c = LinkWellTheme.colors
  Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.l), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
    LinkWellMark(72.dp)
    Text("LinkWell $version", style = MaterialTheme.typography.headlineSmall, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Space.m).semantics { heading() })
    Text(
      when (state) {
        is UpdateState.UpToDate -> "You have the newest version"
        is UpdateState.Available, is UpdateState.Downloading, is UpdateState.Ready -> "A newer version is ready to get"
        UpdateState.Checking -> "Checking…"
        else -> "This is the version on your phone"
      },
      style = MaterialTheme.typography.bodyMedium, color = c.inkSoft, textAlign = TextAlign.Center,
    )
  }
  when (state) {
    UpdateState.Idle, is UpdateState.UpToDate, UpdateState.Checking -> {
      Explain("LinkWell looks for updates by itself, about once a day. It shows a small note on the Chats page when there is one.", Modifier.padding(horizontal = Space.gutter))
      Explain("The letters are Atkinson Hyperlegible Next by the Braille Institute, made to be easy to read (SIL Open Font License).", Modifier.padding(horizontal = Space.gutter, vertical = Space.l))
    }
    is UpdateState.Failed -> {
      Notice(updateProblem(state.message), icon = LwIcons.Error, kind = NoticeKind.Danger)
      state.release?.let { WhatsNew(it, sizeText) }
    }
    is UpdateState.Available -> WhatsNew(state.release, sizeText)
    is UpdateState.Downloading -> WhatsNew(state.release, sizeText)
    is UpdateState.Ready -> {
      if (canInstall) Notice("Your phone asks you once more: tap Install. Your chats and settings stay as they are.", title = "Ready to install", icon = LwIcons.CheckCircle)
      else Notice("Allow LinkWell to install its updates. Your phone asks this only once.", title = "One more step", icon = LwIcons.Shield)
      WhatsNew(state.release, sizeText)
    }
  }
}

private fun updateActions(
  state: UpdateState, canInstall: Boolean, onCheck: () -> Unit, onDownload: (AppRelease) -> Unit, onPage: (AppRelease) -> Unit, onAllow: () -> Unit, onInstall: (UpdateState.Ready) -> Unit,
): @Composable ColumnScope.() -> Unit = {
  val wide = Modifier.fillMaxWidth()
  when (state) {
    UpdateState.Idle, is UpdateState.UpToDate, UpdateState.Checking ->
      LwButton("Check for updates", onCheck, wide, ButtonKind.Secondary, LwIcons.Refresh, busy = state == UpdateState.Checking, busyText = "Checking")
    is UpdateState.Available -> {
      LwButton("Download update", { onDownload(state.release) }, wide, icon = LwIcons.Download)
      LwButton("Open the release page", { onPage(state.release) }, wide, ButtonKind.Text)
    }
    is UpdateState.Downloading -> {
      Text("Downloading, ${(state.progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, color = LinkWellTheme.colors.ink)
      LinearProgressIndicator({ state.progress }, wide.height(8.dp), trackColor = LinkWellTheme.colors.sunken, drawStopIndicator = {})
    }
    is UpdateState.Ready ->
      if (canInstall) LwButton("Install update", { onInstall(state) }, wide, icon = LwIcons.Check)
      else LwButton("Allow updates", onAllow, wide, icon = LwIcons.Shield)
    is UpdateState.Failed -> {
      LwButton("Try again", { state.release?.let(onDownload) ?: onCheck() }, wide, icon = LwIcons.Refresh)
      state.release?.let { LwButton("Open the release page", { onPage(it) }, wide, ButtonKind.Text) }
    }
  }
}

@Composable
private fun WhatsNew(r: AppRelease, sizeText: (Long) -> String) = Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.m), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
  Text("What's new in ${r.version}", style = MaterialTheme.typography.titleLarge, color = LinkWellTheme.colors.ink, modifier = Modifier.semantics { heading() })
  val facts = listOfNotNull(r.publishedAt.takeIf { it.isNotBlank() }?.let { "From " + shortTime(it) }, r.sizeBytes.takeIf { it > 0 }?.let(sizeText))
  if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = LinkWellTheme.colors.inkSoft)
  MarkdownText(r.notes.ifBlank { "Small fixes and improvements." }, Modifier.padding(top = Space.s))
}
