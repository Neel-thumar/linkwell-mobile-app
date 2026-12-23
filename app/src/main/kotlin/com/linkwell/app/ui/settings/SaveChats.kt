package com.linkwell.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.linkwell.app.app
import com.linkwell.app.data.LocalCounts
import com.linkwell.app.data.allChatsFileName
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.clockTime
import com.linkwell.app.ui.common.plural
import com.linkwell.app.ui.components.ButtonKind
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.OutputStream
import java.time.Instant

sealed interface SaveState {
  data object Idle : SaveState
  data class Saving(val done: Int, val total: Int) : SaveState
  /** The file was written and closed without an error. [counts]: what was on the phone when it started. */
  data class Saved(val counts: LocalCounts, val at: Instant) : SaveState
  data object Failed : SaveState
}

/**
 * "Save my chats". Its state belongs to the app, not to a page: the file picker, the app lock or a rotation may
 * replace the page while the file is written, and nobody may be left guessing whether it finished before signing out.
 */
object ChatSaver {
  private val _state = MutableStateFlow<SaveState>(SaveState.Idle)
  val state: StateFlow<SaveState> = _state.asStateFlow()

  fun start(context: Context, uri: Uri) {
    val app = context.applicationContext
    synchronized(this) {
      if (_state.value is SaveState.Saving) return
      _state.value = SaveState.Saving(0, 0)
    }
    AppScope.launch {
      _state.value = try {
        val counts = app.app.container.localCounts()
        writeCopy({ openForWriting(app, uri) }, app.app.container::saveAllChats) { done, total -> _state.value = SaveState.Saving(done, total) }
        SaveState.Saved(counts, Instant.now())
      } catch (e: Exception) {
        // Half a file must not be mistaken for a copy.
        runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
        SaveState.Failed
      }
    }
  }

  /** After signing out: the result was about someone else's chats. */
  fun forget() { _state.value = SaveState.Idle }

  // "wt" also empties a file that was picked again; not every place supports it.
  private fun openForWriting(context: Context, uri: Uri): OutputStream? =
    runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull() ?: context.contentResolver.openOutputStream(uri)
}

/** Writes and closes the copy. Returns only when all of it was written: a place that cannot be opened, written or closed throws. */
internal suspend fun writeCopy(open: () -> OutputStream?, write: suspend (OutputStream, (Int, Int) -> Unit) -> Unit, onChat: (done: Int, total: Int) -> Unit) {
  val out = open() ?: throw IOException("The place for the copy could not be opened")
  out.use { write(it, onChat); it.flush() }
}

/** Asks where to put the copy, then [ChatSaver] writes it. Show [SaveChatsButton] or [ChatSaver.state] on the page. */
@Composable
fun rememberSaveAllChats(snackbar: SnackbarHostState): () -> Unit {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
    uri?.let { ChatSaver.start(context, it) }
  }
  return remember(picker, snackbar) {
    {
      try {
        picker.launch(allChatsFileName())
      } catch (e: ActivityNotFoundException) {
        scope.launch { snackbar.showSnackbar("This phone has no app to save files with.") }
      }
    }
  }
}

/** What the page says about the copy. [now]: what is on the phone at this moment. */
internal fun saveStateText(state: SaveState, now: LocalCounts?): String = when (state) {
  SaveState.Idle -> "Puts the text of all chats in one file. The file isn't locked: anyone who has it can read it. Photos and files aren't in it."
  is SaveState.Saving -> if (state.total == 0) "Saving…" else "Saving chat ${(state.done + 1).coerceAtMost(state.total)} of ${state.total}…"
  is SaveState.Saved -> "Saved ${plural(state.counts.chats, "chat")} at ${clockTime(state.at.toString())}, without photos and files. " +
    if (now != null && now != state.counts) "Something changed since then. Save again to include it." else "Anyone who has the file can read it."
  SaveState.Failed -> "Your chats were not saved. Check that there is enough space, or pick another place."
}

/** The button with its result under it, so success or failure stays visible. */
@Composable
internal fun SaveChatsButton(state: SaveState, now: LocalCounts?, onSave: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
  val c = LinkWellTheme.colors
  Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s)) {
    LwButton(
      when (state) { is SaveState.Saved -> "Save my chats again"; SaveState.Failed -> "Try saving again"; else -> "Save my chats" }, onSave, Modifier.fillMaxWidth(), ButtonKind.Secondary,
      icon = LwIcons.Export, enabled = enabled, busy = state is SaveState.Saving, busyText = "Saving my chats",
    )
    ResultLine(
      saveStateText(state, now), when (state) { is SaveState.Saved -> LwIcons.CheckCircle; SaveState.Failed -> LwIcons.Error; else -> null },
      if (state == SaveState.Failed) c.danger else if (state is SaveState.Saved) c.ink else c.inkSoft,
      Modifier.semantics { if (state !is SaveState.Saving) liveRegion = LiveRegionMode.Polite },
    )
  }
}

@Composable
internal fun Explain(text: String, modifier: Modifier = Modifier) =
  Text(text, style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.inkSoft, modifier = modifier)
