/*
 * TextViewerActivity.kt —— 示例查看器 UI
 *
 * 【逻辑脉络】
 * 从 intent data（content:// URI）读取文本内容并展示：
 *   1. 标题 = 文件名（宿主通过 extra 传入）
 *   2. 读取 ContentResolver.openInputStream → 文本（截断到 64KB）
 *   3. 等宽字体展示（模拟简易代码/文本查看）
 * 纯演示 UI（无主题定制）；真实插件可换成 Compose/自定义控件。
 */
package com.example.mfpluginsample

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class TextViewerActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty()
            .ifEmpty { "文本文件" }
        title = fileName

        val output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(32, 32, 32, 32)
        }
        setContentView(ScrollView(this).apply { addView(output) })

        // 读取内容（演示：最多 64KB，防 OOM）
        val uri = intent.data
        if (uri == null) {
            output.text = "无文件 URI"
            return
        }
        runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                val truncated = if (bytes.size > 65536) bytes.copyOf(65536) else bytes
                val text = String(truncated, Charsets.UTF_8)
                output.text = if (bytes.size > 65536) {
                    text + "\n\n…（共 ${bytes.size} 字节，已截断显示）"
                } else {
                    text
                }
            } ?: run { output.text = "无法打开文件流" }
        }.onFailure {
            Toast.makeText(this, "读取失败：${it.message}", Toast.LENGTH_SHORT).show()
            output.text = "读取失败：${it.message}"
        }
    }

    companion object {
        const val EXTRA_MIME_TYPE = "mime_type"
        const val EXTRA_FILE_NAME = "file_name"
    }
}
