/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 */

package me.zhanghai.android.files.openlist

import org.json.JSONArray
import org.json.JSONObject

/** One form field of a driver (mirrors OpenList's driver.Item). */
data class DriverItem(
    val name: String,
    val type: String,
    val default: String,
    val options: String,
    val required: Boolean,
    val help: String
) {
    val optionList: List<String>
        get() = options.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        fun fromJson(json: JSONObject): DriverItem =
            DriverItem(
                name = json.optString("name"),
                type = json.optString("type", "text"),
                default = json.optString("default"),
                options = json.optString("options"),
                required = json.optBoolean("required", false),
                help = json.optString("help")
            )
    }
}

/** Driver form metadata (mirrors OpenList's driver.Info). */
data class DriverInfo(
    val name: String,
    val common: List<DriverItem>,
    val additional: List<DriverItem>,
    val onlyProxy: Boolean,
    val noUpload: Boolean
) {
    companion object {
        fun fromJson(name: String, json: JSONObject): DriverInfo {
            val config = json.optJSONObject("config") ?: JSONObject()
            return DriverInfo(
                name = name,
                common = parseItems(json.optJSONArray("common")),
                additional = parseItems(json.optJSONArray("additional")),
                onlyProxy = config.optBoolean("only_proxy", false),
                noUpload = config.optBoolean("no_upload", false)
            )
        }

        private fun parseItems(array: JSONArray?): List<DriverItem> =
            (0 until (array?.length() ?: 0)).map { DriverItem.fromJson(array!!.getJSONObject(it)) }
    }
}

/** Minimal view of an OpenList storage record. */
data class OpenListStorageInfo(
    val id: Int,
    val mountPath: String,
    val driver: String,
    val remark: String,
    val status: String,
    val disabled: Boolean,
    val addition: String
) {
    companion object {
        fun fromJson(json: JSONObject): OpenListStorageInfo =
            OpenListStorageInfo(
                id = json.optInt("id"),
                mountPath = json.optString("mount_path"),
                driver = json.optString("driver"),
                remark = json.optString("remark"),
                status = json.optString("status"),
                disabled = json.optBoolean("disabled", false),
                addition = json.optString("addition")
            )
    }
}
