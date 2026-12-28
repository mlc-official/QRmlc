package com.qrscaner.qrmlc

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle

/**
 * 剪贴板工具类。密码、串码等凭据应标记为敏感内容，避免被系统预览展示。
 */
object ClipboardUtils {
    fun copyTextToClipboard(
        context: Context,
        text: String,
        label: String = "复制的文本",
        sensitive: Boolean = false
    ): Boolean {
        if (text.isEmpty()) return false

        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clipData = ClipData.newPlainText(label, text)
        if (sensitive) {
            clipData.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        clipboardManager.setPrimaryClip(clipData)
        return true
    }
}
