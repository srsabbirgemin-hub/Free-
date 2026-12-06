package com.example.network

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

object QrCodeGenerator {
  fun generate(content: String, sizePx: Int = 512): Bitmap? {
    if (content.isBlank()) return null
    return runCatching {
      val hints = mapOf(EncodeHintType.MARGIN to 1)
      val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
      val pixels = IntArray(sizePx * sizePx)
      for (y in 0 until sizePx) {
        val offset = y * sizePx
        for (x in 0 until sizePx) {
          pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
        }
      }
      createBitmap(sizePx, sizePx).apply {
        setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
      }
    }.getOrNull()
  }
}
