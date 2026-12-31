package com.qrscaner.qrmlc.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qrscaner.qrmlc.domain.GponConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

private val Context.scanHistoryDataStore by preferencesDataStore(name = "scan_history")

/**
 * 使用应用私有目录中的 Preferences DataStore 保存历史记录，不再直接访问公共 Downloads。
 * 同一类型、同一内容重复保存时更新时间并移动到列表顶部；
 * 光猫配置按完整配置内容去重，同一内容会置顶，不同配置会分别保留。
 */
class ScanHistoryRepository(context: Context) {
    private val appContext = context.applicationContext
    private val recordsKey = stringPreferencesKey(KEY_RECORDS)

    val records: Flow<List<ScanRecord>> = appContext.scanHistoryDataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { preferences -> decode(preferences[recordsKey]) }

    suspend fun add(
        type: ScanRecordType,
        value: String,
        timestamp: Long = System.currentTimeMillis()
    ): ScanRecord {
        val normalizedValue = value.trim()
        require(normalizedValue.isNotEmpty()) { "Record value must not be empty" }

        return addRecord(
            ScanRecord(
                id = UUID.randomUUID().toString(),
                type = type,
                value = normalizedValue,
                timestamp = timestamp
            )
        )
    }

    suspend fun addGponConfig(
        config: GponConfig,
        timestamp: Long = System.currentTimeMillis()
    ): ScanRecord {
        require(config.ssid.isNotEmpty()) { "SSID must not be empty" }
        val serialNumber = config.serialNumber.trim()
        require(serialNumber.isNotEmpty()) { "Serial number must not be empty" }
        return addRecord(
            ScanRecord(
                id = UUID.randomUUID().toString(),
                type = ScanRecordType.OPTICAL_MODEM_CONFIG,
                value = serialNumber,
                timestamp = timestamp,
                ssid = config.ssid,
                password = config.password,
                loginPassword = config.loginPassword,
                model = config.model
            )
        )
    }

    private suspend fun addRecord(record: ScanRecord): ScanRecord {
        appContext.scanHistoryDataStore.edit { preferences ->
            val current = decode(preferences[recordsKey])
            val updated = buildList {
                add(record)
                addAll(current.filterNot { isSameRecord(it, record) })
            }.take(MAX_RECORDS)
            preferences[recordsKey] = encode(updated)
        }
        return record
    }

    private fun isSameRecord(old: ScanRecord, new: ScanRecord): Boolean {
        if (old.type != new.type || old.value != new.value) return false
        if (new.type != ScanRecordType.OPTICAL_MODEM_CONFIG) return true
        return old.ssid == new.ssid &&
            old.password == new.password &&
            old.loginPassword == new.loginPassword &&
            old.model == new.model
    }

    suspend fun remove(id: String) {
        appContext.scanHistoryDataStore.edit { preferences ->
            val current = decode(preferences[recordsKey])
            val updated = current.filterNot { it.id == id }
            if (updated.size != current.size) {
                preferences[recordsKey] = encode(updated)
            }
        }
    }

    suspend fun restore(record: ScanRecord) {
        appContext.scanHistoryDataStore.edit { preferences ->
            val current = decode(preferences[recordsKey])
            if (current.any { it.id == record.id }) return@edit
            val updated = (listOf(record) + current.filterNot { isSameRecord(it, record) })
                .sortedByDescending { it.timestamp }
                .take(MAX_RECORDS)
            preferences[recordsKey] = encode(updated)
        }
    }

    suspend fun clear() {
        appContext.scanHistoryDataStore.edit { preferences ->
            preferences.remove(recordsKey)
        }
    }

    companion object {
        const val MAX_RECORDS = 500
        private const val KEY_RECORDS = "records_json"

        internal fun encode(records: List<ScanRecord>): String {
            val array = JSONArray()
            records.forEach { record ->
                array.put(
                    JSONObject()
                        .put("id", record.id)
                        .put("type", record.type.storageKey)
                        .put("value", record.value)
                        .put("timestamp", record.timestamp)
                        .apply {
                            if (record.type == ScanRecordType.OPTICAL_MODEM_CONFIG) {
                                put("ssid", record.ssid)
                                put("password", record.password)
                                put("loginPassword", record.loginPassword)
                                put("model", record.model)
                            }
                        }
                )
            }
            return array.toString()
        }

        internal fun decode(json: String?): List<ScanRecord> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(json)
                buildList {
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        val id = item.optString("id")
                        val type = ScanRecordType.fromStorageKey(item.optString("type"))
                        val value = item.optString("value")
                        val timestamp = item.optLong("timestamp")
                        if (id.isNotBlank() && type != null && value.isNotBlank() && timestamp > 0) {
                            val ssid = item.optString("ssid")
                            if (type == ScanRecordType.OPTICAL_MODEM_CONFIG && ssid.isEmpty()) continue
                            add(
                                ScanRecord(
                                    id = id,
                                    type = type,
                                    value = value,
                                    timestamp = timestamp,
                                    ssid = ssid,
                                    password = item.optString("password"),
                                    loginPassword = item.optString("loginPassword"),
                                    model = item.optString("model")
                                )
                            )
                        }
                    }
                }.sortedByDescending { it.timestamp }.take(MAX_RECORDS)
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
