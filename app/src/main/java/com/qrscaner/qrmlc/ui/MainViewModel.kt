package com.qrscaner.qrmlc.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.qrscaner.qrmlc.R
import com.qrscaner.qrmlc.WifiConnector
import com.qrscaner.qrmlc.WifiSuggestionResult
import com.qrscaner.qrmlc.data.ScanHistoryRepository
import com.qrscaner.qrmlc.data.ScanRecord
import com.qrscaner.qrmlc.data.ScanRecordType
import com.qrscaner.qrmlc.domain.Code128BarcodeGenerator
import com.qrscaner.qrmlc.domain.GponConfig
import com.qrscaner.qrmlc.domain.QrCodeGenerator
import com.qrscaner.qrmlc.domain.ScanInputParser
import com.qrscaner.qrmlc.domain.ScannedInputType
import com.qrscaner.qrmlc.domain.WifiQrPayloadBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class MainUiState(
    val ssid: String = "",
    val password: String = "",
    val loginPassword: String = "",
    val model: String = "",
    val serialNumber: String = "",
    val macAddress: String = "",
    val message: String = "",
    val qrVisible: Boolean = false,
    val barcodeContent: String = "",
    val barcodeVisible: Boolean = false
) {
    val hasAnyConfig: Boolean
        get() = ssid.isNotBlank() || password.isNotBlank() || loginPassword.isNotBlank() ||
            model.isNotBlank() || serialNumber.isNotBlank() || macAddress.isNotBlank()

    val canGenerateQr: Boolean get() = ssid.isNotBlank()
    val canConnectWifi: Boolean get() = ssid.isNotBlank() && password.isNotBlank()
}

sealed interface MainEvent {
    data class Toast(val message: String) : MainEvent
}

enum class ManualAddOutcome {
    SAVED,
    EMPTY,
    INVALID_FORMAT,
    FAILED
}

class MainViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {
    private val repository = ScanHistoryRepository(application)
    private val wifiConnector = WifiConnector(application)

    private val _uiState = MutableStateFlow(readPersistedState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _qrCode = MutableStateFlow<Bitmap?>(null)
    val qrCode: StateFlow<Bitmap?> = _qrCode.asStateFlow()

    private val _barcode = MutableStateFlow<Bitmap?>(null)
    val barcode: StateFlow<Bitmap?> = _barcode.asStateFlow()

    private val _events = Channel<MainEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    val latestRecord: StateFlow<ScanRecord?> = repository.records
        .map { it.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var qrJob: Job? = null
    private var barcodeJob: Job? = null

    init {
        if (_uiState.value.qrVisible) {
            generateQr(notifyOnFailure = false)
        }
        if (_uiState.value.barcodeVisible) {
            generateBarcode(_uiState.value.barcodeContent, notifyOnFailure = false)
        }
    }

    fun onScanResult(rawText: String, formatName: String) {
        val gponConfig = ScanInputParser.parseGponLink(rawText)
        if (gponConfig != null) {
            applyGponConfig(gponConfig)
            saveRecord(ScanRecordType.OPTICAL_MODEM_SN, gponConfig.serialNumber, R.string.toast_sn_saved)
            return
        }

        ScanInputParser.normalizeOpticalModemSn(rawText)?.let { serialNumber ->
            clearQr()
            clearBarcode()
            updateState {
                MainUiState(
                    serialNumber = serialNumber,
                    barcodeContent = serialNumber,
                    message = getApplication<Application>().getString(
                        R.string.scan_sn_saved_message,
                        serialNumber
                    )
                )
            }
            generateBarcode(serialNumber, notifyOnFailure = false)
            saveRecord(ScanRecordType.OPTICAL_MODEM_SN, serialNumber, R.string.toast_sn_saved)
            return
        }

        ScanInputParser.normalizeMac(rawText)?.let { macAddress ->
            clearQr()
            clearBarcode()
            updateState {
                MainUiState(
                    macAddress = macAddress,
                    barcodeContent = macAddress,
                    message = getApplication<Application>().getString(
                        R.string.scan_mac_saved_message,
                        macAddress
                    )
                )
            }
            generateBarcode(macAddress, notifyOnFailure = false)
            saveRecord(ScanRecordType.STB_MAC, macAddress, R.string.toast_mac_saved)
            return
        }

        // 普通二维码不是光猫配置，清空旧凭据，避免后续误连接或误复制旧信息。
        clearQr()
        clearBarcode()
        updateState {
            MainUiState(message = formatPlainResult(rawText, formatName))
        }
    }

    fun onCameraPermissionDenied() {
        updateState {
            it.copy(
                message = getApplication<Application>().getString(
                    R.string.camera_permission_denied_message
                )
            )
        }
    }

    fun generateWifiQr() {
        val snapshot = _uiState.value
        if (!snapshot.canGenerateQr) {
            emitToast(R.string.toast_scan_wifi_first)
            return
        }
        generateQr(notifyOnFailure = true)
    }

    /**
     * 手动输入的串码或 MAC 只用于生成条形码，不修改当前扫码结果和保存记录。
     * @return 输入格式有效并已开始生成时返回 true。
     */
    fun generateBarcodeFromManualInput(rawInput: String): Boolean {
        if (rawInput.isBlank()) {
            emitToast(R.string.manual_add_empty)
            return false
        }
        val parsed = ScanInputParser.classifyManualInput(rawInput)
        if (parsed == null) {
            emitToast(R.string.manual_add_invalid)
            return false
        }
        generateBarcode(parsed.normalizedValue, notifyOnFailure = true)
        return true
    }

    fun connectToWifi() {
        val snapshot = _uiState.value
        if (snapshot.ssid.isBlank()) {
            emitToast(R.string.toast_scan_wifi_first)
            return
        }

        when (wifiConnector.submitSuggestion(snapshot.ssid, snapshot.password)) {
            WifiSuggestionResult.Submitted -> {
                emitToast(R.string.toast_wifi_suggestion_submitted)
            }

            WifiSuggestionResult.WifiDisabled -> {
                emitToast(R.string.toast_wifi_disabled)
            }

            WifiSuggestionResult.OpenNetwork,
            WifiSuggestionResult.InvalidPassphrase,
            is WifiSuggestionResult.Failed,
            is WifiSuggestionResult.Error -> {
                showManualWifiGuidance()
                emitToast(R.string.toast_wifi_manual_guidance)
            }
        }
    }

    suspend fun addManualRecord(rawInput: String): ManualAddOutcome {
        if (rawInput.isBlank()) return ManualAddOutcome.EMPTY
        val parsed = ScanInputParser.classifyManualInput(rawInput) ?: return ManualAddOutcome.INVALID_FORMAT
        val type = when (parsed.type) {
            ScannedInputType.OPTICAL_MODEM_SN -> ScanRecordType.OPTICAL_MODEM_SN
            ScannedInputType.STB_MAC -> ScanRecordType.STB_MAC
        }
        return try {
            repository.add(type, parsed.normalizedValue)
            ManualAddOutcome.SAVED
        } catch (_: Exception) {
            ManualAddOutcome.FAILED
        }
    }

    private fun applyGponConfig(config: GponConfig) {
        clearQr()
        clearBarcode()
        updateState {
            MainUiState(
                ssid = config.ssid,
                password = config.password,
                loginPassword = config.loginPassword,
                model = config.model,
                serialNumber = config.serialNumber,
                barcodeContent = config.serialNumber,
                message = formatGponSummary(config)
            )
        }
        generateBarcode(config.serialNumber, notifyOnFailure = false)
    }

    private fun generateQr(notifyOnFailure: Boolean) {
        qrJob?.cancel()
        _qrCode.value = null
        updateState { it.copy(qrVisible = false) }

        val snapshot = _uiState.value
        qrJob = viewModelScope.launch {
            val payload = WifiQrPayloadBuilder.build(snapshot.ssid, snapshot.password)
            val bitmap = withContext(Dispatchers.Default) {
                QrCodeGenerator.generate(payload)
            }
            if (bitmap == null) {
                if (notifyOnFailure) emitToast(R.string.toast_qr_generation_failed)
                return@launch
            }
            _qrCode.value = bitmap
            updateState {
                it.copy(
                    qrVisible = true,
                    message = getApplication<Application>().getString(
                        R.string.qr_generated_message,
                        snapshot.ssid
                    )
                )
            }
            if (notifyOnFailure) emitToast(R.string.toast_qr_generated)
        }
    }

    private fun clearQr() {
        qrJob?.cancel()
        qrJob = null
        _qrCode.value = null
    }

    private fun generateBarcode(content: String, notifyOnFailure: Boolean) {
        if (content.isBlank()) {
            updateState { it.copy(barcodeVisible = false) }
            if (notifyOnFailure) emitToast(R.string.manual_add_empty)
            return
        }

        barcodeJob?.cancel()
        _barcode.value = null
        updateState { it.copy(barcodeContent = content, barcodeVisible = false) }

        barcodeJob = viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                Code128BarcodeGenerator.generate(content)
            }
            if (bitmap == null) {
                if (notifyOnFailure) emitToast(R.string.toast_barcode_generation_failed)
                return@launch
            }
            if (_uiState.value.barcodeContent != content) return@launch

            _barcode.value = bitmap
            updateState { it.copy(barcodeVisible = true) }
            if (notifyOnFailure) emitToast(R.string.toast_barcode_generated)
        }
    }

    private fun clearBarcode() {
        barcodeJob?.cancel()
        barcodeJob = null
        _barcode.value = null
    }

    private fun saveRecord(type: ScanRecordType, value: String, @StringRes successMessageRes: Int) {
        viewModelScope.launch {
            try {
                repository.add(type, value)
                emitToast(successMessageRes)
            } catch (exception: Exception) {
                emitToast(
                    R.string.toast_save_failed,
                    exception.message ?: getApplication<Application>().getString(R.string.unknown_error)
                )
            }
        }
    }

    private fun showManualWifiGuidance() {
        val state = _uiState.value
        val guidance = if (state.password.isBlank()) {
            getApplication<Application>().getString(R.string.wifi_manual_guidance_open, state.ssid)
        } else {
            getApplication<Application>().getString(
                R.string.wifi_manual_guidance,
                state.ssid,
                state.password
            )
        }
        updateState { it.copy(qrVisible = false, message = guidance) }
    }

    private fun formatPlainResult(rawText: String, formatName: String): String {
        val app = getApplication<Application>()
        val normalizedFormat = formatName.ifBlank { "UNKNOWN" }
        return when (normalizedFormat.uppercase(Locale.ROOT)) {
            "QR_CODE" -> app.getString(R.string.scan_result_qr, rawText)
            "EAN_13", "EAN_8", "UPC_A" -> app.getString(
                R.string.scan_result_product,
                normalizedFormat,
                rawText
            )

            "CODE_128" -> app.getString(R.string.scan_result_code128, rawText)
            else -> app.getString(R.string.scan_result_other, normalizedFormat, rawText)
        }
    }

    private fun formatGponSummary(config: GponConfig): String {
        val app = getApplication<Application>()
        return buildList {
            add(app.getString(R.string.config_parsed_title))
            add("")
            add(app.getString(R.string.message_wifi_name, config.ssid))
            if (config.password.isNotBlank()) {
                add(app.getString(R.string.message_wifi_password, config.password))
            }
            if (config.loginPassword.isNotBlank()) {
                add(app.getString(R.string.message_login_password, config.loginPassword))
            }
            if (config.model.isNotBlank()) {
                add(app.getString(R.string.message_modem_model, config.model))
            }
            add(app.getString(R.string.message_modem_sn, config.serialNumber))
            add("")
            add(app.getString(R.string.config_parsed_footer))
        }.joinToString("\n")
    }

    private fun emitToast(@StringRes resourceId: Int, vararg args: Any) {
        val message = getApplication<Application>().getString(resourceId, *args)
        _events.trySend(MainEvent.Toast(message))
    }

    private fun updateState(transform: (MainUiState) -> MainUiState) {
        val updated = transform(_uiState.value)
        _uiState.value = updated
        persist(updated)
    }

    private fun persist(state: MainUiState) {
        savedStateHandle[KEY_SSID] = state.ssid
        savedStateHandle[KEY_PASSWORD] = state.password
        savedStateHandle[KEY_LOGIN_PASSWORD] = state.loginPassword
        savedStateHandle[KEY_MODEL] = state.model
        savedStateHandle[KEY_SERIAL_NUMBER] = state.serialNumber
        savedStateHandle[KEY_MAC_ADDRESS] = state.macAddress
        savedStateHandle[KEY_MESSAGE] = state.message
        savedStateHandle[KEY_QR_VISIBLE] = state.qrVisible
        savedStateHandle[KEY_BARCODE_CONTENT] = state.barcodeContent
        savedStateHandle[KEY_BARCODE_VISIBLE] = state.barcodeVisible
    }

    private fun readPersistedState(): MainUiState {
        val serialNumber = savedStateHandle[KEY_SERIAL_NUMBER] ?: ""
        return MainUiState(
            ssid = savedStateHandle[KEY_SSID] ?: "",
            password = savedStateHandle[KEY_PASSWORD] ?: "",
            loginPassword = savedStateHandle[KEY_LOGIN_PASSWORD] ?: "",
            model = savedStateHandle[KEY_MODEL] ?: "",
            serialNumber = serialNumber,
            macAddress = savedStateHandle[KEY_MAC_ADDRESS] ?: "",
            message = savedStateHandle[KEY_MESSAGE] ?: "",
            qrVisible = savedStateHandle[KEY_QR_VISIBLE] ?: false,
            barcodeContent = savedStateHandle[KEY_BARCODE_CONTENT] ?: serialNumber,
            barcodeVisible = savedStateHandle[KEY_BARCODE_VISIBLE] ?: false
        )
    }

    private companion object {
        const val KEY_SSID = "main_ssid"
        const val KEY_PASSWORD = "main_password"
        const val KEY_LOGIN_PASSWORD = "main_login_password"
        const val KEY_MODEL = "main_model"
        const val KEY_SERIAL_NUMBER = "main_serial_number"
        const val KEY_MAC_ADDRESS = "main_mac_address"
        const val KEY_MESSAGE = "main_message"
        const val KEY_QR_VISIBLE = "main_qr_visible"
        const val KEY_BARCODE_CONTENT = "main_barcode_content"
        const val KEY_BARCODE_VISIBLE = "main_barcode_visible"
    }
}
