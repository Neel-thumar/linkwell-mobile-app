package com.linkwell.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Decoded pictures of messages, bounded by bytes (an eighth of the app's memory, 8 to 48 MB).
 * Pictures are decoded to the size asked for, not more. Files are written once and never changed,
 * so a path is a safe key. Ask for few different sizes: each is kept separately.
 */
class ImageCache {
  private val limit = (Runtime.getRuntime().maxMemory() / 8).coerceIn(8L shl 20, 48L shl 20).toInt()
  private val memory = object : LruCache<String, ImageBitmap>(limit) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().allocationByteCount
  }
  /** Two at a time: a fling must not start twenty decoders and squeeze the frame. */
  private val slots = Semaphore(2)

  private fun key(path: String, maxSide: Int) = "$maxSide:$path"

  /** The picture if it is already decoded; use it as the first value so a row does not flash. */
  fun peek(path: String, maxSide: Int): ImageBitmap? = memory.get(key(path, maxSide))

  /** The picture at [path] with its longest side at most [maxSide] pixels; null when it cannot be read. */
  suspend fun file(path: String, maxSide: Int): ImageBitmap? =
    load(key(path, maxSide)) { decode(maxSide) { o -> if (File(path).exists()) BitmapFactory.decodeFile(path, o) else null } }

  fun peekThumb(id: String): ImageBitmap? = memory.get("thumb:$id")

  /** The small preview inside a message ([base64]); [id] is the message's local id. */
  suspend fun thumb(id: String, base64: String): ImageBitmap? = load("thumb:$id") {
    val bytes = Base64.decode(base64, Base64.DEFAULT)
    decode(MAX_THUMB) { o -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) }
  }

  private suspend fun load(key: String, decode: () -> Bitmap?): ImageBitmap? {
    memory.get(key)?.let { return it }
    return withContext(Dispatchers.IO) {
      slots.withPermit {
        // Another row may have decoded it while this one waited.
        memory.get(key) ?: runCatching { decode() }.getOrNull()?.asImageBitmap()?.also {
          // One huge picture (the photo viewer) must not push out everything else.
          if (it.asAndroidBitmap().allocationByteCount <= limit / 4) memory.put(key, it)
        }
      }
    }
  }

  fun clear() = memory.evictAll()
  /** Android wants memory back while the app stays open. */
  fun trim() = memory.trimToSize(limit / 4)

  companion object {
    private const val MAX_THUMB = 320

    /** Decodes straight to at most [maxSide]: power-of-two sampling first, then the exact scale, in one pass. */
    internal fun decode(maxSide: Int, read: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
      val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      read(o)
      val longest = maxOf(o.outWidth, o.outHeight)
      if (longest <= 0) return null
      o.inJustDecodeBounds = false
      o.inSampleSize = sampleFor(longest, maxSide)
      val sampled = longest / o.inSampleSize
      if (sampled > maxSide) { o.inScaled = true; o.inDensity = sampled; o.inTargetDensity = maxSide }
      return read(o)?.also { it.density = Bitmap.DENSITY_NONE }
    }

    /** Largest power of two that keeps the picture at least [maxSide] long. */
    internal fun sampleFor(longest: Int, maxSide: Int): Int {
      var s = 1
      while (longest / (s * 2) >= maxSide) s *= 2
      return s
    }
  }
}
