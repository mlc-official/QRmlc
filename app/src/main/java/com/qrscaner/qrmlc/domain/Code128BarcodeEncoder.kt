package com.qrscaner.qrmlc.domain

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.oned.Code128Writer

/**
 * 将光猫串码编码为 CODE 128 一维条形码。使用纯 Kotlin/ZXing 类型，便于 JVM 单元测试。
 */
object Code128BarcodeEncoder {
    const val DEFAULT_WIDTH = 1100
    const val DEFAULT_HEIGHT = 320
    private const val QUIET_ZONE_MODULES = 12

    fun encode(
        content: String,
        width: Int = DEFAULT_WIDTH,
        height: Int = DEFAULT_HEIGHT
    ): BitMatrix {
        require(content.isNotBlank()) { "Barcode content must not be blank" }
        require(width > 0 && height > 0) { "Barcode size must be positive" }
        return Code128Writer().encode(
            content,
            BarcodeFormat.CODE_128,
            width,
            height,
            mapOf(EncodeHintType.MARGIN to QUIET_ZONE_MODULES)
        )
    }
}
