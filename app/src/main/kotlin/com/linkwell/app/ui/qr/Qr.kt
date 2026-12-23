package com.linkwell.app.ui.qr

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Draws [text] as a QR code (black on white, so any camera can read it in dark mode too). [text] holds secrets: only drawn. */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
  // Drawing a dense code takes a moment, so it happens off the main thread. Previews draw at once.
  val bitmap: ImageBitmap? = if (LocalInspectionMode.current) remember(text) { render(text).asImageBitmap() } else {
    val drawn by produceState<ImageBitmap?>(null, text) { value = withContext(Dispatchers.Default) { runCatching { render(text).asImageBitmap() }.getOrNull() } }
    drawn
  }
  Box(modifier.aspectRatio(1f).background(Color.White).padding(12.dp)) {
    bitmap?.let { Image(it, contentDescription = "Code to scan", filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize()) }
  }
}

private fun render(text: String): Bitmap {
  val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 1)
  val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
  val pixels = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
  return Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.ARGB_8888)
}

/**
 * Opens Google's code scanner (Play services; no camera permission needed).
 * Returns the raw text, or null if the user cancelled. Screens use [rememberCodeScanner].
 */
suspend fun scanQr(context: Context): String? = suspendCancellableCoroutine { cont ->
  val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
  GmsBarcodeScanning.getClient(context, options).startScan()
    .addOnSuccessListener { cont.resume(it.rawValue) }
    .addOnCanceledListener { cont.resume(null) }
    .addOnFailureListener { cont.resumeWithException(it) }
}
