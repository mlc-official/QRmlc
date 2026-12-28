package com.qrscaner.qrmlc.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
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
 * 同一类型、同一内容重复保存时更新时间并移动到列表顶部。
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

        val record = ScanRecord(
            id = UUID.randomUUID().toString(),
            type = type,
            value = normalizedValue,
            timestamp = timestamp
        )
        appContext.scanHistoryDataStore.edit { preferences ->
            val current = decode(preferences[recordsKey])
            val updated = buildList {
                add(record)
                addAll(current.filterNot { it.type == type && it.value == normalizedValue })
            }.take(MAX_RECORDS)
            preferences[recordsKey] = encode(updated)
        }
        return record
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
                            add(ScanRecord(id, type, value, timestamp))
                        }
                    }
                }.sortedByDescending { it.timestamp }.take(MAX_RECORDS)
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
