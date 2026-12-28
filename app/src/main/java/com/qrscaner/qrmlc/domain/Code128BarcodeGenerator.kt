package com.qrscaner.qrmlc.domain

import android.graphics.Bitmap

object Code128BarcodeGenerator {
    fun generate(
        content: String,
        width: Int = Code128BarcodeEncoder.DEFAULT_WIDTH,
        height: Int = Code128BarcodeEncoder.DEFAULT_HEIGHT
    ): Bitmap? {
        return try {
            Code128BarcodeEncoder.encode(content, width, height).toBitmap()
        } catch (_: Exception) {
            null
        }
    }
}
