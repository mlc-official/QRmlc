package com.qrscaner.qrmlc.domain

import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** 光猫配置二维码中可解析出的字段。 */
data class GponConfig(
    val ssid: String,
    val password: String,
    val loginPassword: String,
    val model: String,
    val serialNumber: String
)

enum class ScannedInputType {
    OPTICAL_MODEM_SN,
    STB_MAC
}

data class ParsedManualInput(
    val type: ScannedInputType,
    val normalizedValue: String
)

/**
 * 扫码与手动输入的纯 Kotlin 解析规则，不依赖 Android 框架，便于单元测试。
 */
object ScanInputParser {
    private val opticalModemSnRegex = Regex("^[0-9A-F]{6}-[0-9A-F]+$", RegexOption.IGNORE_CASE)
    private val macColonRegex = Regex("^[0-9A-F]{2}(:[0-9A-F]{2}){5}$")
    private val macDashRegex = Regex("^[0-9A-F]{2}(-[0-9A-F]{2}){5}$")
    private val macPlainRegex = Regex("^[0-9A-F]{12}$")
    private val whitespaceRegex = Regex("\\s+")
    private const val GPON_HOST = "download.189cube.com"
    private val gponAuthorityRegex = Regex(
        "^${Regex.escape(GPON_HOST)}(?::\\d{1,5})?$",
        RegexOption.IGNORE_CASE
    )

    fun normalizeOpticalModemSn(input: String): String? {
        val value = input.trim().uppercase(Locale.ROOT)
        return value.takeIf { opticalModemSnRegex.matches(it) }
    }

    fun normalizeMac(input: String): String? {
        val value = input.replace(whitespaceRegex, "").uppercase(Locale.ROOT)
        val matches = macColonRegex.matches(value) ||
            macDashRegex.matches(value) ||
            macPlainRegex.matches(value)
        if (!matches) return null
        return value.replace(":", "").replace("-", "").chunked(2).joinToString(":")
    }

    fun classifyManualInput(input: String): ParsedManualInput? {
        normalizeOpticalModemSn(input)?.let {
            return ParsedManualInput(ScannedInputType.OPTICAL_MODEM_SN, it)
        }
        normalizeMac(input)?.let {
            return ParsedManualInput(ScannedInputType.STB_MAC, it)
        }
        return null
    }

    /**
     * 仅接受 download.189cube.com 的 http/https 配置链接。
     * 二维码内容由设备直接拼接，参数值中可能包含未编码的空格等字面字符，
     * 因此不使用严格的 java.net.URI 解析，而是先校验协议与主机名，再手动截取查询串。
     * 支持参数值中的 %XX、=、& 以及重复参数中的第一个值。
     */
    fun parseGponLink(rawText: String): GponConfig? {
        val text = rawText.trim()
        val schemeSeparator = text.indexOf("://")
        if (schemeSeparator <= 0) return null
        val scheme = text.substring(0, schemeSeparator).lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null

        val afterScheme = text.substring(schemeSeparator + 3)
        val queryStart = afterScheme.indexOf('?')
        val fragmentStart = afterScheme.indexOf('#')
        if (queryStart < 0) return null
        if (fragmentStart in 0 until queryStart) return null

        val authority = afterScheme.substring(0, queryStart).substringBefore('/')
        if (!gponAuthorityRegex.matches(authority)) return null

        val rawQuery = afterScheme.substring(
            queryStart + 1,
            if (fragmentStart >= 0) fragmentStart else afterScheme.length
        )
        val params = parseQuery(rawQuery) ?: return null
        val ssid = params["ssid1"]?.trim().orEmpty()
        val serialNumber = params["sn"]?.trim().orEmpty()
        if (ssid.isEmpty() || serialNumber.isEmpty()) return null

        return GponConfig(
            ssid = ssid,
            password = params["password"].orEmpty(),
            loginPassword = params["useradminpw"].orEmpty(),
            model = params["model"].orEmpty(),
            serialNumber = serialNumber
        )
    }

    private fun parseQuery(rawQuery: String?): Map<String, String>? {
        if (rawQuery.isNullOrBlank()) return null
        val result = linkedMapOf<String, String>()
        for (part in rawQuery.split('&')) {
            if (part.isEmpty()) continue
            val separator = part.indexOf('=')
            val rawKey = if (separator >= 0) part.substring(0, separator) else part
            val rawValue = if (separator >= 0) part.substring(separator + 1) else ""
            val key = decode(rawKey) ?: return null
            val value = decode(rawValue) ?: return null
            if (key.isNotEmpty()) result.putIfAbsent(key, value)
        }
        return result.ifEmpty { null }
    }

    private fun decode(value: String): String? {
        return try {
            // 设备二维码里的参数值通常是直接拼接的原始文本，'+' 是字面字符而非空格。
            URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
