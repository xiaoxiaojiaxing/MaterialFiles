/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * OpenListRuntime.kt —— 内嵌 OpenList 核心的生命周期管理器
 *
 * 【逻辑脉络】
 * 核心是一个用 gomobile 打包进 APK 的 Go 运行时（libgojni.so），
 * 在应用进程内跑一个"本地模式"的 OpenList 服务：
 *   - 仅监听 127.0.0.1（local 模式，不对外暴露）；
 *   - 通过 gomobile 绑定做存储 CRUD（OpenListApi）；
 *   - 通过回环 WebDAV 提供文件读写（OpenListStorage.path 指向它）。
 *
 * 生命周期三阶段：
 *   ensureInit()    —— 一次性初始化：建数据目录、写 config.json、
 *                      设置数据/日志配置、init 加载数据库与全部驱动
 *   ensureStarted() —— 启动 HTTP/WebDAV 端点（幂等，可重复调用）；
 *                      先检查 isRunning 防重复启动
 *   shutdown()      —— 优雅停机（进程退出/测试用）
 *
 * 线程模型：ensureInit/ensureStarted 用 @Synchronized 串行化，
 * 避免并行调用（如列表页与预热同时触发）导致双重初始化；
 * started/initialized 用 @Volatile 保证跨线程可见。
 */

package me.zhanghai.android.files.openlist

import android.util.Log
import me.zhanghai.android.files.app.application
import openlistlib.Event
import openlistlib.LogCallback
import openlistlib.Openlistlib
import org.json.JSONObject
import java.io.File

/**
 * 管理内嵌 OpenList 核心（gomobile 绑定）为"仅本机"服务。
 *
 * 核心绑定 127.0.0.1；存储配置经绑定调用完成，文件访问经本地 WebDAV
 * 端点完成（复用原版 WebDAV 文件系统 Provider）。
 */
object OpenListRuntime : Event, LogCallback {
    private const val TAG = "OpenListRuntime"

    /**
     * 回环 HTTP 的首选端口。若被占用，OpenList 自动 +1 重试
     * （见 Go 侧 netutil；成功后经 runtimeStatus 读回真实端口）。
     */
    private const val HTTP_PORT = 15244

    /**
     * 核心数据目录：<filesDir>/openlist/。
     * 内含 config.json、SQLite 数据库（openlist.db）等运行时文件。
     * 放应用私有目录：不占外部存储、卸载即清、其他应用不可读。
     */
    private val dataDir: File
        get() = File(application.filesDir, "openlist")

    /** 是否已跑过 ensureInit（加载配置与数据库）。 */
    @Volatile
    private var initialized = false

    /** 是否已跑过 ensureStarted（HTTP/WebDAV 端点是否曾拉起）。 */
    @Volatile
    private var started = false

    /** WebDAV/回环访问的基址（含实际端口）。 */
    val baseUrl: String
        get() = "http://127.0.0.1:$httpPort"

    /**
     * 实际监听端口。默认 15244；启动后由 refreshPort() 从 runtimeStatus
     * 校正（端口被占用时核心会自增，必须读回，否则 WebDAV 会连错端口）。
     */
    @Volatile
    var httpPort: Int = HTTP_PORT
        private set

    /**
     * 初始化核心（不启动 HTTP 服务）。
     *
     * 流程：幂等检查 → 建目录 → 首次写 config.json（含随机 jwt_secret）
     * → setConfigData 指定数据目录 → setConfigLogStd(false) 关闭 stdout 日志
     * （改走 LogCallback 进 logcat）→ setConfigDebug(false) 关调试模式
     * → init 加载数据库 + 注册全部 87 驱动 → 标记 initialized。
     *
     * 失败语义：init 抛出的异常向上传播（调用方多在 IO 协程里接）。
     */
    @Synchronized
    fun ensureInit() {
        // 幂等：已初始化直接返回（大多数调用走这条快路径）
        if (initialized) return
        dataDir.mkdirs()
        // config.json 只在缺失时写入——保留用户可能的手工改动与既有 jwt_secret
        writeConfigIfMissing()
        // 以下三个 setConfig* 必须在 init 之前调用（Go 侧 init 时读取）
        Openlistlib.setConfigData(dataDir.absolutePath)
        Openlistlib.setConfigLogStd(false)
        Openlistlib.setConfigDebug(false)
        // init：打开 SQLite、加载存储记录、把 87 个驱动注册进 registry
        Openlistlib.init(this, this)
        initialized = true
    }

    /**
     * 启动内嵌服务（local 模式）。幂等：已在运行则只刷新端口。
     *
     * 流程：isRunning 双检（第一道防线）→ ensureInit → isRunning 复检
     * （init 与 start 之间可能被别的线程抢先）→ 设置管理密码
     * → startWithOptions("local") 拉起回环 WebDAV → 记录状态与端口。
     *
     * local 模式含义（Go 侧 bootstrap.run）：只起 net/http WebDAV，
     * 不加载 gin/REST/S3/FTP/SFTP/QUIC 服务端——这是 v1.0.2 逻辑层精简的核心。
     */
    @Synchronized
    fun ensureStarted() {
        // 第一道：本地标志 + Go 侧真实状态都为真才走快路径
        if (started && Openlistlib.isRunning("")) {
            return
        }
        ensureInit()
        // 第二道：可能其他调用方刚启动完，避免重复 startWithOptions
        if (Openlistlib.isRunning("")) {
            started = true
            refreshPort()
            return
        }
        // WebDAV Basic 认证的密码（生成一次持久化，见 adminPassword()）
        Openlistlib.setAdminPassword(adminPassword())
        // local 模式：核心只对外提供回环 WebDAV + 绑定 API
        val options = JSONObject().put("mode", "local").toString()
        try {
            Openlistlib.startWithOptions(options)
        } catch (e: Exception) {
            // 启动失败必须向上抛：调用方需要感知（如保存存储前的预检）
            Log.e(TAG, "failed to start OpenList core", e)
            throw e
        }
        started = true
        refreshPort()
        Log.i(TAG, "OpenList core started at $baseUrl")
    }

    /** 核心是否在运行（initialized 且 Go 侧 isRunning）。 */
    fun isRunning(): Boolean = initialized && Openlistlib.isRunning("")

    /**
     * 签发管理 JWT（调试/管理用途）。
     * 流程上等价于 ensureStarted + Go 侧用 jwt_secret 签发 admin 令牌。
     */
    fun adminToken(): String {
        ensureStarted()
        return Openlistlib.adminToken()
    }

    /**
     * 优雅停机。超时 3000ms（Go 侧等待 in-flight 请求结束）。
     * 停机失败仅告警不抛出（shutdown 通常在退出路径上，异常无处可去）。
     */
    fun shutdown() {
        if (!initialized) return
        runCatching { Openlistlib.shutdown(3000) }
            .onFailure { Log.w(TAG, "shutdown failed", it) }
        started = false
    }

    /**
     * 从 runtimeStatus 读回真实端口。
     * 为何必须读回：HTTP_PORT 只是首选值；若 15244 被占，核心会
     * 自动 15245、15246…递增。WebDAV 客户端用错端口会连接拒绝。
     */
    private fun refreshPort() {
        runCatching {
            val status = JSONObject(Openlistlib.runtimeStatus())
            val port = status.optInt("http_port", HTTP_PORT)
            if (port > 0) {
                httpPort = port
            }
        }.onFailure { Log.w(TAG, "failed to read runtime status", it) }
    }

    /**
     * WebDAV Basic 认证密码：首次生成 16 字节随机 hex 并持久化。
     *
     * 为何自设密码：回环端口理论上本机任何应用都可访问，随机口令
     * 把"偷连 127.0.0.1:15244 翻文件"的攻击面收到本应用内。
     * 持久化在 SharedPreferences：重启后不变（否则已保存的 WebDAV
     * 凭据缓存会失效）。
     */
    private fun adminPassword(): String {
        val prefs = application.getSharedPreferences("openlist_runtime", 0)
        var password = prefs.getString("admin_password", null)
        if (password.isNullOrEmpty()) {
            // SecureRandom → 32 位 hex（16 字节）；不走 Math.random，密码学安全
            password = buildString {
                val bytes = ByteArray(16)
                java.security.SecureRandom().nextBytes(bytes)
                bytes.forEach { append("%02x".format(it)) }
            }
            prefs.edit().putString("admin_password", password).apply()
        }
        return password
    }

    /** WebDAV Basic 认证用户名（固定 admin，与密码配对）。 */
    const val ADMIN_USERNAME = "admin"

    /**
     * 取 WebDAV 密码。ensureInit 保证密码生成逻辑（偏好文件读写）在
     * 核心可用后执行；OpenListStorage.authentication 用它构造凭据。
     */
    fun webdavPassword(): String {
        ensureInit()
        return adminPassword()
    }

    /**
     * 首次运行写入最小 config.json。
     * 字段说明：
     *   force=false         —— 不强制覆盖已有数据库
     *   jwt_secret          —— 随机 32 位 hex，签发管理令牌用
     *   token_expires_in=48 —— 令牌 48 小时
     *   scheme.address/http_port —— 绑定 127.0.0.1:15244（首选）
     *   database.type=sqlite3    —— 单文件数据库（移动场景唯一合理选择）
     * 缺失字段由 Go 侧 conf 包补默认值，所以这里只写必要项。
     * 已存在则不动：保 jwt_secret 稳定、兼容手工配置。
     */
    private fun writeConfigIfMissing() {
        val config = File(dataDir, "config.json")
        if (config.exists()) return
        val jwtSecret = buildString {
            val bytes = ByteArray(16)
            java.security.SecureRandom().nextBytes(bytes)
            bytes.forEach { append("%02x".format(it)) }
        }
        val json = JSONObject()
            .put("force", false)
            .put("jwt_secret", jwtSecret)
            .put("token_expires_in", 48)
            .put(
                "scheme",
                JSONObject()
                    .put("address", "127.0.0.1")
                    .put("http_port", HTTP_PORT)
            )
            .put(
                "database",
                JSONObject()
                    .put("type", "sqlite3")
                    .put("table_prefix", "x_")
            )
        config.writeText(json.toString())
    }

    // region Event / LogCallback —— Go 侧事件回调（经 gomobile 接口进来）

    /** 启动失败回调：type 为组件名（http 等），err 为错误描述。仅记日志。 */
    override fun onStartError(type: String, err: String) {
        Log.e(TAG, "onStartError: $type: $err")
    }

    /** 核心停机回调：清 started，下次 ensureStarted 会重新拉起。 */
    override fun onShutdown(type: String) {
        Log.i(TAG, "onShutdown: $type")
        started = false
    }

    /** Go 运行时意外退出：清 started 并告警（后续调用会尝试重启）。 */
    override fun onProcessExit(code: Long) {
        Log.w(TAG, "onProcessExit: $code")
        started = false
    }

    /**
     * 核心日志桥。level 为 logrus 级别：5=panic/4=fatal/3=error/2=warn/1=info/0=debug。
     * 只透传 ≤3（error 及以上）到 logcat——全量日志会淹没 logcat 且泄露配置细节。
     */
    override fun onLog(level: Short, time: Long, message: String) {
        if (level <= 3 /* logrus.ErrorLevel and below incl. fatal/panic */) {
            Log.w(TAG, message)
        }
    }

    // endregion
}
