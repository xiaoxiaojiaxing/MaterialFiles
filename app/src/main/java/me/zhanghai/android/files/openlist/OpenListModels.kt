/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * OpenListModels.kt —— 驱动元数据与存储记录的数据模型
 *
 * 【逻辑脉络】
 * OpenList 核心用 Go 结构体描述"驱动能配置什么"（driver.Info/Item）。
 * 跨过 gomobile 边界后只剩 JSON 字符串，本文件负责：
 *   JSON 字符串 → 类型安全的 Kotlin data class
 * 供动态表单构建器（EditOpenListStorageFragment）与列表 UI 消费。
 *
 * 三层模型：
 *   DriverItem   —— 一个表单字段（名称/类型/默认值/选项/必填/帮助）
 *   DriverInfo   —— 一个驱动的完整表单描述（common 通用 + additional 专属）
 *   OpenListStorageInfo —— 一条存储记录的只读视图（列表/状态展示用）
 *
 * 解析约定：一律用 optXxx 容错读取（字段缺失时用默认值），
 * 保证向前兼容——核心新增字段不会让老版本解析崩溃。
 */

package me.zhanghai.android.files.openlist

import org.json.JSONArray
import org.json.JSONObject

/**
 * 驱动表单中的一个字段定义（镜像 OpenList 的 driver.Item）。
 *
 * @property name  字段键名，如 "mount_path"、"refresh_token"；
 *                 同时是 I18n 映射（OpenListI18n.fieldLabel）与保存 JSON 的 key
 * @property type  控件类型：text / password / number / float / bool / select
 *                 （决定动态表单生成哪种输入控件）
 * @property default 默认值文本；表单初始化时填充（编辑时优先取已有值）
 * @property options select 类型的候选项，逗号分隔字符串（OpenList 原始格式）
 * @property required 是否必填（UI 显示红色星号 + 保存前内联校验）
 * @property help  帮助文本（显示在输入框下方 helperText，I18n 后可为中文）
 */
data class DriverItem(
    val name: String,
    val type: String,
    val default: String,
    val options: String,
    val required: Boolean,
    val help: String
) {
    /**
     * 把逗号分隔的 options 展开为列表。
     * trim 去掉格式空格、filter 丢弃空段（应对 "a,,b" 或结尾逗号）。
     */
    val optionList: List<String>
        get() = options.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        /**
         * 从核心返回的单字段 JSON 解析。
         * type 缺失时按 "text" 处理（最常见的输入框），required 缺失视为非必填。
         */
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

/**
 * 一个驱动的完整表单描述（镜像 OpenList 的 driver.Info）。
 *
 * @property name  驱动注册名（与 OpenListApi.driverNames 返回值同域），
 *                 如 "115 Cloud"、"S3"；保存记录的 driver 字段用它
 * @property common  所有驱动共享的字段（mount_path / order / remark /
 *                 web_proxy / down_proxy_url / webdav_policy / ...）
 * @property additional 驱动专属字段（refresh_token / bucket / access_key / ...）
 * @property onlyProxy 只允许代理下载（如 115 的 302 限制驱动）
 * @property noUpload 该驱动只读（不支持上传）
 */
data class DriverInfo(
    val name: String,
    val common: List<DriverItem>,
    val additional: List<DriverItem>,
    val onlyProxy: Boolean,
    val noUpload: Boolean
) {
    companion object {
        /**
         * 从 driverInfoJson 的输出解析。
         * 结构：{"common":[Item...],"additional":[Item...],"config":{only_proxy,no_upload}}
         * @param name 驱动名（JSON 里不含名字，由调用方传入补齐）
         */
        fun fromJson(name: String, json: JSONObject): DriverInfo {
            // config 子对象承载驱动能力开关；缺失时用空对象（全部开关为 false）
            val config = json.optJSONObject("config") ?: JSONObject()
            return DriverInfo(
                name = name,
                common = parseItems(json.optJSONArray("common")),
                additional = parseItems(json.optJSONArray("additional")),
                onlyProxy = config.optBoolean("only_proxy", false),
                noUpload = config.optBoolean("no_upload", false)
            )
        }

        /**
         * 解析字段数组。null 数组（驱动无该类字段）返回空列表；
         * 逐元素委托 DriverItem.fromJson。
         */
        private fun parseItems(array: JSONArray?): List<DriverItem> =
            (0 until (array?.length() ?: 0)).map { DriverItem.fromJson(array!!.getJSONObject(it)) }
    }
}

/**
 * 存储记录的轻量只读视图（展示层用，不参与保存流程）。
 * 与 OpenListStorage（Storage 子类、被持久化）不同：本类只是
 * 核心返回 JSON 的一次性解析结果，用于列表/状态展示。
 *
 * @property id        核心记录 id（upsert 后可得；删除时传给 deleteStorage）
 * @property mountPath 挂载路径（OpenList 内部命名空间，全局唯一）
 * @property driver    驱动注册名
 * @property remark    备注
 * @property status    初始化状态："work" 正常；否则为错误文本
 * @property disabled  是否被禁用
 * @property addition  驱动专属配置（JSON 字符串，含驱动自动生成的字段）
 */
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
        /** 从容错 JSON 解析；类型不符/缺失时回退默认值，不抛异常。 */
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
