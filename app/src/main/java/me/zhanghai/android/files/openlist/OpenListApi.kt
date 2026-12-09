/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * OpenListApi.kt —— 内嵌 OpenList 核心的门面层（Facade）
 *
 * 【逻辑脉络】
 * 本文件是 Kotlin 侧访问 OpenList 核心能力的唯一入口。所有调用都经由
 * gomobile 生成的 openlistlib.Openlistlib 绑定类直接进入 Go 运行时，
 * 不再绕行 HTTP 管理 API（v1.0.2 起的架构精简）。
 *
 * 调用链：UI/ViewModel → OpenListApi → Openlistlib(JNI) → Go openlistlib 包
 *        → internal/op（驱动逻辑层）→ SQLite（记录持久化）
 *
 * 约定：
 * 1. 每个方法先调 OpenListRuntime.ensureStarted() 保证核心在运行，
 *    惰性初始化对调用方透明。
 * 2. 数据交换一律用 JSON 字符串（gomobile 只能传字符串/基本类型），
 *    因此这里做 JSONObject/JSONArray 的封装与解包。
 * 3. 驱动名称清单做内存缓存（87 个驱动的注册表在进程生命周期内不变）；
 *    元数据（driverInfo）不缓存，因用户可能切换驱动配置。
 */

package me.zhanghai.android.files.openlist

import openlistlib.Openlistlib
import org.json.JSONArray
import org.json.JSONObject

/**
 * 内嵌 OpenList 逻辑层的客户端。
 *
 * 职责边界：存储记录 CRUD 与驱动元数据走绑定调用（本文件）；
 * 文件内容的读写走核心回环 WebDAV（见 OpenListStorage.path 与 provider/webdav）。
 */
object OpenListApi {
    /**
     * 驱动名缓存。@Volatile 保证多线程可见性；缓存命中时跳过 JNI 调用。
     * 存的是"展示名"（如 "115 Cloud"），也是 driverInfo/upsert 的 key。
     */
    @Volatile
    private var cachedDriverNames: List<String>? = null

    /**
     * 获取全部可用驱动名（已排序）。
     *
     * 流程：缓存命中且不强制刷新 → 直接返回；
     * 否则确保核心已启动 → 读 driverNamesJson（Go 侧遍历 drivers.GetDrivers()）
     * → JSONArray 解包为 List<String> → 排序（中文 UI 下仍按英文名排序保证稳定）
     * → 写缓存并返回。
     *
     * @param refresh true 时强制重新读取（一般只在驱动异常时需要）
     */
    fun driverNames(refresh: Boolean = false): List<String> {
        // 1. 缓存命中：非刷新请求直接复用，省一次 JNI + Go 调用
        cachedDriverNames?.takeIf { !refresh }?.let { return it }
        // 2. 核心可能尚未启动（如应用冷启动直接进入添加页），先确保可用
        OpenListRuntime.ensureStarted()
        // 3. Go 侧返回 JSON 字符串数组，如 ["115 Cloud","123",...]
        val array = JSONArray(Openlistlib.driverNamesJson())
        // 4. 逐元素解包并排序；map 保持与 JSON 顺序一致，sorted 让 UI 列表稳定
        val names = (0 until array.length()).map { array.getString(it) }.sorted()
        // 5. 回填缓存，后续调用免 JNI
        cachedDriverNames = names
        return names
    }

    /**
     * 读取单个驱动的表单元数据（配置项定义）。
     *
     * 流程：确保核心启动 → Go 侧根据驱动名找到 driver.Driver 接口实现
     * → 反射/结构读取其 Config() 返回的 Item 列表 → 序列化为 JSON
     * → 本地解析为 DriverInfo（common 通用字段 + additional 驱动专属字段）。
     *
     * 不缓存：元数据体积小且随驱动版本变化，每次读取可保证与核心一致。
     */
    fun driverInfo(driver: String): DriverInfo {
        OpenListRuntime.ensureStarted()
        // Go 侧输出形如 {"common":[...],"additional":[...],"config":{...}}
        val json = JSONObject(Openlistlib.driverInfoJson(driver))
        return DriverInfo.fromJson(driver, json)
    }

    /**
     * 新建或更新一条存储记录（upsert 语义）。
     *
     * 【关键机制：保存后自动生成字段的回传】
     * OpenList 的 op.CreateStorage/UpdateStorage 在驱动 Init() 之后会调用
     * MustSaveDriverStorage 把驱动改写过的 Addition 持久化——例如
     * 发送短信后写入 verification_id、登录成功后写入 access_token。
     * 因此本方法返回的是"驱动 Init 之后"的完整记录 JSON，
     * 而不是调用方提交的原始内容。表单据此原地刷新（见 ViewModel.applySavedRecord）。
     *
     * 初始化失败不作为异常抛出（与上游 API 行为一致），而是体现在
     * 返回记录的 status 字段（"work" 表示正常，否则为错误描述）。
     *
     * @param body 存储记录 JSON：driver、mount_path、addition(JSON 字符串)、order 等
     * @return 驱动处理后的完整记录（含 id、status、更新过的 addition）
     */
    fun upsertStorage(body: JSONObject): JSONObject {
        OpenListRuntime.ensureStarted()
        // JSON → 字符串过 JNI → Go json.Unmarshal 到 model.Storage → op.* → 回读记录
        return JSONObject(Openlistlib.upsertStorage(body.toString()))
    }

    /**
     * 按核心记录 id 删除存储。id 来自 upsert 返回记录的 id 字段。
     * Kotlin 侧 Int → Go int64，避免 gomobile 有符号转换问题。
     */
    fun deleteStorage(id: Int) {
        OpenListRuntime.ensureStarted()
        Openlistlib.deleteStorage(id.toLong())
    }

    /**
     * 用应用侧权威列表对核心存储表做全量对账（reconcile）。
     *
     * 语义：bodies 中的每条记录 upsert 进核心；核心里存在但列表里没有的
     * 记录被删除。应用启动时调用（AppInitializers），保证核心与
     * Settings.STORAGES 的一致——用户在应用里删除/改名的存储不会在核心里残留。
     *
     * @param bodies 每条存储记录的 JSON 字符串（与 upsert 的 body 同构）
     * @return 对账后的记录数组（含核心分配的 id）
     */
    fun syncStorages(bodies: List<String>): List<JSONObject> {
        // 空列表无需对账（也不应把核心清空——本地测试存储可能独立存在）
        if (bodies.isEmpty()) return emptyList()
        OpenListRuntime.ensureStarted()
        // 组装 JSON 数组字符串过 JNI；Go 侧逐条 Upsert 后清理孤儿记录
        val result = JSONArray(Openlistlib.syncStorages(JSONArray(bodies).toString()))
        return (0 until result.length()).map { result.getJSONObject(it) }
    }
}
