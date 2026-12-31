package com.qrscaner.qrmlc.ui

import android.content.Context
import androidx.annotation.StringRes
import com.qrscaner.qrmlc.R
import com.qrscaner.qrmlc.data.ScanRecord
import com.qrscaner.qrmlc.data.ScanRecordType

/** 历史记录的类型名称与展示/复制内容，首页与历史页共用。 */
object ScanRecordText {
    @StringRes
    fun typeLabelRes(type: ScanRecordType): Int = when (type) {
        ScanRecordType.OPTICAL_MODEM_SN -> R.string.record_type_optical_modem_sn
        ScanRecordType.STB_MAC -> R.string.record_type_stb_mac
        ScanRecordType.OPTICAL_MODEM_CONFIG -> R.string.record_type_optical_modem_config
    }

    fun content(context: Context, record: ScanRecord): String {
        if (record.type != ScanRecordType.OPTICAL_MODEM_CONFIG) return record.value
        return buildList {
            add(context.getString(R.string.field_wifi_name, record.ssid))
            if (record.password.isNotBlank()) {
                add(context.getString(R.string.field_wifi_password, record.password))
            }
            if (record.loginPassword.isNotBlank()) {
                add(context.getString(R.string.field_login_password, record.loginPassword))
            }
            if (record.model.isNotBlank()) {
                add(context.getString(R.string.field_modem_model, record.model))
            }
            add(context.getString(R.string.field_modem_sn, record.value))
        }.joinToString("\n")
    }
}
