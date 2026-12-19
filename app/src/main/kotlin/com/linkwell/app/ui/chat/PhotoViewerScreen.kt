package com.linkwell.app.ui.chat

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.dp
import com.linkwell.app.app
import com.linkwell.app.data.db.toModel
import com.linkwell.app.ui.common.shortTime
import com.linkwell.app.ui.components.LwIcons
import kotlinx.coroutines.flow.map

/** One photo, full screen: pinch to zoom, drag when zoomed, double-tap to zoom in or out; share or save. */
@Composable
fun PhotoViewerScreen(chatId: String, localId: String, back: () -> Unit) {
  val context = LocalContext.current
  val dao = context.app.container.db.chats()
  val att by remember(localId) { dao.attachmentsFlow(chatId).map { l -> l.firstOrNull { it.messageLocalId == localId }?.toModel() } }
    .collectAsStateWithLifecycle(null)
  val a = att
  val img = rememberFileImage(a?.path, 2400)
  var scale by remember { mutableFloatStateOf(1f) }
  var offset by remember { mutableStateOf(Offset.Zero) }
  val transform = rememberTransformableState { zoom, pan, _ ->
    scale = (scale * zoom).coerceIn(1f, 6f)
    offset = if (scale == 1f) Offset.Zero else offset + pan
  }
  val saveFile = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.CreateDocument("image/jpeg"),
  ) { uri -> if (uri != null && a != null) runCatching { FileActions.copyTo(context, a, uri) } }

  Box(Modifier.fillMaxSize().background(Color.Black)) {
    if (img == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
    else Image(
      img, a?.name ?: "Photo",
      Modifier.fillMaxSize()
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f }) }
        .transformable(transform)
        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
      contentScale = ContentScale.Fit,
    )
    Row(
      Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).statusBarsPadding().padding(4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = back) { Icon(LwIcons.ArrowBack, "Back", tint = Color.White) }
      Column(Modifier.weight(1f)) {
        Text(a?.name.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      if (a?.path != null) {
        IconButton(onClick = { FileActions.share(context, a, null) }) { Icon(LwIcons.Share, "Share", tint = Color.White) }
        IconButton(onClick = { saveFile.launch(a.name.ifBlank { "photo.jpg" }) }) { Icon(LwIcons.Download, "Save", tint = Color.White) }
      }
    }
  }
}
