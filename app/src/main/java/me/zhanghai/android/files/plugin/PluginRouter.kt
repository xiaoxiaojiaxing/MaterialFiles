/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * PluginRouter.kt —— 文件打开的插件路由决策链
 *
 * 【逻辑脉络】
 * 打开文件时的优先级链（与 docs/PLUGIN_SYSTEM.zh-CN.md §3.4 一致）：
 *
 *   1. 内置能力（图片/文本查看器等本应用 Activity 可处理）→ 不动现状
 *   2. 声明了该 MIME 的插件 → 唯一则直接打开；多个弹选择器
 *   3. 无插件 → 返回 false，走原 ACTION_VIEW 系统分发
 *
 * 为何内置优先：零回归——未装插件的用户行为完全不变；装了插件的用户
 * 在"打开方式"里可显式选插件（覆盖内置）。此约定写入 API 文档。
 *
 * MIME 匹配：精确匹配 + 通配（text/＋ 匹配 text/plain）。
 * URI 授权：调用插件 open() 前 grantUriPermission 读写（插件独立进程，
 * 无隐式授权）；授权范围仅该 URI，插件应即时消费。
 */

package me.zhanghai.android.files.plugin

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.intentType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.plugin.api.IPluginService
import me.zhanghai.android.files.plugin.api.PluginContract
import java8.nio.file.Path

object PluginRouter {

    /** 路由结果：交给哪个处理器。 */
    sealed class Decision {
        /** 内置查看器/系统分发（路由未接管，调用方走原逻辑）。 */
        object Pass : Decision()
        /** 单个插件直接接管。 */
        data class Plugin(val descriptor: PluginDescriptor) : Decision()
        /** 多个插件冲突，需要 UI 选择（调用方弹 PluginChooserDialog）。 */
        data class Choose(val descriptors: List<PluginDescriptor>) : Decision()
    }

    /**
     * MIME 匹配：精确（application/pdf）或前缀通配（text/＋）。
     * 空模式列表 = 不匹配任何文件（而非匹配全部——能力应显式声明）。
     */
    fun matchesMime(patterns: List<String>, mimeType: String): Boolean {
        if (patterns.isEmpty()) return false
        return patterns.any { pattern ->
            when {
                pattern == mimeType -> true
                pattern.endsWith("/*") -> mimeType.startsWith(pattern.dropLast(1))
                else -> false
            }
        }
    }

    /**
     * 为一次文件打开做路由决策（纯计算，不发起 IPC——绑定是异步的，由
     * executeOpen 负责）。返回 Pass 时调用方走原有打开逻辑。
     */
    fun decide(context: Context, mimeType: MimeType): Decision {
        // 发现阶段拿不到运行时能力（mime 在 getCapabilities 里），
        // 故发现层只判断"有没有插件"，精确匹配在 executeOpen 绑定后校验。
        val plugins = PluginManager.discover(context)
        if (plugins.isEmpty()) {
            return Decision.Pass
        }
        // 内置处理器优先：本应用 Activity 能处理 VIEW 则不动现状
        if (builtinResolves(context, mimeType)) {
            return Decision.Pass
        }
        // 单插件直接走（绑定后 mime 不匹配则 open() 拒绝并回退）；
        // 多插件弹选择器由调用方（ChooserDialog）承接。
        return if (plugins.size == 1) {
            Decision.Plugin(plugins.first())
        } else {
            Decision.Choose(plugins)
        }
    }

    /**
     * 执行打开：绑定插件 → 授予 URI 权限 → IPluginService.open()。
     * open() 返回负值（拒绝/不匹配）时回退系统打开，保证文件总能被打开。
     */
    fun executeOpen(
        context: Context,
        descriptor: PluginDescriptor,
        path: Path,
        mimeType: MimeType,
        fallback: () -> Unit
    ) {
        PluginManager.bind(context, descriptor, object : PluginManager.BindCallback {
            override fun onBound(service: IPluginService, capabilities: PluginCapabilities) {
                // 能力校验：插件必须声明 viewer 且 MIME 匹配，否则回退
                if (PluginContract.CAP_VIEWER !in capabilities.capabilities ||
                    !matchesMime(capabilities.mimeTypes, mimeType.value)
                ) {
                    fallback()
                    return
                }
                val uri = path.fileProviderUri
                // 显式授权给插件包：独立进程无隐式权限，读写都要给
                runCatching {
                    context.grantUriPermission(
                        descriptor.packageName, uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                }
                val options = Bundle().apply {
                    putString(PluginContract.OPT_FILE_NAME, path.fileName?.toString() ?: "")
                }
                // 优先由宿主（前台）代发 VIEW Intent 拉起插件 Activity：
                // Android 14+ 的后台活动启动（BAL）限制会拦截插件 Service 内部的
                // startActivity（WSA 实测 BAL_BLOCK），而宿主自己启动不受限。
                val viewIntent = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, mimeType.intentType)
                    .setPackage(descriptor.packageName)
                    .putExtra(PluginContract.OPT_FILE_NAME, path.fileName?.toString() ?: "")
                    .addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            // 选择器路径用 applicationContext 启动，必须带 NEW_TASK
                            //（否则抛异常落到 open() 又被 BAL 拦截——WSA 实测）
                            Intent.FLAG_ACTIVITY_NEW_TASK
                    )
                val launched = runCatching {
                    context.startActivity(viewIntent)
                    true
                }.getOrDefault(false)
                if (launched) return

                // 备用通道：插件在 open() 内自行启动 UI（旧插件/特殊处理；
                // 注意受 BAL 限制，仅在插件进程有可见界面时可靠）
                val result = runCatching {
                    service.open(uri, mimeType.value, options)
                }.getOrDefault(PluginContract.ERR_UNKNOWN)
                if (result < 0) {
                    // 插件拒绝（MIME 变化等罕见情况）→ 系统兜底
                    fallback()
                }
            }

            override fun onError(reason: String) {
                // 绑定失败（插件崩溃/超时）→ 系统兜底，文件照常可开
                fallback()
            }
        })
    }

    /** 本应用是否有 Activity 能以 ACTION_VIEW 处理该 MIME（内置查看器判定）。 */
    private fun builtinResolves(context: Context, mimeType: MimeType): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.EMPTY, mimeType.intentType)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PackageManager.MATCH_DEFAULT_ONLY
        } else {
            0
        }
        val resolveInfos = runCatching {
            context.packageManager.queryIntentActivities(intent, flags)
        }.getOrDefault(emptyList())
        return resolveInfos.any { it.activityInfo?.packageName == context.packageName }
    }

    /**
     * "打开方式"显式流程的入口：插件 + 系统一起给用户选。
     * 返回弹窗标题用的插件列表（可能为空 → 调用方直接走系统 chooser）。
     */
    fun pluginsForExplicitOpen(context: Context, mimeType: MimeType): List<PluginDescriptor> =
        PluginManager.discover(context)
}
