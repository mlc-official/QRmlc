package com.qrscaner.qrmlc.domain

import java.io.ByteArrayOutputStream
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
    // 只有 “&key=” 形式才视为参数分隔符；未编码的 & 作为参数值内容保留。
    private val parameterBoundaryRegex = Regex("&(?=[A-Za-z0-9_.~%-]+=)")
    private val ssidKeys = arrayOf("ssid1", "ssid")
    private val passwordKeys = arrayOf("password", "passwd", "wifi_password", "wifipassword")
    private val loginPasswordKeys = arrayOf("useradminpw", "adminpw", "admin_password", "adminpassword")
    private val modelKeys = arrayOf("model", "device_model", "devicemodel")
    private val serialNumberKeys = arrayOf("sn", "serial_number", "serialnumber")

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
     * 参数名大小写不敏感并兼容常见别名；参数值中的 %XX、+、&、# 等字面字符都会保留，
     * 非法或不完整的 % 转义按字面字符处理；重复参数取第一个值。
     * 串码会按与手动输入相同的规则校验格式并统一转为大写。
     */
    fun parseGponLink(rawText: String): GponConfig? {
        val text = rawText.trim()
        val schemeSeparator = text.indexOf("://")
        if (schemeSeparator <= 0) return null
        val scheme = text.substring(0, schemeSeparator).lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null

        val afterScheme = text.substring(schemeSeparator + 3)
        val queryStart = afterScheme.indexOf('?')
        if (queryStart < 0) return null

        val authority = afterScheme.substring(0, queryStart).substringBefore('/')
        if (!gponAuthorityRegex.matches(authority)) return null

        // 配置链接没有真正的 fragment，'#' 视为参数值的一部分，不再截断后续参数。
        val rawQuery = afterScheme.substring(queryStart + 1)
        val params = parseQuery(rawQuery) ?: return null
        val ssid = firstParam(params, *ssidKeys).orEmpty()
        val serialNumber = firstParam(params, *serialNumberKeys)
            ?.let { normalizeOpticalModemSn(it) }
            ?: return null
        if (ssid.isEmpty()) return null

        return GponConfig(
            ssid = ssid,
            password = firstParam(params, *passwordKeys).orEmpty(),
            loginPassword = firstParam(params, *loginPasswordKeys).orEmpty(),
            model = firstParam(params, *modelKeys).orEmpty(),
            serialNumber = serialNumber
        )
    }

    private fun firstParam(params: Map<String, String>, vararg keys: String): String? {
        return keys.firstNotNullOfOrNull { params[it] }
    }

    private fun parseQuery(rawQuery: String?): Map<String, String>? {
        if (rawQuery.isNullOrBlank()) return null
        val result = linkedMapOf<String, String>()
        for (part in rawQuery.split(parameterBoundaryRegex)) {
            if (part.isEmpty()) continue
            val separator = part.indexOf('=')
            val rawKey = if (separator >= 0) part.substring(0, separator) else part
            val rawValue = if (separator >= 0) part.substring(separator + 1) else ""
            val key = decode(rawKey).trim().lowercase(Locale.ROOT)
            val value = decode(rawValue)
            if (key.isNotEmpty()) result.putIfAbsent(key, value)
        }
        return result.ifEmpty { null }
    }

    /**
     * 容错的 UTF-8 百分号解码：'+' 按字面字符保留，
     * 连续且合法的 %XX 按 UTF-8 字节解码，非法或不完整的 % 转义原样保留。
     */
    private fun decode(value: String): String {
        if (!value.contains('%')) return value
        val result = StringBuilder(value.length)
        val pendingBytes = ByteArrayOutputStream()

        fun flushPendingBytes() {
            if (pendingBytes.size() > 0) {
                result.append(String(pendingBytes.toByteArray(), StandardCharsets.UTF_8))
                pendingBytes.reset()
            }
        }

        var index = 0
        while (index < value.length) {
            val character = value[index]
            val isEscape = character == '%' &&
                index + 2 < value.length &&
                value[index + 1].isHexDigit() &&
                value[index + 2].isHexDigit()
            if (isEscape) {
                pendingBytes.write(value.substring(index + 1, index + 3).toInt(16))
                index += 3
            } else {
                flushPendingBytes()
                result.append(character)
                index++
            }
        }
        flushPendingBytes()
        return result.toString()
    }

    private fun Char.isHexDigit(): Boolean {
        return this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
    }
}
