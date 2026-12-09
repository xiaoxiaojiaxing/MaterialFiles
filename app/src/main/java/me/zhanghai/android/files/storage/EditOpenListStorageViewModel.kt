/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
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
    data class FormState(
        val driverInfo: DriverInfo? = null,
        /** Values for common fields (mount_path, order, remark, ...). */
        val common: Map<String, String> = emptyMap(),
        /** Values for driver-specific fields. */
        val additional: Map<String, String> = emptyMap(),
        /** Raw additional map preserved from the existing record. */
        val rawAdditional: Map<String, String> = emptyMap(),
        /** Full raw record for edits, used as the base of the update body. */
        val rawRecord: JSONObject? = null
    )

    private val _formState = MutableStateFlow(FormState())
    val formState = _formState.asStateFlow()

    private val _loadState = MutableStateFlow<ActionState<String, DriverInfo>>(ActionState.Ready())
    val loadState = _loadState.asStateFlow()

    private val _saveState =
        MutableStateFlow<ActionState<SaveArgs, SavedResult>>(ActionState.Ready())
    val saveState = _saveState.asStateFlow()

    data class SaveArgs(
        val customName: String?,
        val driver: String,
        val common: Map<String, String>,
        val additional: Map<String, String>
    )

    /** Outcome of a save, including driver-generated fields (if any). */
    data class SavedResult(
        val storage: OpenListStorage,
        /** The record as saved by the core, after the driver's Init ran. */
        val record: JSONObject,
        /** True when the driver changed the addition (auto-generated fields). */
        val additionChanged: Boolean,
        /** The core status ("work" or an error message). */
        val status: String
    )

    fun load(driver: String, existing: OpenListStorage?) {
        check(_loadState.value.isReady)
        _loadState.value = ActionState.Running(driver)
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { OpenListApi.driverInfo(driver) }
                val existingSettings = existing?.settings?.takeIf { it.isNotEmpty() }
                    ?.let { runCatching { JSONObject(it) }.getOrNull() }
                val common = mutableMapOf<String, String>()
                for (item in info.common) {
                    val value = existingSettings?.optString(item.name)?.takeIf { it.isNotEmpty() }
                        ?: item.default
                    common[item.name] = value
                }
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
                val additional = mutableMapOf<String, String>()
                for (item in info.additional) {
                    val value = rawAdditional[item.name]?.takeIf { it.isNotEmpty() }
                        ?: item.default
                    additional[item.name] = value
                }
                _formState.value = FormState(info, common, additional, rawAdditional, existingSettings)
                _loadState.value = ActionState.Success(driver, info)
            } catch (e: Exception) {
                _loadState.value = ActionState.Error(driver, e)
            }
        }
    }

    /**
     * Saves the storage: upserts the record in the embedded OpenList core and
     * persists an [OpenListStorage] in the MaterialFiles storage list.
     */
    fun save(args: SaveArgs) {
        check(_saveState.value.isReady)
        _saveState.value = ActionState.Running(args)
        viewModelScope.launch {
            try {
                val state = _formState.value
                val body = (state.rawRecord?.let { JSONObject(it.toString()) } ?: JSONObject())
                body.put("driver", args.driver)
                for ((key, value) in args.common) {
                    body.put(key, typedValue(key, value, state))
                }
                val addition = JSONObject()
                for ((key, value) in state.rawAdditional) {
                    addition.put(key, value)
                }
                for ((key, value) in args.additional) {
                    addition.put(key, typedValue(key, value, state))
                }
                body.put("addition", addition.toString())

                val mountPath = args.common["mount_path"]?.trim()?.trimStart('/') ?: ""
                if (mountPath.isEmpty()) {
                    throw IllegalArgumentException("mount_path is required")
                }

                val submittedAddition = addition.toString()
                val record = withContext(Dispatchers.IO) {
                    OpenListApi.upsertStorage(body)
                }

                val savedAddition = record.optString("addition", submittedAddition)
                val coreId = record.optInt("id", 0)
                body.put("id", coreId)

                val storage = OpenListStorage(
                    findExistingId(mountPath) ?: Random.nextLong(),
                    args.customName?.takeIf { it.isNotEmpty() },
                    args.driver,
                    mountPath,
                    savedAddition,
                    record.toString(),
                    record.optBoolean("disabled", false)
                )
                Storages.addOrReplace(storage)
                // Refresh the form state with the driver-generated values.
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
                _saveState.value = ActionState.Error(args, e)
            }
        }
    }

    /** Resets the save state so a failed save can be retried. */
    fun finishSave() {
        if (_saveState.value.isFinished) {
            _saveState.value = ActionState.Ready()
        }
    }

    /**
     * Updates the form state from the record returned by the core, so that
     * driver-generated fields (verification_id, access_token, ...) show up.
     */
    fun applySavedRecord(record: JSONObject) {
        val state = _formState.value
        val info = state.driverInfo ?: return
        val common = mutableMapOf<String, String>()
        for (item in info.common) {
            val value = record.opt(item.name)?.toString() ?: item.default
            common[item.name] = value
        }
        val savedAddition = runCatching { JSONObject(record.optString("addition", "{}")) }
            .getOrNull() ?: JSONObject()
        val rawAdditional = mutableMapOf<String, String>()
        val keys = savedAddition.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            rawAdditional[key] = savedAddition.opt(key)?.toString() ?: ""
        }
        val additional = mutableMapOf<String, String>()
        for (item in info.additional) {
            additional[item.name] = rawAdditional[item.name]?.takeIf { it.isNotEmpty() }
                ?: item.default
        }
        _formState.value = FormState(info, common, additional, rawAdditional, record)
    }

    /** Removes the storage from the embedded core and from the storage list. */
    fun remove(storage: OpenListStorage) {
        val coreId = runCatching {
            storage.settings.takeIf { it.isNotEmpty() }?.let { JSONObject(it) }?.optInt("id", 0)
        }.getOrNull()?.takeIf { it > 0 }
        Storages.remove(storage)
        if (coreId != null) {
            viewModelScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { OpenListApi.deleteStorage(coreId) }
                }
            }
        }
    }

    private fun findExistingId(mountPath: String): Long? =
        Settings.STORAGES.valueCompat
            .filterIsInstance<OpenListStorage>()
            .find { it.mountPath == mountPath }
            ?.id

    /** Coerces a string form value to the JSON type expected by OpenList. */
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
