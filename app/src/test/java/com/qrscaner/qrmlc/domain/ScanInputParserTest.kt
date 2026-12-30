package com.qrscaner.qrmlc.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScanInputParserTest {
    @Test
    fun parseGponLink_decodesParametersAndKeepsEqualsAndAmpersandsInValues() {
        val link = "https://download.189cube.com/qr" +
            "?ssid1=ChinaNet%2DHome" +
            "&password=abc%26def%3D%3D" +
            "&useradminpw=p%40ss" +
            "&model=HG8145" +
            "&sn=18aaca-4485118AACA8C4628"

        val config = ScanInputParser.parseGponLink(link)

        requireNotNull(config)
        assertEquals("ChinaNet-Home", config.ssid)
        assertEquals("abc&def==", config.password)
        assertEquals("p@ss", config.loginPassword)
        assertEquals("HG8145", config.model)
        assertEquals("18aaca-4485118AACA8C4628", config.serialNumber)
    }

    @Test
    fun parseGponLink_usesFirstRepeatedParameterAndDecodesUtf8() {
        val link = "http://download.189cube.com/qr" +
            "?ssid1=%E5%85%89%E7%8C%AB&ssid1=ignored&sn=ABC123"

        val config = ScanInputParser.parseGponLink(link)

        requireNotNull(config)
        assertEquals("光猫", config.ssid)
        assertEquals("ABC123", config.serialNumber)
        assertEquals("", config.password)
    }

    @Test
    fun parseGponLink_rejectsLookalikeHostWrongSchemeAndMissingRequiredFields() {
        assertNull(ScanInputParser.parseGponLink("https://evil.example/?next=download.189cube.com&ssid1=x&sn=y"))
        assertNull(ScanInputParser.parseGponLink("https://download.189cube.com.evil.example/?ssid1=x&sn=y"))
        assertNull(ScanInputParser.parseGponLink("https://download.189cube.com@evil.example/?ssid1=x&sn=y"))
        assertNull(ScanInputParser.parseGponLink("ftp://download.189cube.com/?ssid1=x&sn=y"))
        assertNull(ScanInputParser.parseGponLink("https://download.189cube.com/?ssid1=x"))
        assertNull(ScanInputParser.parseGponLink("https://download.189cube.com/?sn=y"))
        assertNull(ScanInputParser.parseGponLink("not a url"))
    }

    @Test
    fun parseGponLink_acceptsLiteralSpacesInParameters() {
        val link = "https://download.189cube.com/clientdownload" +
            "?ssid1=ChinaNet-Zjfd&password=fkyfrw5t&useradminpw=5cvyc" +
            "&model=EchoLife HN8145V&sn=94E7EA-3485194E7EA7F3991"

        val config = ScanInputParser.parseGponLink(link)

        requireNotNull(config)
        assertEquals("ChinaNet-Zjfd", config.ssid)
        assertEquals("fkyfrw5t", config.password)
        assertEquals("5cvyc", config.loginPassword)
        assertEquals("EchoLife HN8145V", config.model)
        assertEquals("94E7EA-3485194E7EA7F3991", config.serialNumber)
    }

    @Test
    fun parseGponLink_keepsPlusSignsAndOtherLiteralCharacters() {
        val link = "https://download.189cube.com/qr" +
            "?ssid1=ChinaNet+Home&password=a+b%2Bc&model=HN8145V[V2]&sn=ABC123"

        val config = ScanInputParser.parseGponLink(link)

        requireNotNull(config)
        assertEquals("ChinaNet+Home", config.ssid)
        assertEquals("a+b+c", config.password)
        assertEquals("HN8145V[V2]", config.model)
    }

    @Test
    fun normalizeOpticalModemSn_trimsAndNormalizesCase() {
        assertEquals(
            "18AACA-4485118AACA8C4628",
            ScanInputParser.normalizeOpticalModemSn("  18aaca-4485118aaca8c4628 ")
        )
        assertNull(ScanInputParser.normalizeOpticalModemSn("18AACA4485118AACA8C4628"))
        assertNull(ScanInputParser.normalizeOpticalModemSn("18AAC-4485118AACA8C4628"))
        assertNull(ScanInputParser.normalizeOpticalModemSn("ZZZZZZ-4485118AACA8C4628"))
        assertNull(ScanInputParser.normalizeOpticalModemSn("  "))
    }

    @Test
    fun normalizeMac_acceptsCommonSeparatorsAndPlainForm() {
        val expected = "AA:BB:CC:DD:EE:FF"
        assertEquals(expected, ScanInputParser.normalizeMac(" aa:bb:cc:dd:ee:ff "))
        assertEquals(expected, ScanInputParser.normalizeMac("AA-BB-CC-DD-EE-FF"))
        assertEquals(expected, ScanInputParser.normalizeMac("Aa Bb Cc Dd Ee Ff"))
        assertEquals(expected, ScanInputParser.normalizeMac("aabbccddeeff"))
        assertNull(ScanInputParser.normalizeMac("AA:BB:CC:DD:EE"))
        assertNull(ScanInputParser.normalizeMac("GG:BB:CC:DD:EE:FF"))
    }

    @Test
    fun classifyManualInput_prefersOpticalModemSnThenMac() {
        val sn = ScanInputParser.classifyManualInput("18AACA-4485118AACA8C4628")
        assertEquals(ScannedInputType.OPTICAL_MODEM_SN, sn?.type)
        assertEquals("18AACA-4485118AACA8C4628", sn?.normalizedValue)

        val mac = ScanInputParser.classifyManualInput("aa-bb-cc-dd-ee-ff")
        assertEquals(ScannedInputType.STB_MAC, mac?.type)
        assertEquals("AA:BB:CC:DD:EE:FF", mac?.normalizedValue)

        assertNull(ScanInputParser.classifyManualInput("hello"))
    }
}
