/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * PluginModels.kt —— 插件描述与能力的数据模型
 *
 * 【逻辑脉络】
 * 发现阶段（PackageManager 读 meta-data）产出 PluginDescriptor；
 * 绑定后从 getCapabilities() JSON 解析出 PluginCapabilities。
 * 两者一个来自静态清单、一个来自运行时 IPC，分开建模。
 * 解析一律容错（optXxx），坏插件只丢能力不崩宿主。
 */

package me.zhanghai.android.files.plugin

import android.content.ComponentName
import org.json.JSONArray
import org.json.JSONObject
import me.zhanghai.android.files.plugin.api.PluginContract

/**
 * 一个已安装插件的静态描述（来自 AndroidManifest）。
 *
 * @property id          稳定标识 = 插件 Service 的 ComponentName（扁平化字符串）
 * @property componentName  Service 组件名（bindService 用）
 * @property packageName 插件包名（设置页跳转/卸载用）
 * @property label       插件显示名（应用标签，兜底用）
 * @property apiVersion  清单声明的契约版本（与 getApiVersion 双重校验）
 */
data class PluginDescriptor(
    val id: String,
    val componentName: ComponentName,
    val packageName: String,
    val label: String,
    val apiVersion: Int
)

/**
 * 插件运行时能力（来自 IPluginService.getCapabilities() JSON）。
 *
 * @property name       显示名（可中文，优先于清单 label）
 * @property version    插件自身版本号（展示用）
 * @property capabilities 能力类型集合（viewer/action/page）
 * @property mimeTypes  可处理的 MIME（viewer 用；支持通配如 text/＋）
 * @property actions    声明的文件动作
 * @property priority   路由优先级（大者优先；同优先级按名字排序）
 * @property settingsActivity 设置页 Activity 类名（可空）
 */
data class PluginCapabilities(
    val name: String,
    val version: String,
    val capabilities: Set<String>,
    val mimeTypes: List<String>,
    val actions: List<PluginAction>,
    val priority: Int,
    val settingsActivity: String?
)

/**
 * 插件声明的一个文件动作。
 * @property name     动作标识（performAction 的 action 参数）
 * @property label    显示名（动作菜单项）
 * @property mimeTypes 适用 MIME（空 = 全部）
 */
data class PluginAction(
    val name: String,
    val label: String,
    val mimeTypes: List<String>
)

/**
 * 从容错 JSON 解析能力自述。
 * 结构（键见 PluginContract.CAP_KEY_*）：
 * {"name":...,"version":...,"capabilities":[...],"mimeTypes":[...],
 *  "actions":[{"name":...,"label":...,"mimeTypes":[...]}],
 *  "priority":100,"settingsActivity":"com.x.Y"}
 */
fun parseCapabilities(json: String?): PluginCapabilities {
    val root = runCatching { JSONObject(json ?: "{}") }.getOrNull() ?: JSONObject()
    fun stringArray(key: String): List<String> {
        val array = root.optJSONArray(key) ?: JSONArray()
        return (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotEmpty() } }
    }
    val actionsArray = root.optJSONArray(PluginContract.CAP_KEY_ACTIONS) ?: JSONArray()
    val actions = (0 until actionsArray.length()).mapNotNull { i ->
        val a = actionsArray.optJSONObject(i) ?: return@mapNotNull null
        val name = a.optString("name")
        if (name.isEmpty()) return@mapNotNull null
        val mimeArray = a.optJSONArray("mimeTypes") ?: JSONArray()
        PluginAction(
            name = name,
            label = a.optString("label").takeIf { it.isNotEmpty() } ?: name,
            mimeTypes = (0 until mimeArray.length()).mapNotNull { mimeArray.optString(it).takeIf { s -> s.isNotEmpty() } }
        )
    }
    return PluginCapabilities(
        name = root.optString(PluginContract.CAP_KEY_NAME),
        version = root.optString(PluginContract.CAP_KEY_VERSION),
        capabilities = stringArray(PluginContract.CAP_KEY_CAPABILITIES).toSet(),
        mimeTypes = stringArray(PluginContract.CAP_KEY_MIME_TYPES),
        actions = actions,
        priority = root.optInt(PluginContract.CAP_KEY_PRIORITY, 0),
        settingsActivity = root.optString(PluginContract.CAP_KEY_SETTINGS).takeIf { it.isNotEmpty() }
    )
}
