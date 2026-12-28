package com.qrscaner.qrmlc.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiQrPayloadBuilderTest {
    @Test
    fun build_usesProvidedSsidWithoutAppendingBandSuffix() {
        val payload = WifiQrPayloadBuilder.build("ChinaNet-Home", "secret123")

        assertEquals("WIFI:S:ChinaNet-Home;T:WPA;P:secret123;;", payload)
        assertFalse(payload.contains("-5G"))
    }

    @Test
    fun escape_escapesAllCharactersReservedByWifiQrFormat() {
        val escaped = WifiQrPayloadBuilder.escape("a;b,c:d\\e\"f")

        assertEquals("a\\;b\\,c\\:d\\\\e\\\"f", escaped)
    }

    @Test
    fun build_escapesSsidAndPasswordIndependently() {
        val payload = WifiQrPayloadBuilder.build("Cafe;5G", "pass,word")

        assertEquals("WIFI:S:Cafe\\;5G;T:WPA;P:pass\\,word;;", payload)
    }

    @Test
    fun build_emitsOpenNetworkPayloadWhenPasswordIsEmpty() {
        assertEquals("WIFI:S:Guest;T:nopass;;", WifiQrPayloadBuilder.build("Guest", ""))
    }

    @Test
    fun build_rejectsBlankSsid() {
        assertThrows(IllegalArgumentException::class.java) {
            WifiQrPayloadBuilder.build("   ", "secret123")
        }
    }

    @Test
    fun wpa2Passphrase_requiresEightToSixtyThreePrintableAsciiCharacters() {
        assertTrue(WifiQrPayloadBuilder.isValidWpa2Passphrase("12345678"))
        assertTrue(WifiQrPayloadBuilder.isValidWpa2Passphrase("a".repeat(63)))
        assertFalse(WifiQrPayloadBuilder.isValidWpa2Passphrase("1234567"))
        assertFalse(WifiQrPayloadBuilder.isValidWpa2Passphrase("a".repeat(64)))
        assertFalse(WifiQrPayloadBuilder.isValidWpa2Passphrase("密码密码密码密码"))
        assertFalse(WifiQrPayloadBuilder.isValidWpa2Passphrase("pass\tword"))
    }
}
