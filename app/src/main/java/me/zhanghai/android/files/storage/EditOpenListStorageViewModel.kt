/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * EditOpenListStorageViewModel.kt —— OpenList 存储编辑表单的状态机
 *
 * 【逻辑脉络】
 * 本 VM 管理"添加/编辑一个云盘存储"的三段式流程：
 *
 *   load(driver)   → 拉驱动元数据 + 回填已有配置 → FormState
 *   save(args)     → 组装记录 JSON → 核心 upsert（驱动 Init 自动补全字段）
 *                  → 用返回记录构建 OpenListStorage 入库 → 刷新 FormState
 *                  → 发出 SavedResult（含"字段是否被驱动改写"标志）
 *   remove(storage)→ 应用侧删除 + 异步清掉核心记录
 *
 * 【关键机制：保存后自动生成字段】
 * OpenList 驱动的 Init() 会改写 Addition——如：
 *   - 光鸭云盘：填手机号保存 → 发短信 → 写入 verification_id
 *   - OAuth 网盘：授权码保存 → 换取并写入 access_token/refresh_token
 *   - 本地驱动：normalize 挂载路径、补 order
 * 核心在 Init 后用 MustSaveDriverStorage 持久化这些字段。
 * 因此 upsert 的返回记录 ≠ 提交内容；applySavedRecord 把差异回填表单，
 * 使多步登录（填手机号→保存→填短信码→保存→出令牌）得以连续进行。
 *
 * 状态容器：三个 MutableStateFlow（formState/loadState/saveState），
 * UI 侧 collect 驱动渲染；ActionState 是项目通用的 Ready/Running/Success/Error 密封类。
 */

package me.zhanghai.android.files.storage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.openlist.DriverInfo
import me.zhanghai.android.files.openlist.OpenListApi
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.isFinished
import me.zhanghai.android.files.util.isReady
import me.zhanghai.android.files.util.valueCompat
import org.json.JSONObject
import kotlin.random.Random

class EditOpenListStorageViewModel : ViewModel() {
    /**
     * 表单的完整快照。
     *
     * @property driverInfo  驱动元数据（字段定义）；null 表示尚未加载
     * @property common      通用字段当前值（mount_path/order/remark/web_proxy/...）
     * @property additional  驱动专属字段当前值（表单上可见的那些）
     * @property rawAdditional addition 的"全量"键值（含表单上没渲染的隐藏字段，
     *                        如驱动内部状态；保存时必须原样带回，否则丢数据）
     * @property rawRecord    编辑时的完整原始记录；作为更新 body 的基线
     *                        （保留 id/created_at 等不渲染字段）
     */
    data class FormState(
        val driverInfo: DriverInfo? = null,
        /** 通用字段（mount_path、order、remark、...）的当前值。 */
        val common: Map<String, String> = emptyMap(),
        /** 驱动专属字段的当前值。 */
        val additional: Map<String, String> = emptyMap(),
        /** 保留的 addition 全量映射（含未渲染的隐藏字段）。 */
        val rawAdditional: Map<String, String> = emptyMap(),
        /** 编辑时的完整原始记录，作为更新 body 的基线。 */
        val rawRecord: JSONObject? = null
    )

    private val _formState = MutableStateFlow(FormState())
    val formState = _formState.asStateFlow()

    /** load() 的状态：驱动名 → DriverInfo。 */
    private val _loadState = MutableStateFlow<ActionState<String, DriverInfo>>(ActionState.Ready())
    val loadState = _loadState.asStateFlow()

    /** save() 的状态：SaveArgs → SavedResult（含驱动生成字段信息）。 */
    private val _saveState =
        MutableStateFlow<ActionState<SaveArgs, SavedResult>>(ActionState.Ready())
    val saveState = _saveState.asStateFlow()

    /**
     * 一次保存的输入（全部来自表单收集）。
     * @property customName 用户起的名字（null/空 → 用默认名）
     * @property driver     驱动注册名（决定核心用哪个驱动 Init）
     * @property common     通用字段值（已从控件取回的字符串）
     * @property additional 驱动专属字段值
     * @property existingStorageId 编辑场景下原存储的 id——即使挂载路径改变也必须复用，
     *                            否则 addOrReplace 按 id 匹配不到会追加出重复条目
     */
    data class SaveArgs(
        val customName: String?,
        val driver: String,
        val common: Map<String, String>,
        val additional: Map<String, String>,
        val existingStorageId: Long? = null
    )

    /**
     * 保存结果。
     * @property storage        应用侧实体（已入 Storages 列表）
     * @property record         核心返回的完整记录（驱动 Init 之后）
     * @property additionChanged 驱动是否改写了 addition（=有自动生成字段需要刷新）
     * @property status         核心状态："work" 正常；否则是初始化错误描述
     */
    data class SavedResult(
        val storage: OpenListStorage,
        /** 核心保存后的记录（驱动 Init 运行之后）。 */
        val record: JSONObject,
        /** 驱动是否改写了 addition（自动生成字段）。 */
        val additionChanged: Boolean,
        /** 核心状态（"work" 或错误信息）。 */
        val status: String
    )

    /**
     * 加载表单数据。
     *
     * 流程：
     *  1. 串行保护（check isReady，重复加载抛异常——UI 只该调一次）
     *  2. IO 线程拉 driverInfo（JNI + Go 反射驱动结构，不能在主线程）
     *  3. 编辑场景：解析 existing.settings / existing.addition 回填
     *     - common 字段逐项取已有值，缺失回退驱动默认值
     *     - additional 先存"全量" rawAdditional（保隐藏字段），再按字段定义填表单值
     *  4. 全新场景：全部字段用驱动默认值
     *  5. 写 FormState + Success
     *
     * @param driver   驱动注册名
     * @param existing 已有存储（编辑时非 null；新增时 null）
     */
    fun load(driver: String, existing: OpenListStorage?) {
        check(_loadState.value.isReady)
        _loadState.value = ActionState.Running(driver)
        viewModelScope.launch {
            try {
                // 驱动元数据必须走 IO（内部触达 Go 运行时）
                val info = withContext(Dispatchers.IO) { OpenListApi.driverInfo(driver) }
                // —— 编辑场景：从已存 settings 回填 common ——
                val existingSettings = existing?.settings?.takeIf { it.isNotEmpty() }
                    ?.let { runCatching { JSONObject(it) }.getOrNull() }
                val common = mutableMapOf<String, String>()
                for (item in info.common) {
                    // 已有值优先（非空）；否则驱动默认值。空串视为"未填"
                    val value = existingSettings?.optString(item.name)?.takeIf { it.isNotEmpty() }
                        ?: item.default
                    common[item.name] = value
                }
                // —— 保留 addition 全量（含表单没渲染的隐藏字段）——
                val rawAdditional = mutableMapOf<String, String>()
                val existingAddition = existing?.addition?.takeIf { it.isNotEmpty() }
                    ?.let { runCatching { JSONObject(it) }.getOrNull() }
                if (existingAddition != null) {
                    val keys = existingAddition.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        rawAdditional[key] = existingAddition.opt(key)?.toString() ?: ""
                    }
                }
                // —— 表单可见的 additional 字段：已有值优先，否则默认值 ——
                val additional = mutableMapOf<String, String>()
                for (item in info.additional) {
                    val value = rawAdditional[item.name]?.takeIf { it.isNotEmpty() }
                        ?: item.default
                    additional[item.name] = value
                }
                _formState.value = FormState(info, common, additional, rawAdditional, existingSettings)
                _loadState.value = ActionState.Success(driver, info)
            } catch (e: Exception) {
                // 加载失败（驱动不存在、核心未启动等）→ Error，UI 显示重试
                _loadState.value = ActionState.Error(driver, e)
            }
        }
    }

    /**
     * 保存存储：在内嵌核心 upsert 记录，并把 [OpenListStorage] 持久化到
     * MaterialFiles 存储列表。
     *
     * 流程（每步的意图）：
     *  1. 以 rawRecord 为基线构造 body（保留 id/created 等未渲染字段）
     *  2. 写入 driver + 全部 common/addition 值（typedValue 恢复 JSON 类型）
     *  3. mount_path 规范化（去首尾斜杠）+ 必填校验
     *  4. 调核心 upsert（驱动 Init 可能网络 I/O，放 IO 协程）
     *  5. 用"返回记录"（含驱动生成字段）构建 OpenListStorage 并入库
     *  6. applySavedRecord 把生成字段回填表单
     *  7. 发 Success：additionChanged = 提交的 addition 与保存后的是否不同
     *
     * 为何保存后表单不自动关：OpenList 是"保存即入库"语义，多步登录
     * 需要连续保存；UI 在无变化且 status=work 时才自动关闭。
     */
    fun save(args: SaveArgs) {
        check(_saveState.value.isReady)
        _saveState.value = ActionState.Running(args)
        viewModelScope.launch {
            try {
                val state = _formState.value
                // 深拷贝 rawRecord：不能污染 FormState 里的原对象（applySavedRecord 会替换它）
                val body = (state.rawRecord?.let { JSONObject(it.toString()) } ?: JSONObject())
                body.put("driver", args.driver)
                // common 字段：typedValue 把字符串恢复成 number/bool（核心 JSON 解码需要）
                for ((key, value) in args.common) {
                    body.put(key, typedValue(key, value, state))
                }
                // addition 先拷 raw（保隐藏字段），再覆盖表单值（用户编辑优先）
                val addition = JSONObject()
                for ((key, value) in state.rawAdditional) {
                    addition.put(key, value)
                }
                for ((key, value) in args.additional) {
                    addition.put(key, typedValue(key, value, state))
                }
                // OpenList 的 Storage.addition 是 JSON 字符串字段（非嵌套对象）
                body.put("addition", addition.toString())

                // mount_path：去首尾斜杠规范化；空值是硬错误（核心约束全局唯一路径）
                val mountPath = args.common["mount_path"]?.trim()?.trimStart('/') ?: ""
                if (mountPath.isEmpty()) {
                    throw IllegalArgumentException("mount_path is required")
                }

                // 记住提交时的 addition，保存后对比检测驱动是否改写
                val submittedAddition = addition.toString()
                // 核心 upsert：驱动 Init（可能发短信/登录/换令牌）在这里面跑
                val record = withContext(Dispatchers.IO) {
                    OpenListApi.upsertStorage(body)
                }

                // 驱动生成字段以核心回读为准；id 为后续删除/同步的凭据
                val savedAddition = record.optString("addition", submittedAddition)
                val coreId = record.optInt("id", 0)
                body.put("id", coreId)

                // 构建应用侧实体。id 复用优先级：编辑场景的原 id（挂载路径变化时
                // 必须用它，否则按新路径查不到会生成新 id → addOrReplace 追加出重复条目）
                // → 按挂载路径查找 → 全新随机 id。
                val storage = OpenListStorage(
                    args.existingStorageId ?: findExistingId(mountPath) ?: Random.nextLong(),
                    args.customName?.takeIf { it.isNotEmpty() },
                    args.driver,
                    mountPath,
                    savedAddition,
                    record.toString(),
                    record.optBoolean("disabled", false)
                )
                Storages.addOrReplace(storage)
                // 把驱动生成的字段（verification_id/access_token/...）刷回表单
                applySavedRecord(record)
                _saveState.value = ActionState.Success(
                    args,
                    SavedResult(
                        storage,
                        record,
                        savedAddition != submittedAddition,
                        record.optString("status", "")
                    )
                )
            } catch (e: Exception) {
                // 任何一步失败（含必填校验）→ Error，UI 提示并允许重试
                _saveState.value = ActionState.Error(args, e)
            }
        }
    }

    /** 重置保存状态以便重试（Success/Error 后必须调用才能再次 save）。 */
    fun finishSave() {
        if (_saveState.value.isFinished) {
            _saveState.value = ActionState.Ready()
        }
    }

    /**
     * 用核心返回的记录更新表单状态，让驱动自动生成的字段
     * （verification_id、access_token、规范化挂载路径等）显示出来。
     *
     * 与 load 的回填逻辑同构，但数据源是"刚保存的记录"而不是旧存储。
     */
    fun applySavedRecord(record: JSONObject) {
        val state = _formState.value
        val info = state.driverInfo ?: return
        // common：从记录顶层取（mount_path/order 已被核心规范化）
        val common = mutableMapOf<String, String>()
        for (item in info.common) {
            val value = record.opt(item.name)?.toString() ?: item.default
            common[item.name] = value
        }
        // addition 字符串 → 全量 map（驱动生成的字段在这里出现）
        val savedAddition = runCatching { JSONObject(record.optString("addition", "{}")) }
            .getOrNull() ?: JSONObject()
        val rawAdditional = mutableMapOf<String, String>()
        val keys = savedAddition.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            rawAdditional[key] = savedAddition.opt(key)?.toString() ?: ""
        }
        // 表单可见字段按定义取值；未出现的回退默认值
        val additional = mutableMapOf<String, String>()
        for (item in info.additional) {
            additional[item.name] = rawAdditional[item.name]?.takeIf { it.isNotEmpty() }
                ?: item.default
        }
        _formState.value = FormState(info, common, additional, rawAdditional, record)
    }

    /**
     * 删除存储：先删应用侧（立即生效），再异步清理核心记录。
     * 顺序有意为之：核心删除失败不应阻止用户从列表移除（核心记录可由
     * 启动时的 syncStorages 对账清掉）。
     */
    fun remove(storage: OpenListStorage) {
        // coreId 存在 settings JSON 里；无 id（旧数据/异常）时只删应用侧
        val coreId = runCatching {
            storage.settings.takeIf { it.isNotEmpty() }?.let { JSONObject(it) }?.optInt("id", 0)
        }.getOrNull()?.takeIf { it > 0 }
        Storages.remove(storage)
        if (coreId != null) {
            // 核心删除放协程 + runCatching：失败不打扰用户（对账兜底）
            viewModelScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { OpenListApi.deleteStorage(coreId) }
                }
            }
        }
    }

    /**
     * 按挂载路径找已有应用侧 id（编辑时复用，避免随机 id 导致条目重复）。
     * 只在 OpenListStorage 子集中找——mountPath 是 OpenList 概念。
     */
    private fun findExistingId(mountPath: String): Long? =
        Settings.STORAGES.valueCompat
            .filterIsInstance<OpenListStorage>()
            .find { it.mountPath == mountPath }
            ?.id

    /**
     * 把表单字符串值恢复成 OpenList 期望的 JSON 类型。
     *
     * 为何必要：表单控件产出的都是字符串，而核心的 model.Storage 解码
     * 期望 number/bool 真类型（如 order 是 int、web_proxy 是 bool）。
     * 类型从字段定义（driverInfo）查；查不到按字符串原样传（最安全的回退）。
     * 解析失败回退 0/false 而不是抛异常——坏输入交给核心校验报错更友好。
     */
    private fun typedValue(name: String, value: String, state: FormState): Any {
        val type = (state.driverInfo?.additional?.find { it.name == name }
            ?: state.driverInfo?.common?.find { it.name == name })?.type
            ?: return value
        return when (type) {
            "number" -> value.toLongOrNull() ?: 0L
            "float" -> value.toDoubleOrNull() ?: 0.0
            "bool" -> value.equals("true", ignoreCase = true) || value == "1"
            else -> value
        }
    }
}
