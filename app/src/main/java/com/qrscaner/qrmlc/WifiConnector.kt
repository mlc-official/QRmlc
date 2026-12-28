package com.qrscaner.qrmlc

import android.content.Context
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import com.qrscaner.qrmlc.domain.WifiQrPayloadBuilder

sealed interface WifiSuggestionResult {
    data object Submitted : WifiSuggestionResult
    data object WifiDisabled : WifiSuggestionResult
    data object OpenNetwork : WifiSuggestionResult
    data object InvalidPassphrase : WifiSuggestionResult
    data class Failed(val statusCode: Int) : WifiSuggestionResult
    data class Error(val message: String?) : WifiSuggestionResult
}

/**
 * 通过系统网络建议 API 提交 WiFi 配置。这里不扫描周边网络，因此不需要定位权限。
 */
class WifiConnector(context: Context) {
    private val appContext = context.applicationContext

    fun submitSuggestion(ssid: String, password: String): WifiSuggestionResult {
        if (password.isBlank()) return WifiSuggestionResult.OpenNetwork
        if (!WifiQrPayloadBuilder.isValidWpa2Passphrase(password)) {
            return WifiSuggestionResult.InvalidPassphrase
        }

        val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return WifiSuggestionResult.Error(null)
        if (!wifiManager.isWifiEnabled) return WifiSuggestionResult.WifiDisabled

        return try {
            val suggestion = WifiNetworkSuggestion.Builder()
                .setSsid(ssid)
                .setWpa2Passphrase(password)
                .build()
            val status = wifiManager.addNetworkSuggestions(listOf(suggestion))
            when (status) {
                WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS,
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE -> WifiSuggestionResult.Submitted

                else -> WifiSuggestionResult.Failed(status)
            }
        } catch (exception: SecurityException) {
            WifiSuggestionResult.Error(exception.message)
        } catch (exception: IllegalArgumentException) {
            WifiSuggestionResult.InvalidPassphrase
        } catch (exception: Exception) {
            WifiSuggestionResult.Error(exception.message)
        }
    }
}
