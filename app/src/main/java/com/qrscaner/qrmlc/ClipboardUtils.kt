package com.qrscaner.qrmlc

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/**
 * 剪贴板工具类：复制文本到剪贴板
 */
object ClipboardUtils {
    /**
     * 复制文本到系统剪贴板
     * @param context 上下文
     * @param text 要复制的文本内容
     * @param label 剪贴板标签（可自定义，比如"WIFI密码"）
     * @return Boolean 是否复制成功
     */
    fun copyTextToClipboard(context: Context, text: String, label: String = "复制的文本"): Boolean {
        if (text.isEmpty()) return false

        // 获取系统剪贴板管理器
        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        // 创建剪贴板数据
        val clipData = ClipData.newPlainText(label, text)
        // 设置到剪贴板
        clipboardManager.setPrimaryClip(clipData)

        return true
    }
}