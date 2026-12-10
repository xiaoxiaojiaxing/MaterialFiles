/*
 * SamplePluginService.kt —— 示例插件的契约实现
 *
 * 【逻辑脉络】
 * Manifest 里的 <service> 必须是 android.app.Service 子类；IPluginService.Stub
 * （Binder 实现）由它的 onBind() 返回。两者常被混淆：
 *   Service   —— Android 组件（生命周期、bindService 的目标）
 *   Stub      —— AIDL 生成的 Binder 骨架（真正的接口实现）
 * open() 里启动 TextViewerActivity 展示文件内容——文件内容经宿主授权的
 * content:// URI 读取，插件不需要任何存储权限。
 */
package com.example.mfpluginsample

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import me.zhanghai.android.files.plugin.api.IPluginCallback
import me.zhanghai.android.files.plugin.api.IPluginService

class SamplePluginService : Service() {

    /** AIDL Binder 实现：真正的接口逻辑在这里。 */
    private val binder = object : IPluginService.Stub() {

        /** 契约版本（当前为 1）。 */
        override fun getApiVersion(): Int = 1

        /**
         * 能力自述：viewer 类型，处理 text/plain 与 text/＋ 通配（+ 代表任意）。
         * 键名见 PluginContract.CAP_KEY_*（宿主解析用）。
         */
        override fun getCapabilities(): String = """
            {
              "name": "示例文本查看器",
              "version": "1.0.0",
              "capabilities": ["viewer"],
              "mimeTypes": ["text/plain", "text/*"],
              "actions": [],
              "priority": 100,
              "settingsActivity": ""
            }
        """.trimIndent()

        /**
         * 打开文件：启动查看器 Activity 并传入 URI。
         * URI 已由宿主 grantUriPermission，Activity 内用 ContentResolver 读取。
         * 返回 0 表示已接管。
         */
        override fun open(uri: Uri?, mimeType: String?, options: Bundle?): Int {
            if (uri == null) return -3 // ERR_BAD_URI
            val intent = Intent(this@SamplePluginService, TextViewerActivity::class.java).apply {
                data = uri
                putExtra(TextViewerActivity.EXTRA_MIME_TYPE, mimeType ?: "text/plain")
                putExtra(
                    TextViewerActivity.EXTRA_FILE_NAME,
                    options?.getString("file_name") ?: ""
                )
                // Activity 在插件自己的任务栈打开，不污染宿主返回栈
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            return 0
        }

        /** 示例插件不提供文件动作。 */
        override fun performAction(
            action: String?,
            uris: MutableList<Uri>?,
            callback: IPluginCallback?
        ): Int {
            callback?.onError(-2, "action not supported: $action") // ERR_ACTION_UNSUPPORTED
            return -2
        }

        /** 无设置页。 */
        override fun getSettingsActivity(): String = ""
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
