/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 */

package me.zhanghai.android.files.openlist

import openlistlib.Openlistlib
import org.json.JSONArray
import org.json.JSONObject

/**
 * Client for the embedded OpenList logic layer. Storage CRUD and driver
 * metadata go through the gomobile bindings directly (no HTTP round-trip);
 * file access still uses the loopback WebDAV endpoint.
 */
object OpenListApi {
    /** Cached driver name list (display names, e.g. "115 Cloud"). */
    @Volatile
    private var cachedDriverNames: List<String>? = null

    fun driverNames(refresh: Boolean = false): List<String> {
        cachedDriverNames?.takeIf { !refresh }?.let { return it }
        OpenListRuntime.ensureStarted()
        val array = JSONArray(Openlistlib.driverNamesJson())
        val names = (0 until array.length()).map { array.getString(it) }.sorted()
        cachedDriverNames = names
        return names
    }

    fun driverInfo(driver: String): DriverInfo {
        OpenListRuntime.ensureStarted()
        val json = JSONObject(Openlistlib.driverInfoJson(driver))
        return DriverInfo.fromJson(driver, json)
    }

    /**
     * Creates or updates one storage record in the embedded core. [body] is the
     * OpenList storage JSON (mount_path, driver, addition, ...). Returns the
     * core record id.
     */
    fun upsertStorage(body: JSONObject): Int {
        OpenListRuntime.ensureStarted()
        return Openlistlib.upsertStorage(body.toString()).toInt()
    }

    fun deleteStorage(id: Int) {
        OpenListRuntime.ensureStarted()
        Openlistlib.deleteStorage(id.toLong())
    }

    /**
     * Reconciles the core's storage table with the app-side authoritative list.
     * Each element of [bodies] is one storage record as JSON. Returns the
     * reconciled records with core ids filled in.
     */
    fun syncStorages(bodies: List<String>): List<JSONObject> {
        if (bodies.isEmpty()) return emptyList()
        OpenListRuntime.ensureStarted()
        val result = JSONArray(Openlistlib.syncStorages(JSONArray(bodies).toString()))
        return (0 until result.length()).map { result.getJSONObject(it) }
    }
}
