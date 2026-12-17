package com.linkwell.app.ui.qr

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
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
import kotlinx.coroutines.suspendCancellableCoroutine

/** Draws [text] as a QR code (black on white, so any camera can read it in dark mode too). */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
  val bitmap = remember(text) { render(text) }
  Image(
    bitmap = bitmap.asImageBitmap(),
    contentDescription = "QR code",
    filterQuality = FilterQuality.None,
    modifier = modifier.aspectRatio(1f).background(Color.White).padding(12.dp),
  )
}

private fun render(text: String): Bitmap {
  val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 1)
  val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
  val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
  for (x in 0 until matrix.width) for (y in 0 until matrix.height) {
    bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
  }
  return bmp
}

/**
 * Opens Google's code scanner (Play services; no camera permission needed).
 * Returns the raw text, or null if the user cancelled.
 */
suspend fun scanQr(context: Context): String? = suspendCancellableCoroutine { cont ->
  val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
  GmsBarcodeScanning.getClient(context, options).startScan()
    .addOnSuccessListener { cont.resume(it.rawValue) }
    .addOnCanceledListener { cont.resume(null) }
    .addOnFailureListener { cont.resumeWithException(it) }
}
