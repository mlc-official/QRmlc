package com.qrscaner.qrmlc

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.qrscaner.qrmlc.data.ScanRecord
import com.qrscaner.qrmlc.data.ScanRecordType
import com.qrscaner.qrmlc.databinding.ActivityMainBinding
import com.qrscaner.qrmlc.databinding.DialogManualEntryBinding
import com.qrscaner.qrmlc.ui.MainEvent
import com.qrscaner.qrmlc.ui.MainUiState
import com.qrscaner.qrmlc.ui.MainViewModel
import com.qrscaner.qrmlc.ui.ManualAddOutcome
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    private data class MainRenderData(
        val state: MainUiState,
        val qrCode: Bitmap?,
        val barcode: Bitmap?,
        val latestRecord: ScanRecord?
    )

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchScanner()
        } else {
            viewModel.onCameraPermissionDenied()
        }
    }

    private val barcodeLauncher = registerForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (contents == null) {
            Toast.makeText(this, R.string.toast_scan_cancelled, Toast.LENGTH_SHORT).show()
        } else {
            viewModel.onScanResult(contents, result.formatName.orEmpty())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemBars.enableEdgeToEdge(this, lightSystemBarIcons = true)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        SystemBars.applyInsetsPadding(binding.root)

        setupButtonClickListeners()
        observeViewModel()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        viewModel.uiState,
                        viewModel.qrCode,
                        viewModel.barcode,
                        viewModel.latestRecord
                    ) { state, qrCode, barcode, latestRecord ->
                        MainRenderData(state, qrCode, barcode, latestRecord)
                    }.collect(::render)
                }
                launch {
                    viewModel.events.collect { event ->
                        when (event) {
                            is MainEvent.Toast -> Toast.makeText(
                                this@MainActivity,
                                event.message,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
        }
    }

    private fun render(renderData: MainRenderData) {
        val state = renderData.state
        binding.scannedTv.text = state.message.ifBlank { getString(R.string.result_placeholder) }

        if (state.qrVisible && renderData.qrCode != null) {
            binding.qrCodeImageView.setImageBitmap(renderData.qrCode)
            binding.qrCodeImageView.isVisible = true
        } else {
            binding.qrCodeImageView.setImageDrawable(null)
            binding.qrCodeImageView.isVisible = false
        }

        if (state.barcodeVisible && renderData.barcode != null) {
            binding.barcodeImageView.setImageBitmap(renderData.barcode)
            binding.barcodeValueTv.text = getString(R.string.barcode_value, state.barcodeContent)
            binding.barcodeContainer.isVisible = true
            binding.barcodeHint.isVisible = false
        } else {
            binding.barcodeImageView.setImageDrawable(null)
            binding.barcodeValueTv.text = ""
            binding.barcodeContainer.isVisible = false
            binding.barcodeHint.isVisible = true
        }

        binding.savedSnTextView.text = renderData.latestRecord?.let { record ->
            getString(
                R.string.saved_record_format,
                getString(recordTypeLabel(record.type)),
                record.value
            )
        } ?: getString(R.string.no_saved_record)

        setButtonEnabled(binding.generateQrBtn, state.canGenerateQr)
        setButtonEnabled(binding.connect, state.canConnectWifi)
        setButtonEnabled(binding.copyAll, state.hasAnyConfig)
        setButtonEnabled(binding.copySsid1, state.ssid.isNotBlank())
        setButtonEnabled(binding.copyUseradminpw, state.loginPassword.isNotBlank())
        setButtonEnabled(binding.copyPassword, state.password.isNotBlank())
        setButtonEnabled(binding.copySn, state.serialNumber.isNotBlank())
        setButtonEnabled(
            binding.copymodelSn,
            state.model.isNotBlank() || state.serialNumber.isNotBlank()
        )
    }

    private fun recordTypeLabel(type: ScanRecordType): Int {
        return when (type) {
            ScanRecordType.OPTICAL_MODEM_SN -> R.string.record_type_optical_modem_sn
            ScanRecordType.STB_MAC -> R.string.record_type_stb_mac
        }
    }

    private fun setButtonEnabled(button: View, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.45f
    }

    private fun setupButtonClickListeners() {
        binding.scanBtn.setOnClickListener { startScan() }
        binding.generateQrBtn.setOnClickListener { viewModel.generateWifiQr() }
        binding.manualBarcodeBtn.setOnClickListener { showManualBarcodeDialog() }
        binding.connect.setOnClickListener { viewModel.connectToWifi() }

        binding.copyAll.setOnClickListener { copyAllInfo() }
        binding.copySsid1.setOnClickListener {
            copyText(viewModel.uiState.value.ssid, getString(R.string.label_wifi_name))
        }
        binding.copyUseradminpw.setOnClickListener {
            copyText(
                viewModel.uiState.value.loginPassword,
                getString(R.string.label_login_password)
            )
        }
        binding.copyPassword.setOnClickListener {
            copyText(viewModel.uiState.value.password, getString(R.string.label_wifi_password))
        }
        binding.copySn.setOnClickListener {
            copyText(viewModel.uiState.value.serialNumber, getString(R.string.label_serial))
        }
        binding.copymodelSn.setOnClickListener { copyModelAndSn() }

        binding.addSnBtn.setOnClickListener { showAddSnDialog() }
        binding.historyListBtn.setOnClickListener {
            startActivity(Intent(this@MainActivity, HistoryActivity::class.java))
        }
    }

    private fun startScan() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        launchScanner()
    }

    private fun launchScanner() {
        val options = ScanOptions().apply {
            setCaptureActivity(CustomScannerActivity::class.java)
            setDesiredBarcodeFormats(
                ScanOptions.QR_CODE +
                    ScanOptions.CODE_128 +
                    ScanOptions.EAN_13
            )
            setPrompt(getString(R.string.scanner_prompt))
            setBeepEnabled(true)
            setOrientationLocked(true)
        }
        barcodeLauncher.launch(options)
    }

    private fun showAddSnDialog() {
        val dialogBinding = DialogManualEntryBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .create()

        var saving = false
        dialogBinding.dialogCancel.setOnClickListener { dialog.dismiss() }
        dialogBinding.dialogSave.setOnClickListener {
            if (saving) return@setOnClickListener
            saving = true
            val rawInput = dialogBinding.dialogInput.text?.toString().orEmpty()
            lifecycleScope.launch {
                val outcome = viewModel.addManualRecord(rawInput)
                saving = false
                if (outcome == ManualAddOutcome.SAVED) {
                    dialog.dismiss()
                }
                val messageRes = when (outcome) {
                    ManualAddOutcome.SAVED -> R.string.manual_add_saved
                    ManualAddOutcome.EMPTY -> R.string.manual_add_empty
                    ManualAddOutcome.INVALID_FORMAT -> R.string.manual_add_invalid
                    ManualAddOutcome.FAILED -> R.string.manual_add_failed
                }
                Toast.makeText(this@MainActivity, messageRes, Toast.LENGTH_SHORT).show()
            }
        }

        dialog.setOnShowListener {
            dialogBinding.dialogInput.requestFocus()
        }
        dialog.show()
    }

    private fun showManualBarcodeDialog() {
        val dialogBinding = DialogManualEntryBinding.inflate(layoutInflater)
        dialogBinding.dialogTitle.setText(R.string.dialog_barcode_title)
        dialogBinding.dialogDescription.setText(R.string.dialog_barcode_description)
        dialogBinding.dialogSave.setText(R.string.dialog_generate)
        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.dialogCancel.setOnClickListener { dialog.dismiss() }
        dialogBinding.dialogSave.setOnClickListener {
            val rawInput = dialogBinding.dialogInput.text?.toString().orEmpty()
            if (viewModel.generateBarcodeFromManualInput(rawInput)) {
                dialog.dismiss()
            }
        }
        dialog.setOnShowListener {
            dialogBinding.dialogInput.requestFocus()
        }
        dialog.show()
    }

    private fun copyAllInfo() {
        val state = viewModel.uiState.value
        val lines = buildList {
            if (state.ssid.isNotBlank()) add(getString(R.string.field_wifi_name, state.ssid))
            if (state.password.isNotBlank()) {
                add(getString(R.string.field_wifi_password, state.password))
            }
            if (state.loginPassword.isNotBlank()) {
                add(getString(R.string.field_login_password, state.loginPassword))
            }
            if (state.model.isNotBlank()) add(getString(R.string.field_modem_model, state.model))
            if (state.serialNumber.isNotBlank()) {
                add(getString(R.string.field_modem_sn, state.serialNumber))
            }
            if (state.macAddress.isNotBlank()) {
                add(getString(R.string.field_stb_mac, state.macAddress))
            }
        }
        if (lines.isEmpty()) {
            Toast.makeText(this, R.string.toast_nothing_to_copy, Toast.LENGTH_SHORT).show()
            return
        }
        copyText(lines.joinToString("\n"), getString(R.string.label_all_info))
    }

    private fun copyModelAndSn() {
        val state = viewModel.uiState.value
        val lines = buildList {
            if (state.model.isNotBlank()) add(getString(R.string.field_modem_model, state.model))
            if (state.serialNumber.isNotBlank()) {
                add(getString(R.string.field_modem_sn, state.serialNumber))
            }
        }
        if (lines.isEmpty()) {
            Toast.makeText(this, R.string.toast_nothing_to_copy, Toast.LENGTH_SHORT).show()
            return
        }
        copyText(lines.joinToString("\n"), getString(R.string.label_model_serial))
    }

    private fun copyText(text: String, label: String) {
        if (text.isBlank()) {
            Toast.makeText(this, R.string.toast_nothing_to_copy, Toast.LENGTH_SHORT).show()
            return
        }
        val copied = ClipboardUtils.copyTextToClipboard(
            context = this,
            text = text,
            label = getString(R.string.label_scan_result),
            sensitive = true
        )
        val messageRes = if (copied) R.string.toast_copied else R.string.toast_copy_failed
        Toast.makeText(this, getString(messageRes, label), Toast.LENGTH_SHORT).show()
    }
}
