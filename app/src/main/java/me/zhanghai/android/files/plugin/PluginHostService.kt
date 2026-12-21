/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * PluginHostService.kt —— 向插件开放存储空间数据面（契约 v1 补充）
 *
 * 【逻辑脉络】
 * 插件（音乐播放器的文件夹页等）需要浏览质感文件配置的存储空间
 * （WebDAV / OpenList / SMB…）。这些路径由宿主的 NIO2 Provider 体系承载，
 * 插件无法直接访问，因此宿主把它们以 FileProvider content:// URI 的形式
 * 枚举出来，并对调用插件做带前缀的读写授权。
 *
 * 调用链（插件侧）：
 *   bindService(ACTION_PLUGIN_HOST) → IPluginHostService
 *   → listStorages()        存储清单（同时完成子树 URI 授权）
 *   → listDirectory(id, p)  逐级浏览（返回的文件 URI 可直接读/播放）
 *
 * 安全两道闸：
 *   1. Manifest：android:permission = PERMISSION_PLUGIN_HOST（normal，
 *      插件 uses-permission 引用）——挡住未声明意图的随机应用
 *   2. onBindService 内校验调用方包名确实注册了 ACTION_PLUGIN 契约服务
 *      （PackageManager 查询）——只有"正经插件"能拿到数据
 * URI 授权是最小化、按需的：仅对调用方包名授权，listStorages 时以 PREFIX 形式
 * 授权存储根；由于 fileProviderUri 的单 segment 编码形式，PREFIX 匹配不到
 * 子文件，listDirectory 另对每个文件补发按 URI 的读写授权（覆盖播放场景）。
 * 卸载插件即自动回收。
 */

package me.zhanghai.android.files.plugin

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.util.Log
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.plugin.api.IPluginHostService
import me.zhanghai.android.files.plugin.api.PluginContract
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java8.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes

class PluginHostService : Service() {

    private val binder = object : IPluginHostService.Stub() {

        override fun getApiVersion(): Int = 1

        override fun listStorages(): String {
            val caller = callerPluginPackage() ?: return "[]"
            val out = JSONArray()
            for (storage in Settings.STORAGES.valueCompat) {
                val rootPath = storage.path ?: continue
                val rootUri = rootPath.fileProviderUri
                // 前缀授权：一次覆盖整个存储子树（插件逐级浏览/播放不再单独授权）
                runCatching {
                    grantUriPermission(
                        caller, rootUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    )
                }.onFailure { Log.w(TAG, "grant failed for ${storage.id}", it) }
                out.put(
                    JSONObject()
                        .put("id", storage.id.toString())
                        .put("name", storage.getDefaultName(this@PluginHostService))
                        .put("type", storage.javaClass.simpleName)
                        .put("rootUri", rootUri.toString())
                )
            }
            return out.toString()
        }

        override fun listDirectory(storageId: String, relativePath: String): String {
            val caller = callerPluginPackage() ?: return "[]"
            val storage = Settings.STORAGES.valueCompat
                .firstOrNull { it.id.toString() == storageId } ?: return "[]"
            // 相对路径解析：拒绝越狱（.. 跳出存储根）
            val rootPath = storage.path ?: return "[]"
            val dir = resolveSafe(rootPath, relativePath) ?: return "[]"
            val out = JSONArray()
            runCatching {
                Files.newDirectoryStream(dir).use { stream ->
                    val dirs = mutableListOf<JSONObject>()
                    val files = mutableListOf<JSONObject>()
                    for (entry in stream) {
                        // 单条目隔离：一个坏条目不应拖垮整个列举
                        runCatching {
                            val name = entry.fileName?.toString() ?: return@runCatching
                            // 只做一次 readAttributes：WebDAV 的列举缓存是一次性的，
                            // 若 isDirectory / size 分开读，第二次会退化为逐文件网络
                            // PROPFIND（87 个文件 ≈ 几分钟），插件端转场会一直空白。
                            val attributes = runCatching {
                                Files.readAttributes(entry, BasicFileAttributes::class.java)
                            }.getOrNull()
                            val isDir = attributes?.isDirectory ?: false
                            val uri = entry.fileProviderUri
                            if (!isDir) {
                                // 精确授权：fileProviderUri 把整条路径编码成单个
                                // path segment，PREFIX 前缀授权按 segment 比对永远
                                // 匹配不到子文件，播放时会 Permission Denial——
                                // 因此对每个文件补发按 URI 的读写授权。
                                runCatching {
                                    grantUriPermission(
                                        caller, uri,
                                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                    )
                                }.onFailure {
                                    Log.w(TAG, "grant file failed: ${entry.fileName}", it)
                                }
                            }
                            val mimeType = if (isDir) {
                                "vnd.android.document/directory"
                            } else {
                                runCatching { MimeType.guessFromPath(entry.toString()).value }
                                    .getOrDefault("application/octet-stream")
                            }
                            val obj = JSONObject()
                                .put("name", name)
                                .put("isDir", isDir)
                                .put(
                                    "size",
                                    if (isDir) 0L else attributes?.size() ?: 0L
                                )
                                .put("uri", uri.toString())
                                .put("mimeType", mimeType)
                            (if (isDir) dirs else files).add(obj)
                        }.onFailure {
                            Log.w(TAG, "skip entry in $relativePath: ${entry.fileName}", it)
                        }
                    }
                    dirs.sortBy { it.optString("name").lowercase() }
                    files.sortBy { it.optString("name").lowercase() }
                    (dirs + files).forEach { out.put(it) }
                }
            }.onFailure {
                if (it is IOException) Log.w(TAG, "listDirectory failed: $relativePath", it)
            }
            return out.toString()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = binder

    /**
     * 校验调用方是已注册插件（声明了 ACTION_PLUGIN 契约服务的包），
     * 返回其包名；校验失败返回 null（调用方拿到空数据）。
     */
    private fun callerPluginPackage(): String? {
        val uid = Binder.getCallingUid()
        val packages = packageManager.getPackagesForUid(uid) ?: return null
        val intent = Intent(PluginContract.ACTION_PLUGIN)
        val services = runCatching {
            packageManager.queryIntentServices(intent, PackageManager.GET_META_DATA)
        }.getOrDefault(emptyList())
        val pluginPkgs = services.mapNotNull { it.serviceInfo?.packageName }.toSet()
        return packages.firstOrNull { it in pluginPkgs }
    }

    /**
     * 安全解析相对路径：normalize 后必须仍位于存储根之下（防 ../ 越权）。
     */
    private fun resolveSafe(root: Path, relativePath: String): Path? {
        val rel = relativePath.trim().trim('/')
        if (rel.isEmpty()) return root
        val resolved = runCatching { root.resolve(rel).normalize() }.getOrNull() ?: return null
        return if (resolved.startsWith(root)) resolved else null
    }

    companion object {
        private const val TAG = "PluginHostService"
    }
}
