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
        assertEquals("18AACA-4485118AACA8C4628", config.serialNumber)
    }

    @Test
    fun parseGponLink_usesFirstRepeatedParameterAndDecodesUtf8() {
        val link = "http://download.189cube.com/qr" +
            "?ssid1=%E5%85%89%E7%8C%AB&ssid1=ignored&sn=abc123-def456"

        val config = ScanInputParser.parseGponLink(link)

        requireNotNull(config)
        assertEquals("光猫", config.ssid)
        assertEquals("ABC123-DEF456", config.serialNumber)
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
        assertNull(ScanInputParser.parseGponLink("https://download.189cube.com/?ssid1=x&sn=not-a-serial"))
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
            "?ssid1=ChinaNet+Home&password=a+b%2Bc&model=HN8145V[V2]&sn=abc123-def456"

        val config = ScanInputParser.parseGponLink(link)

        requireNotNull(config)
        assertEquals("ChinaNet+Home", config.ssid)
        assertEquals("a+b+c", config.password)
        assertEquals("HN8145V[V2]", config.model)
        assertEquals("ABC123-DEF456", config.serialNumber)
    }

    @Test
    fun parseGponLink_keepsUnencodedAmpersandAndHashInsideValues() {
        val link = "https://download.189cube.com/clientdownload" +
            "?ssid1=ChinaNet&Home&password=p#ss&word&useradminpw=admin#1" +
            "&model=Echo&Life#HN8145V&sn=94e7ea-3485194e7ea7f3991"

        val config = ScanInputParser.parseGponLink(link)

        requireNotNull(config)
        assertEquals("ChinaNet&Home", config.ssid)
        assertEquals("p#ss&word", config.password)
        assertEquals("admin#1", config.loginPassword)
        assertEquals("Echo&Life#HN8145V", config.model)
        assertEquals("94E7EA-3485194E7EA7F3991", config.serialNumber)
    }

    @Test
    fun parseGponLink_keepsMalformedPercentEscapesAndDecodesValidUtf8() {
        val link = "https://download.189cube.com/qr" +
            "?ssid1=100%25&password=p%ZZ%2&useradminpw=%E5%AF%86%E7%A0%81" +
            "&model=HN%20Pro%&sn=abc123-def456"

        val config = ScanInputParser.parseGponLink(link)

        requireNotNull(config)
        assertEquals("100%", config.ssid)
        assertEquals("p%ZZ%2", config.password)
        assertEquals("密码", config.loginPassword)
        assertEquals("HN Pro%", config.model)
        assertEquals("ABC123-DEF456", config.serialNumber)
    }

    @Test
    fun parseGponLink_acceptsFieldAliasesCaseInsensitivelyInAnyOrder() {
        val link = "HTTPS://Download.189Cube.com/qr" +
            "?SN=abc123-def456&Model=HG8145V&Password=p%2Bw&SSID=ChinaNet"

        val config = ScanInputParser.parseGponLink(link)

        requireNotNull(config)
        assertEquals("ChinaNet", config.ssid)
        assertEquals("p+w", config.password)
        assertEquals("", config.loginPassword)
        assertEquals("HG8145V", config.model)
        assertEquals("ABC123-DEF456", config.serialNumber)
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
