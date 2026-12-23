package com.linkwell.app.ui.chat

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.linkwell.app.ui.common.ImageTools
import com.linkwell.core.chat.Attachment
import com.linkwell.core.chat.FileMeta
import java.io.File

/** The picked file is over the limit; [limitMb] for the sentence. */
class FileTooBig(val limitMb: Long) : Exception("Too big")

/** Picks, prepares, opens and shares chat files. */
object FileActions {

  private fun authority(context: Context) = context.packageName + ".files"

  /** A content:// link another app may read (granted per intent) for a file of ours. */
  fun uriFor(context: Context, path: String): Uri = FileProvider.getUriForFile(context, authority(context), File(path))

  /** Opens a downloaded file in another app. False if no app can open it. */
  fun open(context: Context, a: Attachment): Boolean {
    val path = a.path ?: return false
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(context, path), a.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try { context.startActivity(Intent.createChooser(intent, a.name.ifBlank { "Open with" })); true } catch (e: ActivityNotFoundException) { false }
  }

  fun share(context: Context, a: Attachment, caption: String?) {
    val path = a.path ?: return
    val intent = Intent(Intent.ACTION_SEND).setType(a.mime).putExtra(Intent.EXTRA_STREAM, uriFor(context, path))
      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    caption?.let { intent.putExtra(Intent.EXTRA_TEXT, it) }
    context.startActivity(Intent.createChooser(intent, null))
  }

  /** Copies a downloaded file to a place the user chose (system "Save as" picker). */
  fun copyTo(context: Context, a: Attachment, target: Uri) {
    val path = a.path ?: return
    context.contentResolver.openOutputStream(target)?.use { out -> File(path).inputStream().use { it.copyTo(out) } }
  }

  /** Name and size of a picked document; size null when the provider doesn't say. */
  fun describe(context: Context, uri: Uri): Pair<String, Long?> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    var size: Long? = null
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
      if (c.moveToFirst()) {
        c.getString(0)?.let { name = it }
        if (!c.isNull(1)) size = c.getLong(1)
      }
    }
    return name to size
  }

  fun mimeOf(context: Context, uri: Uri, name: String): String =
    context.contentResolver.getType(uri)
      ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
      ?: "application/octet-stream"

  /** Reads a picked document whole, refusing it above [maxBytes] before reading when the size is known. */
  fun readDocument(context: Context, uri: Uri, maxBytes: Long): Pair<ByteArray, FileMeta> {
    val (name, size) = describe(context, uri)
    if (size != null && size > maxBytes) throw FileTooBig(maxBytes / (1024 * 1024))
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
      val out = java.io.ByteArrayOutputStream()
      val buf = ByteArray(64 * 1024)
      while (true) {
        val n = input.read(buf); if (n < 0) break
        out.write(buf, 0, n)
        if (out.size() > maxBytes) throw FileTooBig(maxBytes / (1024 * 1024))
      }
      out.toByteArray()
    } ?: error("Couldn't read that file")
    return bytes to FileMeta(mimeOf(context, uri, name), name.take(200))
  }

  /**
   * A photo prepared for sending: longest side 1600 px, JPEG (EXIF location and other metadata
   * are dropped by re-encoding), plus a small preview that travels inside the message.
   */
  fun preparePhoto(context: Context, uri: Uri): Pair<ByteArray, FileMeta> {
    val bmp = ImageTools.decode(context, uri, 1600)
    val bytes = ImageTools.jpeg(bmp, 82)
    val thumb = previewOf(bmp)
    // Gallery names are often just numbers: use a camera-style name instead.
    val jpgName = "IMG_" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".jpg"
    return bytes to FileMeta("image/jpeg", jpgName, bmp.width, bmp.height, thumb = thumb)
  }

  private fun cameraDir(context: Context) = File(context.cacheDir, "camera")

  /** An empty file for the camera app to write to. Clears photos left behind earlier (not sent, app ended meanwhile). */
  fun newCapture(context: Context): File {
    val dir = cameraDir(context).apply { mkdirs() }
    val old = System.currentTimeMillis() - 60 * 60_000
    dir.listFiles()?.forEach { if (it.lastModified() < old) it.delete() }
    return File(dir, "capture-${System.currentTimeMillis()}.jpg")
  }

  /** Deletes a photo taken inside a chat once it is sent or dropped. Pictures from the gallery are never touched. */
  fun dropCapture(context: Context, uri: Uri) {
    val f = uri.takeIf { it.scheme == "file" }?.path?.let(::File) ?: return
    if (f.parentFile == cameraDir(context)) f.delete()
  }

  /** Tiny JPEG preview as base64, at most ~12 KB, so it fits easily in a message. */
  fun previewOf(bmp: android.graphics.Bitmap): String {
    var side = 200
    while (true) {
      val small = ImageTools.fit(bmp, side)
      val b64 = Base64.encodeToString(ImageTools.jpeg(small, 50), Base64.NO_WRAP)
      if (b64.length <= 12_000 || side <= 48) return b64
      side = side * 2 / 3
    }
  }

  fun sizeText(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)
}
