package com.qrscaner.qrmlc

import android.os.Bundle
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.qrscaner.qrmlc.data.ScanRecord
import com.qrscaner.qrmlc.data.ScanRecordType
import com.qrscaner.qrmlc.databinding.ActivityHistoryBinding
import com.qrscaner.qrmlc.ui.HistoryViewModel
import com.qrscaner.qrmlc.ui.ScanHistoryAdapter
import com.qrscaner.qrmlc.ui.ScanRecordText
import kotlinx.coroutines.launch

class HistoryActivity : AppCompatActivity() {
    private lateinit var binding: ActivityHistoryBinding
    private val viewModel: HistoryViewModel by viewModels()
    private lateinit var adapter: ScanHistoryAdapter
    private var currentRecords: List<ScanRecord> = emptyList()
    private var searchQuery: String = ""
    private var selectedType: ScanRecordType? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemBars.enableEdgeToEdge(
            this,
            lightSystemBarIcons = !SystemBars.isNightMode(this)
        )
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
        binding.searchInput.doAfterTextChanged { editable ->
            searchQuery = editable?.toString().orEmpty()
            applyFilter()
        }
        binding.chipAll.setOnClickListener {
            selectedType = null
            applyFilter()
        }
        binding.chipConfig.setOnClickListener {
            selectedType = ScanRecordType.OPTICAL_MODEM_CONFIG
            applyFilter()
        }
        binding.chipSerial.setOnClickListener {
            selectedType = ScanRecordType.OPTICAL_MODEM_SN
            applyFilter()
        }
        binding.chipMac.setOnClickListener {
            selectedType = ScanRecordType.STB_MAC
            applyFilter()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.records.collect { records ->
                    currentRecords = records
                    applyFilter()
                }
            }
        }
    }

    private fun applyFilter() {
        val query = searchQuery.trim()
        val filtered = currentRecords.filter { record ->
            (selectedType == null || record.type == selectedType) &&
                matchesQuery(record, query)
        }
        adapter.submitList(filtered)

        val total = currentRecords.size
        val filteredEmpty = total > 0 && filtered.isEmpty()
        binding.summaryText.text = getString(R.string.history_count, filtered.size)
        binding.emptyView.isVisible = filtered.isEmpty()
        binding.historyList.isVisible = filtered.isNotEmpty()
        binding.emptyTitleTv.setText(
            if (filteredEmpty) R.string.history_filter_empty_title else R.string.history_empty_title
        )
        binding.emptyHintTv.setText(
            if (filteredEmpty) R.string.history_filter_empty_hint else R.string.history_empty_hint
        )
        binding.clearButton.isEnabled = total > 0
        binding.clearButton.alpha = if (total > 0) 1f else 0.45f
    }

    private fun matchesQuery(record: ScanRecord, query: String): Boolean {
        if (query.isEmpty()) return true
        return listOf(
            record.value,
            record.ssid,
            record.password,
            record.loginPassword,
            record.model
        ).any { it.contains(query, ignoreCase = true) }
    }

    private fun copyRecord(record: ScanRecord) {
        val typeLabel = getString(ScanRecordText.typeLabelRes(record.type))
        val copied = ClipboardUtils.copyTextToClipboard(
            context = this,
            text = ScanRecordText.content(this, record),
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
        Snackbar.make(binding.root, R.string.history_deleted, Snackbar.LENGTH_LONG)
            .setAction(R.string.history_undo) { viewModel.restore(record) }
            .show()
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
