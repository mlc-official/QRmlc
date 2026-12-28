package com.qrscaner.qrmlc.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.qrscaner.qrmlc.R
import com.qrscaner.qrmlc.data.ScanRecord
import com.qrscaner.qrmlc.data.ScanRecordType
import com.qrscaner.qrmlc.databinding.ItemScanRecordBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ScanHistoryAdapter(
    private val onCopy: (ScanRecord) -> Unit,
    private val onDelete: (ScanRecord) -> Unit
) : ListAdapter<ScanRecord, ScanHistoryAdapter.RecordViewHolder>(RecordDiffCallback) {

    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).id.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecordViewHolder {
        val binding = ItemScanRecordBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return RecordViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RecordViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class RecordViewHolder(
        private val binding: ItemScanRecordBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(record: ScanRecord) {
            binding.recordType.setText(
                when (record.type) {
                    ScanRecordType.OPTICAL_MODEM_SN -> R.string.record_type_optical_modem_sn
                    ScanRecordType.STB_MAC -> R.string.record_type_stb_mac
                }
            )
            binding.recordValue.text = record.value
            binding.recordTime.text = dateFormatter.format(Date(record.timestamp))
            binding.copyButton.setOnClickListener { onCopy(record) }
            binding.deleteButton.setOnClickListener { onDelete(record) }
        }
    }

    private object RecordDiffCallback : DiffUtil.ItemCallback<ScanRecord>() {
        override fun areItemsTheSame(oldItem: ScanRecord, newItem: ScanRecord): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: ScanRecord, newItem: ScanRecord): Boolean {
            return oldItem == newItem
        }
    }
}
