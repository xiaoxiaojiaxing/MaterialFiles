/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 */

package me.zhanghai.android.files.openlist

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Thin client for the embedded OpenList admin REST API. All calls run against
 * the loopback endpoint managed by [OpenListRuntime].
 */
object OpenListApi {
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Cached driver name list (display names, e.g. "115 Cloud"). */
    @Volatile
    private var cachedDriverNames: List<String>? = null

    fun driverNames(refresh: Boolean = false): List<String> {
        cachedDriverNames?.takeIf { !refresh }?.let { return it }
        val data = getRaw("/api/admin/driver/names")
        val array = data as? JSONArray ?: JSONArray()
        val names = (0 until array.length()).map { array.getString(it) }.sorted()
        cachedDriverNames = names
        return names
    }

    fun driverInfo(driver: String): DriverInfo {
        val json = get("/api/admin/driver/info?driver=${urlEncode(driver)}")
        return DriverInfo.fromJson(driver, json)
    }

    fun listStorages(): List<OpenListStorageInfo> {
        val json = get("/api/admin/storage/list?page=1&per_page=0")
        val content = json.optJSONArray("content") ?: JSONArray()
        return (0 until content.length()).map { OpenListStorageInfo.fromJson(content.getJSONObject(it)) }
    }

    /** Creates a storage and returns its id. */
    fun createStorage(body: JSONObject): Int {
        val json = post("/api/admin/storage/create", body)
        return json.optInt("id", 0)
    }

    fun updateStorage(body: JSONObject) {
        post("/api/admin/storage/update", body)
    }

    fun deleteStorage(id: Int) {
        post("/api/admin/storage/delete?id=$id", null)
    }

    fun enableStorage(id: Int) {
        post("/api/admin/storage/enable?id=$id", null)
    }

    fun disableStorage(id: Int) {
        post("/api/admin/storage/disable?id=$id", null)
    }

    fun reloadAllStorages() {
        post("/api/admin/storage/load_all", null)
    }

    // region HTTP plumbing

    /** Returns the `data` element of the response envelope, whatever its type. */
    private fun getRaw(path: String): Any? {
        OpenListRuntime.ensureStarted()
        val request = Request.Builder()
            .url(OpenListRuntime.baseUrl + path)
            .header("Authorization", OpenListRuntime.adminToken())
            .get()
            .build()
        return client.newCall(request).execute().use { parseRaw(it) }
    }

    private fun get(path: String): JSONObject {
        return getRaw(path) as? JSONObject ?: JSONObject()
    }

    private fun post(path: String, body: JSONObject?): JSONObject {
        OpenListRuntime.ensureStarted()
        val requestBuilder = Request.Builder()
            .url(OpenListRuntime.baseUrl + path)
            .header("Authorization", OpenListRuntime.adminToken())
        if (body != null) {
            requestBuilder.post(body.toString().toRequestBody(JSON))
        } else {
            requestBuilder.post("".toRequestBody(JSON))
        }
        return client.newCall(requestBuilder.build()).execute().use {
            parseRaw(it) as? JSONObject ?: JSONObject()
        }
    }

    private fun parseRaw(response: okhttp3.Response): Any? {
        val text = response.body?.string() ?: ""
        if (!response.isSuccessful) {
            throw IOException("OpenList API ${response.code}: $text")
        }
        val json = JSONObject(text)
        val code = json.optInt("code", 200)
        if (code !in 200..299) {
            throw IOException("OpenList API error $code: ${json.optString("message")}")
        }
        return json.opt("data")
    }

    private fun urlEncode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    // endregion
}
