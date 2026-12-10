/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * PluginChooserDialogFragment.kt —— 多插件冲突时的打开选择器
 *
 * 【逻辑脉络】
 * PluginRouter.decide() 返回 Choose（多个插件声明了同一 MIME）时弹出。
 * 列表项 = 各插件显示名 + 最后一项"其他应用"（回退系统 ACTION_VIEW）。
 * 样式对齐 OpenFileAsDialogFragment：MaterialAlertDialogBuilder.setItems。
 * 选择插件 → PluginRouter.executeOpen（内部处理 URI 授权与失败回退）；
 * 选择"其他应用" → 直接发 ACTION_VIEW（与 openFileWithIntent 的基础意图一致）。
 */

package me.zhanghai.android.files.plugin

import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.show
import me.zhanghai.android.files.util.startActivitySafe

class PluginChooserDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val items = (args.pluginLabels + getString(R.string.plugin_chooser_other))
            .toTypedArray<CharSequence>()
        return MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(R.string.plugin_chooser_title)
            .setItems(items) { _, which ->
                if (which < args.pluginIds.size) {
                    openWithPlugin(args.pluginIds[which])
                } else {
                    openWithSystem()
                }
            }
            .create()
    }

    /** 选中插件：发现→绑定→授权→open()，失败自动回退系统。 */
    private fun openWithPlugin(pluginId: String) {
        val context = requireContext().applicationContext
        val descriptor = PluginManager.discover(context).firstOrNull { it.id == pluginId }
        if (descriptor == null) {
            openWithSystem()
            return
        }
        PluginRouter.executeOpen(context, descriptor, args.path, args.mimeType) {
            openWithSystem()
        }
    }

    /**
     * 回退：优先用宿主传入的完整 fallbackIntent（可含编辑/打开为等初始意图）；
     * 否则标准 ACTION_VIEW。用 application context 启动——绑定回调可能在
     * 对话框关闭后（Fragment 已分离）才触发，requireActivity 会抛异常。
     */
    private fun openWithSystem() {
        val intent = args.fallbackIntent
            ?: args.path.fileProviderUri.createViewIntent(args.mimeType)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        me.zhanghai.android.files.app.application.startActivitySafe(intent)
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        finish()
    }

    @Parcelize
    class Args(
        val path: @WriteWith<ParcelableParceler> Path,
        val mimeType: MimeType,
        /** 插件 id（PluginDescriptor.id）与显示名，下标对齐。 */
        val pluginIds: List<String>,
        val pluginLabels: List<String>,
        /** 点击"其他应用"时执行的完整回退意图（null → 默认 ACTION_VIEW）。 */
        val fallbackIntent: Intent? = null
    ) : ParcelableArgs

    companion object {
        /** 从宿主 Fragment 弹出选择器。fallbackIntent 为 null 时"其他应用"走标准 ACTION_VIEW。 */
        fun show(
            path: Path,
            mimeType: MimeType,
            plugins: List<PluginDescriptor>,
            fragment: androidx.fragment.app.Fragment,
            fallbackIntent: Intent? = null
        ) {
            PluginChooserDialogFragment()
                .putArgs(
                    Args(
                        path, mimeType,
                        plugins.map { it.id }, plugins.map { it.label },
                        fallbackIntent
                    )
                )
                .show(fragment)
        }
    }
}
