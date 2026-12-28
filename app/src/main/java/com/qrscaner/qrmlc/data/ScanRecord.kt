package com.qrscaner.qrmlc.data

enum class ScanRecordType(val storageKey: String) {
    OPTICAL_MODEM_SN("optical_modem_sn"),
    STB_MAC("stb_mac");

    companion object {
        fun fromStorageKey(key: String?): ScanRecordType? {
            return entries.firstOrNull { it.storageKey == key }
        }
    }
}

data class ScanRecord(
    val id: String,
    val type: ScanRecordType,
    val value: String,
    val timestamp: Long
)
