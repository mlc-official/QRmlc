package com.qrscaner.qrmlc

import android.os.Bundle
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.qrscaner.qrmlc.data.ScanRecord
import com.qrscaner.qrmlc.data.ScanRecordType
import com.qrscaner.qrmlc.databinding.ActivityHistoryBinding
import com.qrscaner.qrmlc.ui.HistoryViewModel
import com.qrscaner.qrmlc.ui.ScanHistoryAdapter
import kotlinx.coroutines.launch

class HistoryActivity : AppCompatActivity() {
    private lateinit var binding: ActivityHistoryBinding
    private val viewModel: HistoryViewModel by viewModels()
    private lateinit var adapter: ScanHistoryAdapter
    private var currentRecords: List<ScanRecord> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemBars.enableEdgeToEdge(this, lightSystemBarIcons = true)
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        SystemBars.applyInsetsPadding(binding.root)

        adapter = ScanHistoryAdapter(
            onCopy = ::copyRecord,
            onDelete = ::deleteRecord
        )
        binding.historyList.layoutManager = LinearLayoutManager(this)
        binding.historyList.adapter = adapter

        binding.backButton.setOnClickListener { finish() }
        binding.clearButton.setOnClickListener { confirmClearAll() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.records.collect { records ->
                    currentRecords = records
                    render(records)
                }
            }
        }
    }

    private fun render(records: List<ScanRecord>) {
        adapter.submitList(records)
        binding.summaryText.text = getString(R.string.history_count, records.size)
        binding.emptyView.isVisible = records.isEmpty()
        binding.historyList.isVisible = records.isNotEmpty()
        binding.clearButton.isEnabled = records.isNotEmpty()
        binding.clearButton.alpha = if (records.isNotEmpty()) 1f else 0.45f
    }

    private fun copyRecord(record: ScanRecord) {
        val typeLabel = getString(
            when (record.type) {
                ScanRecordType.OPTICAL_MODEM_SN -> R.string.record_type_optical_modem_sn
                ScanRecordType.STB_MAC -> R.string.record_type_stb_mac
            }
        )
        val copied = ClipboardUtils.copyTextToClipboard(
            context = this,
            text = record.value,
            label = getString(R.string.label_scan_result),
            sensitive = true
        )
        val message = if (copied) {
            getString(R.string.toast_copied, typeLabel)
        } else {
            getString(R.string.toast_copy_failed)
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun deleteRecord(record: ScanRecord) {
        viewModel.delete(record)
        Toast.makeText(this, R.string.history_deleted, Toast.LENGTH_SHORT).show()
    }

    private fun confirmClearAll() {
        if (currentRecords.isEmpty()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.history_clear_confirm_title)
            .setMessage(R.string.history_clear_confirm_message)
            .setNegativeButton(R.string.history_cancel, null)
            .setPositiveButton(R.string.history_confirm) { _, _ -> viewModel.clearAll() }
            .show()
    }
}
