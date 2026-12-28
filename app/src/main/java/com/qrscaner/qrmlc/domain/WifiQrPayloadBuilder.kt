package com.qrscaner.qrmlc.domain

/**
 * 生成 ZXing 约定格式的 WiFi 二维码文本。
 * SSID 和密码按规范转义，不再对 SSID 做任何硬编码后缀拼接。
 */
object WifiQrPayloadBuilder {
    private const val SPECIAL_CHARACTERS = "\\;,:\""

    fun build(ssid: String, password: String): String {
        require(ssid.isNotBlank()) { "SSID must not be blank" }
        val escapedSsid = escape(ssid)
        return if (password.isEmpty()) {
            "WIFI:S:$escapedSsid;T:nopass;;"
        } else {
            "WIFI:S:$escapedSsid;T:WPA;P:${escape(password)};;"
        }
    }

    fun escape(value: String): String = buildString(value.length) {
        for (character in value) {
            if (character in SPECIAL_CHARACTERS) append('\\')
            append(character)
        }
    }

    /** WPA2-PSK 口令必须是 8~63 个可打印 ASCII 字符。 */
    fun isValidWpa2Passphrase(password: String): Boolean {
        return password.length in 8..63 && password.all { it.code in 32..126 }
    }
}
