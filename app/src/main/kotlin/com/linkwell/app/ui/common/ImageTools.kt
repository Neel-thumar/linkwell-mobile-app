package com.linkwell.app.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/** Picture helpers for profile photos and (later) photo messages. Android-only, so not in core. */
object ImageTools {

  /** Reads [uri] scaled so its longest side is at most [maxSide] (rotation from the file is applied). */
  fun decode(context: Context, uri: Uri, maxSide: Int): Bitmap {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val source = ImageDecoder.createSource(context.contentResolver, uri)
      return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val longest = max(info.size.width, info.size.height)
        if (longest > maxSide) {
          val f = maxSide.toFloat() / longest
          decoder.setTargetSize((info.size.width * f).toInt().coerceAtLeast(1), (info.size.height * f).toInt().coerceAtLeast(1))
        }
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // software: we compress it right away
        decoder.isMutableRequired = false
      }
    }
    // Android 8.x: BitmapFactory (no EXIF rotation; the photo picker on these versions is rare enough).
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    return context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
      ?: error("Couldn't read that picture")
  }

  /** The centre square of [bitmap], scaled to [side] pixels. */
  fun centerSquare(bitmap: Bitmap, side: Int): Bitmap {
    val s = min(bitmap.width, bitmap.height)
    val x = (bitmap.width - s) / 2
    val y = (bitmap.height - s) / 2
    val square = Bitmap.createBitmap(bitmap, x, y, s, s)
    return if (s == side) square else Bitmap.createScaledBitmap(square, side, side, true)
  }

  /** [bitmap] scaled down (never up) so its longest side is at most [maxSide]. */
  fun fit(bitmap: Bitmap, maxSide: Int): Bitmap {
    val longest = max(bitmap.width, bitmap.height)
    if (longest <= maxSide) return bitmap
    val f = maxSide.toFloat() / longest
    return Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt().coerceAtLeast(1), (bitmap.height * f).toInt().coerceAtLeast(1), true)
  }

  fun jpeg(bitmap: Bitmap, quality: Int): ByteArray =
    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

  /** JPEG at the best quality that stays within [maxBytes] (lowers quality, then size). */
  fun jpegWithin(bitmap: Bitmap, maxBytes: Int): ByteArray {
    var bmp = bitmap
    while (true) {
      for (q in intArrayOf(88, 80, 70, 60, 50, 40)) {
        val bytes = jpeg(bmp, q)
        if (bytes.size <= maxBytes) return bytes
      }
      if (min(bmp.width, bmp.height) <= 64) return jpeg(bmp, 40)
      bmp = Bitmap.createScaledBitmap(bmp, bmp.width * 3 / 4, bmp.height * 3 / 4, true)
    }
  }
}
