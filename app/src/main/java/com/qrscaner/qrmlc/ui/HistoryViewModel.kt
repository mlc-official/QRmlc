package com.qrscaner.qrmlc.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qrscaner.qrmlc.data.ScanHistoryRepository
import com.qrscaner.qrmlc.data.ScanRecord
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = ScanHistoryRepository(application)

    val records: StateFlow<List<ScanRecord>> = repository.records
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun delete(record: ScanRecord) {
        viewModelScope.launch {
            repository.remove(record.id)
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            repository.clear()
        }
    }

    fun restore(record: ScanRecord) {
        viewModelScope.launch {
            repository.restore(record)
        }
    }
}
