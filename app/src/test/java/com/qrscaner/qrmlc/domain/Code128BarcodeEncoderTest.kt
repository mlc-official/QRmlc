package com.qrscaner.qrmlc.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Code128BarcodeEncoderTest {
    @Test
    fun encode_rendersOpticalModemSerialWithQuietZonesAndBars() {
        val matrix = Code128BarcodeEncoder.encode("18AACA-4485118AACA8C4628")

        assertEquals(Code128BarcodeEncoder.DEFAULT_HEIGHT, matrix.height)
        assertTrue(matrix.width >= 1000)
        assertFalse(matrix.get(0, 0))
        assertFalse(matrix.get(matrix.width - 1, 0))

        var blackPixelCount = 0
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) blackPixelCount++
            }
        }
        assertTrue(blackPixelCount > 0)
    }

    @Test
    fun encode_supportsCustomSizeForShorterSerialNumber() {
        val matrix = Code128BarcodeEncoder.encode("18AACA-4485", width = 600, height = 160)

        assertEquals(160, matrix.height)
        assertTrue(matrix.width >= 600)
    }

    @Test
    fun encode_rendersStbMacAddress() {
        val matrix = Code128BarcodeEncoder.encode("AA:BB:CC:DD:EE:FF")

        assertEquals(Code128BarcodeEncoder.DEFAULT_HEIGHT, matrix.height)
        assertFalse(matrix.get(0, 0))
        assertTrue((0 until matrix.width).any { x -> matrix.get(x, matrix.height / 2) })
    }

    @Test
    fun encode_rejectsBlankContent() {
        assertThrows(IllegalArgumentException::class.java) {
            Code128BarcodeEncoder.encode("   ")
        }
    }
}
