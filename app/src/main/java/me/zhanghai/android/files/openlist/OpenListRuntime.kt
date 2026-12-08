/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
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
 * Manages the embedded OpenList core (gomobile binding) as a local-only service.
 *
 * The core runs an OpenList server bound to 127.0.0.1; storage configuration is
 * done through the admin REST API and file access through the local WebDAV
 * endpoint, reusing the existing WebDAV file system provider.
 */
object OpenListRuntime : Event, LogCallback {
    private const val TAG = "OpenListRuntime"

    /** Fixed loopback HTTP port for the embedded core. */
    private const val HTTP_PORT = 15244

    private val dataDir: File
        get() = File(application.filesDir, "openlist")

    @Volatile
    private var initialized = false

    @Volatile
    private var started = false

    val baseUrl: String
        get() = "http://127.0.0.1:$httpPort"

    @Volatile
    var httpPort: Int = HTTP_PORT
        private set

    /** Initializes the core (loads config) without starting the HTTP server. */
    @Synchronized
    fun ensureInit() {
        if (initialized) return
        dataDir.mkdirs()
        writeConfigIfMissing()
        Openlistlib.setConfigData(dataDir.absolutePath)
        Openlistlib.setConfigLogStd(false)
        Openlistlib.setConfigDebug(false)
        Openlistlib.init(this, this)
        initialized = true
    }

    /** Starts the embedded server in local (loopback-only) mode if not already running. */
    @Synchronized
    fun ensureStarted() {
        if (started && Openlistlib.isRunning("")) {
            return
        }
        ensureInit()
        if (Openlistlib.isRunning("")) {
            started = true
            refreshPort()
            return
        }
        Openlistlib.setAdminPassword(adminPassword())
        val options = JSONObject().put("mode", "local").toString()
        try {
            Openlistlib.startWithOptions(options)
        } catch (e: Exception) {
            Log.e(TAG, "failed to start OpenList core", e)
            throw e
        }
        started = true
        refreshPort()
        Log.i(TAG, "OpenList core started at $baseUrl")
    }

    fun isRunning(): Boolean = initialized && Openlistlib.isRunning("")

    /** Issues an admin JWT for the REST API. */
    fun adminToken(): String {
        ensureStarted()
        return Openlistlib.adminToken()
    }

    fun shutdown() {
        if (!initialized) return
        runCatching { Openlistlib.shutdown(3000) }
            .onFailure { Log.w(TAG, "shutdown failed", it) }
        started = false
    }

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
     * The admin password used for local WebDAV basic auth. Generated once and
     * persisted in the app's private preferences file.
     */
    private fun adminPassword(): String {
        val prefs = application.getSharedPreferences("openlist_runtime", 0)
        var password = prefs.getString("admin_password", null)
        if (password.isNullOrEmpty()) {
            password = buildString {
                val bytes = ByteArray(16)
                java.security.SecureRandom().nextBytes(bytes)
                bytes.forEach { append("%02x".format(it)) }
            }
            prefs.edit().putString("admin_password", password).apply()
        }
        return password
    }

    /** Username used together with [adminPassword] for local WebDAV auth. */
    const val ADMIN_USERNAME = "admin"

    fun webdavPassword(): String {
        ensureInit()
        return adminPassword()
    }

    private fun writeConfigIfMissing() {
        val config = File(dataDir, "config.json")
        if (config.exists()) return
        val jwtSecret = buildString {
            val bytes = ByteArray(16)
            java.security.SecureRandom().nextBytes(bytes)
            bytes.forEach { append("%02x".format(it)) }
        }
        // Minimal config; missing fields fall back to OpenList defaults.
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

    // region Event / LogCallback

    override fun onStartError(type: String, err: String) {
        Log.e(TAG, "onStartError: $type: $err")
    }

    override fun onShutdown(type: String) {
        Log.i(TAG, "onShutdown: $type")
        started = false
    }

    override fun onProcessExit(code: Long) {
        Log.w(TAG, "onProcessExit: $code")
        started = false
    }

    override fun onLog(level: Short, time: Long, message: String) {
        // Verbose core logging is intentionally dropped; keep warnings and above.
        if (level <= 3 /* logrus.ErrorLevel and below incl. fatal/panic */) {
            Log.w(TAG, message)
        }
    }

    // endregion
}
