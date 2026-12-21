/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * PluginManager.kt —— 插件发现、绑定与连接池
 *
 * 【逻辑脉络】
 * 两个职责：
 *  1. 发现（discover）：PackageManager 查询声明了 ACTION_PLUGIN 的 Service，
 *     读 meta-data 构建 PluginDescriptor 列表。结果缓存（安装包变化时失效）。
 *  2. 绑定（bind）：bindService 是异步的，这里包一层挂起函数/回调式 API，
 *     维护 ComponentName → ServiceConnection 的连接池，进程死亡（DeathRecipient）
 *     时自动清理并允许重连。
 *
 * 线程约定：所有公开方法可在任意线程调用；内部用 synchronized 保护连接池。
 * 绑定超时（BIND_TIMEOUT_MS）防止劣质插件 onServiceConnected 永不回调。
 *
 * 安全：插件 Service 声明了 PERMISSION_PLUGIN（signature 级）才可被绑定；
 * 宿主 manifest 同样 uses-permission 该权限——三方应用无法冒充宿主绑定插件。
 */

package me.zhanghai.android.files.plugin

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import me.zhanghai.android.files.plugin.api.IPluginService
import me.zhanghai.android.files.plugin.api.PluginContract
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

object PluginManager {
    private const val TAG = "PluginManager"

    /** 绑定超时：插件 Service 超过此时长未连接视为失败。 */
    private const val BIND_TIMEOUT_MS = 5_000L

    /** 绑定结果回调：成功携带服务接口，失败携带原因。 */
    interface BindCallback {
        fun onBound(service: IPluginService, capabilities: PluginCapabilities)
        fun onError(reason: String)
    }

    /** 插件变化广播监听（卸载/更新后刷新发现缓存）。 */
    interface OnPluginsChangedListener {
        fun onPluginsChanged()
    }

    private val lock = Any()

    /** 发现缓存：null 表示未查询过。安装包变化时清空。 */
    private var cachedDescriptors: List<PluginDescriptor>? = null

    /** 连接池：ComponentName 扁平串 → 连接状态。 */
    private val connections = ConcurrentHashMap<String, PluginConnection>()

    /** 绑定专用单线程池（超时控制）。 */
    private val bindExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "plugin-bind").apply { isDaemon = true }
    }

    // region 发现

    /**
     * 列出全部可用插件（带缓存）。
     * 查询条件：Service 的 intent-filter 声明 ACTION_PLUGIN，且
     * android:permission = PERMISSION_PLUGIN（漏配 permission 的插件被拒——
     * 那属于未按契约实现，宁缺毋滥）。
     */
    fun discover(context: Context): List<PluginDescriptor> {
        synchronized(lock) {
            cachedDescriptors?.let { return it }
        }
        val pm = context.packageManager
        val intent = Intent(PluginContract.ACTION_PLUGIN)
        // Android 11+ 包可见性：宿主 manifest 的 <queries> 保证这里能查到插件
        // GET_META_DATA 是关键：不带它 ServiceInfo.metaData 为 null，
        // 版本校验会把所有插件当 api=-1 拒掉（WSA 实测踩坑）。
        val flags = PackageManager.GET_META_DATA or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                PackageManager.MATCH_DISABLED_COMPONENTS
            } else {
                0
            }
        val services = pm.queryIntentServices(intent, flags)
        val descriptors = services.mapNotNull { resolveInfo ->
            val serviceInfo = resolveInfo.serviceInfo ?: return@mapNotNull null
            // 契约校验：必须以 PERMISSION_PLUGIN 保护
            if (serviceInfo.permission != PluginContract.PERMISSION_PLUGIN) {
                Log.w(TAG, "skip plugin without contract permission: ${serviceInfo.packageName}")
                return@mapNotNull null
            }
            val metaData = serviceInfo.metaData
            val apiVersion = metaData?.getInt(PluginContract.META_API_VERSION, -1) ?: -1
            if (apiVersion < 1 || apiVersion > PluginContract.API_VERSION) {
                Log.w(
                    TAG, "skip plugin with incompatible api $apiVersion: " +
                        serviceInfo.packageName
                )
                return@mapNotNull null
            }
            PluginDescriptor(
                id = ComponentName(serviceInfo.packageName, serviceInfo.name).flattenToString(),
                componentName = ComponentName(serviceInfo.packageName, serviceInfo.name),
                packageName = serviceInfo.packageName,
                label = runCatching {
                    serviceInfo.loadLabel(pm)?.toString() ?: serviceInfo.packageName
                }.getOrDefault(serviceInfo.packageName),
                apiVersion = apiVersion
            )
        }.sortedBy { it.label }
        synchronized(lock) { cachedDescriptors = descriptors }
        return descriptors
    }

    /** 使发现缓存失效（插件安装/卸载/更新后调用）。 */
    fun invalidate() {
        synchronized(lock) { cachedDescriptors = null }
        listeners.forEach { it.onPluginsChanged() }
    }

    private val listeners = mutableSetOf<OnPluginsChangedListener>()

    fun addOnPluginsChangedListener(listener: OnPluginsChangedListener) {
        synchronized(lock) { listeners += listener }
    }

    fun removeOnPluginsChangedListener(listener: OnPluginsChangedListener) {
        synchronized(lock) { listeners -= listener }
    }

    // endregion

    // region 绑定

    /**
     * 绑定插件（异步）。已连接则直接回调成功；连接中则排队等待；
     * 否则发起 bindService，5 秒超时。
     */
    fun bind(context: Context, descriptor: PluginDescriptor, callback: BindCallback) {
        val appContext = context.applicationContext
        // 快路径：已连接且存活
        connections[descriptor.id]?.let { conn ->
            if (conn.service != null) {
                runCatching {
                    callback.onBound(conn.service!!, conn.capabilities ?: parseCapabilities(null))
                }
                return
            }
            // 连接中：登记回调，onServiceConnected 时统一派发
            conn.pendingCallbacks += callback
            return
        }

        val conn = PluginConnection(descriptor, callback)
        connections[descriptor.id] = conn

        val bound = runCatching {
            appContext.bindService(
                Intent(PluginContract.ACTION_PLUGIN).setComponent(descriptor.componentName),
                conn,
                Context.BIND_AUTO_CREATE
            )
        }.getOrDefault(false)
        if (!bound) {
            PluginManager.connections.remove(descriptor.id)
            callback.onError("bindService returned false")
            return
        }

        // 超时看门狗：主线程回调派发，避免回调线程不确定
        bindExecutor.execute {
            try {
                TimeUnit.MILLISECONDS.sleep(BIND_TIMEOUT_MS)
            } catch (_: InterruptedException) {
                return@execute
            }
            synchronized(conn) {
                if (conn.service == null && !conn.failed) {
                    conn.failed = true
                    runCatching { appContext.unbindService(conn) }
                    PluginManager.connections.remove(descriptor.id)
                    conn.dispatchError("bind timeout")
                }
            }
        }
    }

    /** 解绑并丢弃连接（插件管理页禁用/卸载时调用）。 */
    fun unbind(context: Context, descriptor: PluginDescriptor) {
        val conn = PluginManager.connections.remove(descriptor.id) ?: return
        runCatching { context.applicationContext.unbindService(conn) }
        conn.service = null
    }

    /** 关闭全部连接（进程退出/测试用）。 */
    fun unbindAll(context: Context) {
        for (id in connections.keys.toList()) {
            val conn = connections.remove(id) ?: continue
            runCatching { context.applicationContext.unbindService(conn) }
            conn.service = null
        }
    }

    // endregion

    /**
     * 单个插件的连接状态机：
     * onServiceConnected → 握手（getApiVersion）→ 拉取 capabilities → 派发成功；
     * 任一步失败 → 派发错误并清理。
     * DeathRecipient 在插件进程死亡时自动解绑，下次 bind 重建。
     */
    private class PluginConnection(
        val descriptor: PluginDescriptor,
        firstCallback: BindCallback
    ) : ServiceConnection {
        @Volatile var service: IPluginService? = null
        @Volatile var capabilities: PluginCapabilities? = null
        @Volatile var failed = false
        val pendingCallbacks = mutableListOf<BindCallback>(firstCallback)
        private var deathRecipient: IBinder.DeathRecipient? = null

        @Synchronized
        fun dispatchError(reason: String) {
            val callbacks = pendingCallbacks.toList()
            pendingCallbacks.clear()
            callbacks.forEach { runCatching { it.onError(reason) } }
        }

        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null) {
                failed = true
                dispatchError("null binder")
                return
            }
            val svc = IPluginService.Stub.asInterface(binder)
            try {
                // 握手：版本不兼容立即拒绝
                val version = svc.apiVersion
                if (version < 1 || version > PluginContract.API_VERSION) {
                    failed = true
                    dispatchError("incompatible api version $version")
                    return
                }
                val caps = parseCapabilities(svc.capabilities)
                // 插件进程死亡监听：自动清理连接池
                deathRecipient = object : IBinder.DeathRecipient {
                    override fun binderDied() {
                        synchronized(this@PluginConnection) {
                            service = null
                            capabilities = null
                        }
                        PluginManager.connections.remove(descriptor.id)
                    }
                }
                deathRecipient?.let { recipient ->
                    runCatching { binder.linkToDeath(recipient, 0) }
                }
                service = svc
                capabilities = caps
                val callbacks = synchronized(this) {
                    pendingCallbacks.toList().also { pendingCallbacks.clear() }
                }
                callbacks.forEach { runCatching { it.onBound(svc, caps) } }
            } catch (e: RemoteException) {
                failed = true
                dispatchError("handshake failed: ${e.message}")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // 系统解绑（插件崩溃）：清状态允许重连
            synchronized(this) {
                service = null
                capabilities = null
            }
            PluginManager.connections.remove(descriptor.id)
        }

        override fun onBindingDied(name: ComponentName?) {
            failed = true
            PluginManager.connections.remove(descriptor.id)
            dispatchError("binding died")
        }

        override fun onNullBinding(name: ComponentName?) {
            failed = true
            PluginManager.connections.remove(descriptor.id)
            dispatchError("null binding (plugin service returned null)")
        }
    }
}
