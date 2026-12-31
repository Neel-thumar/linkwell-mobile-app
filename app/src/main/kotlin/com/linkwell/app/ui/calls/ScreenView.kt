package com.linkwell.app.ui.calls

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoSink
import org.webrtc.VideoTrack

/** How the shared screen of a computer is looked at: two fingers zoom and move, a double tap goes in and out, a tap hides the buttons. */
@Stable
internal class ScreenZoom {
  var scale by mutableFloatStateOf(1f); private set
  var offset by mutableStateOf(Offset.Zero); private set
  var bare by mutableStateOf(false); private set

  /** [at] stays under the fingers. Never further than the edge of the page. */
  fun change(zoom: Float, pan: Offset, at: Offset, page: IntSize) {
    val next = (scale * zoom).coerceIn(1f, 6f)
    val fromMiddle = at - Offset(page.width / 2f, page.height / 2f)
    val moved = fromMiddle - (fromMiddle - offset) * (next / scale) + pan
    val x = page.width * (next - 1) / 2; val y = page.height * (next - 1) / 2
    scale = next
    offset = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
  }

  val gestures: Modifier = Modifier
    .pointerInput(this) { detectTransformGestures { at, pan, zoom, _ -> change(zoom, pan, at, size) } }
    .pointerInput(this) { detectTapGestures(onDoubleTap = { change(if (scale > 1.05f) 1f / scale else 2.5f, Offset.Zero, it, size) }, onTap = { bare = !bare }) }
}

/** The whole picture of [track], never cut off. A TextureView, because a SurfaceView does not follow a moving layer. */
@Composable
internal fun ScreenView(track: VideoTrack, egl: EglBase.Context, zoom: ScreenZoom, modifier: Modifier = Modifier) {
  var ratio by remember { mutableFloatStateOf(16f / 9f) }
  val renderer = remember { EglRenderer("lw-screen").apply { init(egl, EglBase.CONFIG_PLAIN, GlRectDrawer()) } }
  Box(modifier, contentAlignment = Alignment.Center) {
    AndroidView(
      factory = { context ->
        TextureView(context).apply {
          surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { renderer.createEglSurface(s) }
            override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
            // The renderer's thread may still draw on it: it gives the surface back itself.
            override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { renderer.releaseEglSurface { s.release() }; return false }
            override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
          }
        }
      },
      modifier = Modifier.graphicsLayer { scaleX = zoom.scale; scaleY = zoom.scale; translationX = zoom.offset.x; translationY = zoom.offset.y }.aspectRatio(ratio),
    )
  }
  DisposableEffect(track, renderer) {
    val sink = VideoSink { f -> if (f.rotatedHeight > 0) { val r = f.rotatedWidth.toFloat() / f.rotatedHeight; if (r != ratio) ratio = r }; renderer.onFrame(f) }
    runCatching { track.addSink(sink) }
    // The track may already be disposed when the call closed first.
    onDispose { runCatching { track.removeSink(sink) } }
  }
  DisposableEffect(renderer) { onDispose { renderer.release() } }
}
