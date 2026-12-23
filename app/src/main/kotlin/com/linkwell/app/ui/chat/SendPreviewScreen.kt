package com.linkwell.app.ui.chat

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkwell.app.LinkWellApp
import com.linkwell.app.SendContent
import com.linkwell.app.Session
import com.linkwell.app.app
import com.linkwell.app.ui.common.AppScope
import com.linkwell.app.ui.common.ImageSizes
import com.linkwell.app.ui.common.ImageTools
import com.linkwell.app.ui.common.plural
import com.linkwell.app.ui.common.sizeText
import com.linkwell.app.ui.components.FileTile
import com.linkwell.app.ui.components.LwButton
import com.linkwell.app.ui.components.LwField
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwScreen
import com.linkwell.app.ui.components.MediaFrame
import com.linkwell.app.ui.components.Notice
import com.linkwell.app.ui.components.NoticeKind
import com.linkwell.app.ui.components.Removable
import com.linkwell.app.ui.components.Transfer
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.app.ui.theme.Space
import com.linkwell.core.chat.FileMeta
import com.linkwell.core.crypto.FileCrypto
import com.linkwell.core.hub.HubException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Two at a time: ten big photos at once would not fit in memory. */
private val decoding = Dispatchers.IO.limitedParallelism(2)

/** Name and size of a picked file. */
@Immutable
data class PickedFile(val name: String, val detail: String)

/** What was picked and whether it is on its way; survives rotation, so nothing is sent twice. */
internal class SendPreviewModel(private val app: LinkWellApp, private val session: Session, private val chatId: String, private val content: SendContent) : ViewModel() {
  val items = mutableStateListOf<Uri>().apply { addAll(content.uris) }
  /** The caption is the chat's draft: going back keeps it in the composer. */
  val draft = Drafts.of(app.container, session, chatId)
  var file by mutableStateOf<PickedFile?>(null)
    private set
  var error by mutableStateOf<String?>(null)
    private set
  var busy by mutableStateOf(false)
    private set
  /** Handed over to the engine: the chat shows the rest. */
  var done by mutableStateOf(false)
    private set
  /** The caption as it was sent: the page still shows it while it closes. */
  var leaving by mutableStateOf<String?>(null)
    private set
  private val limit = session.caps.blobMaxBytes - FileCrypto.OVERHEAD
  private var job: Job? = null

  init {
    if (draft.text.isBlank() && content.caption.isNotBlank()) draft.type(content.caption)
    if (!content.photos) viewModelScope.launch {
      runCatching { withContext(Dispatchers.IO) { FileActions.describe(app, content.uris.first()) } }
        .onSuccess { (name, size) ->
          file = PickedFile(name, listOfNotNull(fileKind(name), size?.let { sizeText(app, it) }).joinToString(" · "))
          if (size != null && size > limit) error = tooBig(limit / (1024 * 1024))
        }.onFailure { error = CANT_READ_FILE }
    }
  }

  fun remove(uri: Uri) { items.remove(uri); error = null; FileActions.dropCapture(app, uri) }

  /** Everything is read and made ready first, so a picture that cannot be opened is said here, before anything went out. */
  fun send() {
    if (busy || done || items.isEmpty()) return
    busy = true
    error = null
    val picked = items.toList()
    job = AppScope.launch {
      try {
        val ready = coroutineScope {
          picked.map { async(decoding) { if (content.photos) FileActions.preparePhoto(app, it) else FileActions.readDocument(app, it, limit) } }.awaitAll()
        }
        withContext(Dispatchers.Main) {
          leaving = draft.text
          val caption = draft.text.trim().ifEmpty { null }
          draft.type("")
          draft.reply = null
          handOver(ready, caption)
          picked.forEach { FileActions.dropCapture(app, it) }
          done = true
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Throwable) { // also OutOfMemoryError from a huge picture
        withContext(Dispatchers.Main) {
          busy = false
          error = if (e is FileTooBig) tooBig(e.limitMb) else if (content.photos && items.size > 1) CANT_READ_PHOTO else if (content.photos) CANT_READ_ONE else CANT_READ_FILE
        }
      }
    }
  }

  /** Caption and answered message go with the first one. From here each has its own bubble, with its own progress and "Try again". */
  private fun handOver(ready: List<Pair<ByteArray, FileMeta>>, caption: String?) {
    AppScope.launch {
      var before: Job? = null
      ready.forEachIndexed { i, (bytes, meta) ->
        val after = before
        before = launch {
          try {
            session.engine.sendFile(chatId, bytes, meta, caption.takeIf { i == 0 }, content.replyTo.takeIf { i == 0 }, after)
          } catch (e: HubException) {
            // Its bubble says "Not sent".
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            // No bubble was made (storage full, say), and this page is gone.
            withContext(Dispatchers.Main) { Toast.makeText(app, "Couldn't send ${if (content.photos) "a photo" else "the file"}. Pick it again.", Toast.LENGTH_LONG).show() }
          }
        }
        // The rows are sorted by the time they are made: keeps the order in which they were picked.
        delay(30)
      }
    }
  }

  /** Back: nothing was sent, a photo just taken is dropped. */
  fun cancel() {
    if (done) return
    job?.cancel()
    items.forEach { FileActions.dropCapture(app, it) }
  }

  private fun tooBig(mb: Long) = "This file is too big. The limit is $mb MB."

  private companion object {
    const val CANT_READ_FILE = "This file can't be opened. Pick another one."
    const val CANT_READ_ONE = "This photo can't be opened. Go back and pick another one."
    const val CANT_READ_PHOTO = "One of these photos can't be opened. Remove it and try again."
  }
}

/** What was picked, before it is sent. Nothing leaves the phone without a tap on Send. [back] sends nothing. Spec 4.6. */
@Composable
fun SendPreviewScreen(chatId: String, content: SendContent, back: () -> Unit, sent: () -> Unit) {
  val app = LocalContext.current.app
  val session = app.container.session.collectAsStateWithLifecycle().value ?: return
  val model = viewModel { SendPreviewModel(app, session, chatId, content) }
  val leave by rememberUpdatedState(back)
  val finish by rememberUpdatedState(sent)
  LaunchedEffect(model.done) { if (model.done) finish() }
  LaunchedEffect(model.items.isEmpty()) { if (model.items.isEmpty()) leave() }
  BackHandler { model.cancel(); back() }
  LifecycleStartEffect(model) { onStopOrDispose { model.draft.flush() } }
  SendPreviewContent(
    if (content.photos) model.items else emptyList(), model.file.takeIf { !content.photos }, model.leaving ?: model.draft.text, model.draft::type, model.error, model.busy,
    canSend = model.error == null && model.items.isNotEmpty(), onRemove = model::remove, onSend = model::send, back = { model.cancel(); back() },
  )
}

@Composable
internal fun SendPreviewContent(
  photos: List<Uri>, file: PickedFile?, caption: String, onCaption: (String) -> Unit, error: String?, busy: Boolean, canSend: Boolean,
  onRemove: (Uri) -> Unit, onSend: () -> Unit, back: () -> Unit,
) {
  LwScreen(
    title = when { photos.isEmpty() -> "Send this file?"; photos.size == 1 -> "Send this photo?"; else -> "Send ${plural(photos.size, "photo")}?" },
    back = back, closes = true,
    bottom = {
      LwField(
        caption, onCaption, "Add a message", placeholder = "Optional", enabled = !busy, singleLine = false, maxLength = maxOf(4000, caption.length),
        capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default,
      )
      LwButton("Send", onSend, Modifier.fillMaxWidth(), icon = LwIcons.Send, enabled = canSend, busy = busy)
    },
  ) {
    error?.let { Notice(it, icon = LwIcons.Warning, kind = NoticeKind.Danger) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
      if (photos.size == 1) Photo(photos.first(), 1, null, busy, onRemove = null)
      else photos.chunked(2).forEachIndexed { row, pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
          pair.forEachIndexed { i, uri -> Photo(uri, row * 2 + i + 1, 1f, busy, { onRemove(uri) }, Modifier.weight(1f)) }
          if (pair.size == 1) Box(Modifier.weight(1f))
        }
      }
      file?.let { FileTile(it.name, it.detail, mine = false, transfer = Transfer.Ready, onTap = {}) }
      Text("Only people in this chat can open ${if (photos.size > 1) "them" else "it"}.", style = MaterialTheme.typography.bodyMedium, color = LinkWellTheme.colors.inkSoft)
    }
  }
}

/** [ratio] null: the picture's own. */
@Composable
private fun Photo(uri: Uri, number: Int, ratio: Float?, busy: Boolean, onRemove: (() -> Unit)?, modifier: Modifier = Modifier) {
  val picture = rememberPicked(uri)
  val frame: @Composable () -> Unit = {
    MediaFrame("Photo $number", ratio ?: picture?.let { it.width.toFloat() / it.height } ?: 1.33f, Transfer.Ready, onClick = {}) {
      picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = if (ratio == null) ContentScale.Fit else ContentScale.Crop) }
    }
  }
  if (onRemove == null || busy) Box(modifier) { frame() } else Removable("photo $number", onRemove, modifier, frame)
}

@Composable
private fun rememberPicked(uri: Uri): ImageBitmap? {
  if (LocalInspectionMode.current) return null
  val context = LocalContext.current
  val picture by produceState<ImageBitmap?>(null, uri) {
    value = withContext(decoding) { runCatching { ImageTools.decode(context, uri, ImageSizes.BUBBLE).asImageBitmap() }.getOrNull() }
  }
  return picture
}
