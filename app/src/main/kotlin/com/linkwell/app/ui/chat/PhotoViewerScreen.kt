package com.linkwell.app.ui.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.ImageSizes
import com.linkwell.app.ui.common.clockTime
import com.linkwell.app.ui.common.openOr
import com.linkwell.app.ui.common.rememberRunner
import com.linkwell.app.ui.components.LwIconButton
import com.linkwell.app.ui.components.LwIcons
import com.linkwell.app.ui.components.LwSnackbarHost
import com.linkwell.app.ui.components.Spinner
import com.linkwell.app.ui.theme.CallColors
import com.linkwell.app.ui.theme.Motion
import com.linkwell.app.ui.theme.Space
import com.linkwell.app.ui.theme.SystemBarIcons
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.ChatMessage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val MAX_ZOOM = 6f

internal data class PhotoState(
  val img: ImageBitmap? = null,
  /** Not on this phone, or not readable. */
  val missing: Boolean = false, val from: String = "", val date: String = "", val caption: String? = null, val canUse: Boolean = false,
)

/** One photo, full screen: pinch to zoom, drag when zoomed, double-tap to zoom in or out, tap to hide the bars; share or save. */
@Composable
fun PhotoViewerScreen(chatId: String, localId: String, back: () -> Unit) {
  val context = LocalContext.current
  val container = context.app.container
  val dao = container.db.chats()
  val snackbar = remember { SnackbarHostState() }
  val runner = rememberRunner(snackbar)
  val scope = rememberCoroutineScope()
  var file by remember { mutableStateOf<Attachment?>(null) }
  val state by produceState(PhotoState(), localId) {
    dao.messageByLocalId(localId)?.toModel()?.let { value = value.copy(from = if (it.mine) "You" else it.senderName, date = photoDate(it), caption = it.body?.takeIf(String::isNotBlank)) }
    dao.attachmentFlow(localId).collectLatest { row ->
      val a = row?.toModel()
      file = a
      val path = a?.path
      if (path == null) { value = value.copy(img = null, missing = true, canUse = false); return@collectLatest }
      // The size the bubble showed is often there already: no black moment.
      if (value.img == null) value = value.copy(img = container.images.peek(path, ImageSizes.BUBBLE), missing = false)
      val full = container.images.file(path, ImageSizes.FULL)
      value = value.copy(img = full ?: value.img, missing = full == null && value.img == null, canUse = full != null)
    }
  }
  val mime = file?.mime ?: "image/jpeg"
  val saveFile = rememberLauncherForActivityResult(remember(mime) { ActivityResultContracts.CreateDocument(mime) }) { uri ->
    // Read again: Android may have rebuilt this screen while the picker was open.
    if (uri != null) runner.run(onDone = { snackbar.showSnackbar("Photo saved") }) { FileActions.copyTo(context, checkNotNull(dao.attachment(localId)).toModel(), uri) }
  }
  PhotoContent(
    state, snackbar, back, onShare = { file?.let { FileActions.share(context, it, null) } },
    onSave = { file?.let { f -> saveFile.openOr(f.name.ifBlank { "photo.jpg" }) { words -> scope.launch { snackbar.showSnackbar(words) } } } },
  )
}

private fun photoDate(m: ChatMessage): String {
  val zone = ZoneId.systemDefault()
  val day = runCatching { Instant.parse(m.createdAt).atZone(zone).toLocalDate() }.getOrNull() ?: return ""
  return "${dayLabel(day, LocalDate.now(zone))}, ${clockTime(m.createdAt)}"
}

/** Keeps a zoomed picture on the screen: it can be dragged until its edge reaches the edge of [box], not further. [fitted]: its size at zoom 1. */
internal fun boundPan(pan: Offset, zoom: Float, box: Size, fitted: Size): Offset {
  val x = ((fitted.width * zoom - box.width) / 2).coerceAtLeast(0f)
  val y = ((fitted.height * zoom - box.height) / 2).coerceAtLeast(0f)
  return Offset(pan.x.coerceIn(-x, x), pan.y.coerceIn(-y, y))
}

/** The size of a [width] x [height] picture shown whole in [box]. */
internal fun fitted(width: Int, height: Int, box: Size): Size {
  if (width <= 0 || height <= 0) return Size.Zero
  val f = minOf(box.width / width, box.height / height)
  return Size(width * f, height * f)
}

@Composable
internal fun PhotoContent(s: PhotoState, snackbar: SnackbarHostState, back: () -> Unit, onShare: () -> Unit, onSave: () -> Unit) {
  SystemBarIcons(dark = false)
  var bars by remember { mutableStateOf(true) }
  LaunchedEffect(s.missing) { if (s.missing) bars = true }
  Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
    when {
      s.img != null -> Zoomable(s.img, "Photo from ${s.from}", onTap = { bars = !bars })
      s.missing -> Text(
        "This photo is no longer on this phone.", style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center,
        modifier = Modifier.align(Alignment.Center).padding(Space.xxl),
      )
      else -> Spinner(Space.huge, Color.White, Modifier.align(Alignment.Center))
    }
    AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter), enter = fadeIn(Motion.spec(Motion.QUICK)), exit = fadeOut(Motion.spec(Motion.QUICK))) {
      Row(Modifier.fillMaxWidth().background(CallColors.scrim).statusBarsPadding().padding(horizontal = 6.dp, vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        LwIconButton(LwIcons.ArrowBack, "Back", back, tint = Color.White)
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
          Text(s.from, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
          if (s.date.isNotEmpty()) Text(s.date, color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
        if (s.canUse) {
          LwIconButton(LwIcons.Share, "Share", onShare, tint = Color.White)
          LwIconButton(LwIcons.Download, "Save to this phone", onSave, tint = Color.White)
        }
      }
    }
    if (s.caption != null) AnimatedVisibility(bars, Modifier.align(Alignment.BottomCenter), enter = fadeIn(Motion.spec(Motion.QUICK)), exit = fadeOut(Motion.spec(Motion.QUICK))) {
      Text(
        s.caption, style = MaterialTheme.typography.bodyLarge, color = Color.White,
        modifier = Modifier.fillMaxWidth().background(CallColors.scrim).navigationBarsPadding().heightIn(max = 200.dp).verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter, vertical = Space.m),
      )
    }
    LwSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
  }
}

@Composable
private fun Zoomable(img: ImageBitmap, label: String, onTap: () -> Unit) {
  var zoom by remember { mutableFloatStateOf(1f) }
  var pan by remember { mutableStateOf(Offset.Zero) }
  var box by remember { mutableStateOf(Size.Zero) }
  val picture by rememberUpdatedState(img)
  val tap by rememberUpdatedState(onTap)
  /** Zooms so that what is under [at] stays under the finger. */
  fun zoomTo(next: Float, at: Offset, move: Offset = Offset.Zero) {
    val z = next.coerceIn(1f, MAX_ZOOM)
    val fromCentre = at - Offset(box.width / 2, box.height / 2)
    pan = boundPan((pan - fromCentre) * (z / zoom) + fromCentre + move, z, box, fitted(picture.width, picture.height, box))
    zoom = z
  }
  val transform = rememberTransformableState { at, change, move, _ -> zoomTo(zoom * change, if (at.isSpecified) at else Offset(box.width / 2, box.height / 2), move) }
  Image(
    img, label,
    Modifier.fillMaxSize().onSizeChanged { box = it.toSize() }
      .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoomTo(if (zoom > 1f) 1f else 2.5f, it) }, onTap = { tap() }) }
      .transformable(transform)
      .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y },
    contentScale = ContentScale.Fit,
  )
}
