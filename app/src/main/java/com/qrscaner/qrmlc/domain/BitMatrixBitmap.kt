package com.qrscaner.qrmlc.domain

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import com.google.zxing.common.BitMatrix

internal fun BitMatrix.toBitmap(): Bitmap {
    val matrixWidth = width
    val matrixHeight = height
    val pixels = IntArray(matrixWidth * matrixHeight)
    for (y in 0 until matrixHeight) {
        val offset = y * matrixWidth
        for (x in 0 until matrixWidth) {
            pixels[offset + x] = if (get(x, y)) Color.BLACK else Color.WHITE
        }
    }
    return createBitmap(matrixWidth, matrixHeight, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, matrixWidth, 0, 0, matrixWidth, matrixHeight)
    }
}
