/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * EditOpenListStorageFragment.kt —— OpenList 存储动态配置表单
 *
 * 【逻辑脉络】
 * 本页面是"添加/编辑云盘存储"的表单容器，与原版 EditWebDavServerFragment
 * 同构（setSupportActionBar + Up 箭头、浮动 Hint、内联错误），但字段是
 * 动态生成的——因为 87 个驱动各有不同配置项，字段定义来自核心元数据。
 *
 * 结构：
 *   静态区（布局自带）：名称输入 + 驱动名（只读展示）
 *   动态区 fieldsLayout：按 DriverInfo.common + additional 逐项生成控件
 *   底部按钮：删除（仅编辑）/ 取消 / 保存
 *
 * 字段渲染策略（对齐原版 Material 控件体系）：
 *   text/password/number/float → open_list_field_text.xml 模板（浮动 Hint）
 *   select  → open_list_field_select.xml（AutoCompleteTextView + ▼ 下拉）
 *   bool    → open_list_field_bool.xml（SwitchMaterial + 下方帮助文本）
 *
 * 关键交互：
 *   1. 必填项红星：hint 尾部拼接红色 " *"（主题 colorError）
 *   2. 内联校验：mount_path 为空 → 字段红框 + 错误文本 + 焦点（非仅 Toast）
 *   3. 保存成功后若驱动改写了字段（发短信出验证 ID 等）→ 表单原地刷新、
 *      不关闭，支持多步登录流程；否则保存即关闭
 *   4. ⓘ 菜单打开该驱动的官方添加教程（WebView 实时加载）
 */

package me.zhanghai.android.files.storage

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.AutoCompleteTextView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.EditOpenListStorageFragmentBinding
import me.zhanghai.android.files.databinding.OpenListFieldBoolBinding
import me.zhanghai.android.files.databinding.OpenListFieldSelectBinding
import me.zhanghai.android.files.databinding.OpenListFieldTextBinding
import me.zhanghai.android.files.openlist.DriverInfo
import me.zhanghai.android.files.openlist.DriverItem
import me.zhanghai.android.files.openlist.OpenListI18n
import me.zhanghai.android.files.openlist.openDriverGuide
import me.zhanghai.android.files.ui.UnfilteredArrayAdapter
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.fadeToVisibilityUnsafe
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.hideTextInputLayoutErrorOnTextChange
import me.zhanghai.android.files.util.isReady
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.setResult
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.viewModels

/**
 * OpenList 存储驱动的动态配置表单。字段定义来自内嵌核心的驱动元数据
 * （common 通用项 + additional 驱动专属项）。
 */
class EditOpenListStorageFragment : Fragment() {
    /** 导航参数：storage 非 null 为编辑模式；driver 非 null 为新增模式。 */
    private val args by args<Args>()

    /** 表单状态机（存活于配置变更，旋转屏幕不丢数据）。 */
    private val viewModel by viewModels { { EditOpenListStorageViewModel() } }

    private lateinit var binding: EditOpenListStorageFragmentBinding

    /**
     * 字段名 → 输入控件。保存时从这里逐项收集用户输入（fieldValue）。
     * 注意不存 TextInputLayout 的父级引用——Material 1.14 的 EditText
     * 直接父级是内部 FrameLayout，必须单独用 fieldLayouts 映射布局。
     */
    private val fieldViews = mutableMapOf<String, View>()

    /** 字段名 → 所属 TextInputLayout（内联错误展示时用；见 save() 的坑注释）。 */
    private val fieldLayouts = mutableMapOf<String, TextInputLayout>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 两个状态流的收集从 STARTED 生命周期开始，防止配置变更期的重复渲染
        lifecycleScope.launchWhenStarted {
            launch { viewModel.loadState.collect { onLoadStateChanged(it) } }
            launch { viewModel.saveState.collect { onSaveStateChanged(it) } }
        }
    }

    /** 顶部菜单：仅"添加教程"一项（ⓘ 图标，open_list_storage.xml）。 */
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)
        inflater.inflate(R.menu.open_list_storage, menu)
    }

    /** 菜单点击 → 打开当前驱动的官方教程 WebView 页。 */
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_guide -> {
            val driver = args.driver ?: args.storage?.driver
            if (!driver.isNullOrEmpty()) {
                // 标题用本地化驱动名（如"本地存储"），教程页 URL 由 OpenListDocs 映射
                openDriverGuide(requireActivity(), driver, OpenListI18n.driverName(driver))
            }
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        EditOpenListStorageFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // —— 工具栏：对齐原版 setSupportActionBar + Up 箭头模式 ——
        val activity = requireActivity() as AppCompatActivity
        activity.lifecycleScope.launchWhenCreated {
            activity.setSupportActionBar(binding.toolbar)
            // Up 箭头由框架绘制与着色，自带无障碍描述；点击回调在 AppActivity.onSupportNavigateUp
            activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
            activity.setTitle(
                if (args.storage != null) {
                    R.string.open_list_edit_storage
                } else {
                    R.string.open_list_add_storage
                }
            )
        }
        setHasOptionsMenu(true)

        // —— 静态区初始化：驱动名展示（本地化）+ 已存名称回填 ——
        binding.driverEdit.setText(
            OpenListI18n.driverName(args.driver ?: args.storage?.driver ?: "")
        )

        args.storage?.let { storage ->
            binding.nameEdit.setText(storage.customName ?: "")
            if (args.driver == null) {
                binding.driverEdit.setText(OpenListI18n.driverName(storage.driver))
            }
        }

        // —— 底部按钮：删除仅编辑模式可见 ——
        binding.removeButton.isVisible = args.storage != null
        binding.removeButton.setOnClickListener { removeStorage() }
        binding.cancelButton.setOnClickListener { finish() }
        binding.saveButton.setOnClickListener { save() }

        // —— 启动加载：缺驱动名是参数错误，直接退出 ——
        val driver = args.driver ?: args.storage?.driver
        if (driver.isNullOrEmpty()) {
            showToast(R.string.open_list_driver_missing)
            finish()
            return
        }
        // ViewModel 存活于配置变更；只加载一次。load-state 流在重建后
        // 会重放当前状态，经 onLoadStateChanged 重建表单。
        if (viewModel.formState.value.driverInfo == null) {
            viewModel.load(driver, args.storage)
        }
    }

    /**
     * 驱动元数据加载状态 → UI。
     * Running：显示进度条；Success：构建动态表单；Error：Toast 后关闭。
     */
    private fun onLoadStateChanged(state: ActionState<String, DriverInfo>) {
        when (state) {
            is ActionState.Ready -> Unit
            is ActionState.Running -> {
                binding.progress.fadeToVisibilityUnsafe(true)
            }
            is ActionState.Success -> {
                binding.progress.fadeToVisibilityUnsafe(false)
                buildForm(state.result)
            }
            is ActionState.Error -> {
                binding.progress.fadeToVisibilityUnsafe(false)
                showToast(
                    getString(R.string.open_list_driver_load_failed, state.throwable.message)
                )
                finish()
            }
        }
    }

    /**
     * 保存状态 → UI。
     *
     * Success 分两条路径：
     *  A. 驱动改写了字段 或 init 状态非 work（多步登录/部分失败场景）
     *     → 刷新表单值、Toast 状态、保持打开继续下一步；
     *     同时 setResult(OK) 让驱动选择页知道"已有保存动作"。
     *  B. 无字段变化且状态正常（一步保存完成）
     *     → setResult(OK) + 关闭页面（选择页随之关闭，流程结束）。
     */
    private fun onSaveStateChanged(
        state: ActionState<EditOpenListStorageViewModel.SaveArgs, EditOpenListStorageViewModel.SavedResult>
    ) {
        when (state) {
            is ActionState.Ready -> Unit
            is ActionState.Running -> {
                // 保存期间禁用按钮防重复提交（重复提交会并发 upsert 同一记录）
                binding.saveButton.isEnabled = false
                binding.progress.fadeToVisibilityUnsafe(true)
            }
            is ActionState.Success -> {
                binding.progress.fadeToVisibilityUnsafe(false)
                binding.saveButton.isEnabled = true
                val result = state.result
                if (result.additionChanged || result.status.isNotEmpty() && result.status != "work") {
                    // 驱动生成或更新了字段（如发短信后的 verification_id、登录后的
                    // access_token）：原地刷新表单并保持打开，让多步流程可以继续——
                    // 与上游 OpenList Web UI 的行为一致。
                    refreshFieldValues()
                    val message = if (result.status.isNotEmpty() && result.status != "work") {
                        // init 失败：提示状态但不丢弃已保存的记录（与上游 API 行为一致）
                        getString(R.string.open_list_saved_status, result.status)
                    } else {
                        getString(R.string.open_list_saved_updated)
                    }
                    showToast(message)
                    viewModel.finishSave()
                    requireActivity().setResult(Activity.RESULT_OK)
                } else {
                    // 干净保存：返回结果并关闭（ActivityResult 链会关掉驱动选择页）
                    requireActivity().apply {
                        setResult(Activity.RESULT_OK)
                        finish()
                    }
                }
            }
            is ActionState.Error -> {
                binding.progress.fadeToVisibilityUnsafe(false)
                binding.saveButton.isEnabled = true
                showToast(
                    getString(R.string.open_list_save_failed, state.throwable.message)
                )
                // 重置状态机允许重试（Error 是终态，不重置无法再次 save）
                viewModel.finishSave()
            }
        }
    }

    /**
     * 把当前表单状态（含驱动生成的值）推送到控件。
     * select 控件特殊处理：值是英文原值（如 "302_redirect"），显示需映射回
     * 中文标签（"302 重定向"）——labelToValue 反查。
     */
    private fun refreshFieldValues() {
        val state = viewModel.formState.value
        val info = state.driverInfo ?: return
        for (item in info.common + info.additional) {
            val view = fieldViews[item.name] ?: continue
            val value = state.common[item.name] ?: state.additional[item.name] ?: continue
            when (view) {
                // 布尔："true"/"1" 置开，其余置关
                is com.google.android.material.switchmaterial.SwitchMaterial ->
                    view.isChecked = value.equals("true", true) || value == "1"
                // 文本类：直接 set（保持光标不强求，生成字段多为只读性质）
                is TextInputEditText -> view.setText(value)
                // 下拉：英文原值 → 中文标签；setText(text,false) 不触发过滤
                is AutoCompleteTextView -> {
                    @Suppress("UNCHECKED_CAST")
                    val labelToValue = view.tag as? Map<String, String>
                    val label = labelToValue?.entries?.firstOrNull { it.value == value }?.key
                        ?: value
                    view.setText(label, false)
                }
            }
        }
    }

    /**
     * 依据驱动元数据构建动态表单（名称/驱动两行之下的全部字段）。
     *
     * 流程：清空旧控件映射 → 移除 fieldsLayout 中前两个静态子视图之外的
     * 全部动态视图（重建场景）→ 逐字段按 type 分派构造器。
     */
    private fun buildForm(info: DriverInfo) {
        val state = viewModel.formState.value
        fieldViews.clear()
        fieldLayouts.clear()
        // 移除先前生成的字段（名称与驱动行固定在最上，保留前 2 个子视图）
        while (binding.fieldsLayout.childCount > 2) {
            binding.fieldsLayout.removeViewAt(binding.fieldsLayout.childCount - 1)
        }

        val items = info.common + info.additional
        for (item in items) {
            // 取值优先级：common 表单值 → additional 表单值 → 构造器内用默认值
            val value = state.common[item.name] ?: state.additional[item.name]
            when (item.type) {
                "bool" -> buildBoolField(item, value)
                "select" -> buildSelectField(item, value)
                "number" -> buildTextField(item, value, InputType.TYPE_CLASS_NUMBER)
                "float" -> buildTextField(
                    item, value,
                    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                )
                // text 允许多行（公钥/证书类字段很长）；password 等其他走单行
                else -> buildTextField(
                    item, value,
                    if (item.type == "text") {
                        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    } else {
                        InputType.TYPE_CLASS_TEXT
                    }
                )
            }
        }
    }

    /**
     * 构造浮动 Hint：必填字段在标签尾部拼接红色星号。
     * 颜色用主题 colorError（appcompat 属性，非硬编码红）以适配深浅主题。
     */
    private fun buildHint(item: DriverItem): CharSequence {
        val label = OpenListI18n.fieldLabel(item.name)
        if (!item.required) {
            return label
        }
        val asterisk = " *"
        return android.text.SpannableString(label + asterisk).apply {
            setSpan(
                android.text.style.ForegroundColorSpan(
                    requireContext().getColorByAttr(androidx.appcompat.R.attr.colorError)
                ),
                label.length, label.length + asterisk.length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    /**
     * 开关行下方的帮助文本（caption 样式）。
     * text/select 字段的帮助走 TextInputLayout.helperText（组件原生位置），
     * 开关没有 helperText 通道，故单独渲染一个 TextView。
     */
    private fun buildHelpText(item: DriverItem): TextView? {
        if (item.help.isEmpty()) return null
        return TextView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            text = OpenListI18n.fieldHelp(item.help)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_MaterialComponents_Caption)
            setTextColor(context.getColorByAttr(android.R.attr.textColorSecondary))
        }
    }

    /**
     * 文本字段：XML 模板膨胀（与原版表单同款样式）→ 设置 hint/帮助/输入类型/
     * 初值 → 必填字段挂"输入即清错误"监听 → 注册控件映射。
     */
    private fun buildTextField(item: DriverItem, value: String?, inputType: Int) {
        val fieldBinding = OpenListFieldTextBinding.inflate(
            layoutInflater, binding.fieldsLayout, false
        )
        val layout = fieldBinding.root
        layout.hint = buildHint(item)
        val help = item.help.takeIf { it.isNotEmpty() }?.let { OpenListI18n.fieldHelp(it) }
        if (help != null) {
            layout.isHelperTextEnabled = true
            layout.helperText = help
        }
        if (item.required) {
            // 预开启错误通道：避免首次显示错误时布局跳动
            layout.isErrorEnabled = true
        }
        val edit = fieldBinding.editText
        edit.inputType = inputType
        edit.setText(value ?: item.default)
        if (item.required) {
            // 原版体验：用户一开始输入就清除错误提示（hideTextInputLayoutErrorOnTextChange）
            edit.hideTextInputLayoutErrorOnTextChange(layout)
        }
        binding.fieldsLayout.addView(layout)
        fieldViews[item.name] = edit
        fieldLayouts[item.name] = layout
    }

    /**
     * 下拉字段：AutoCompleteTextView + UnfilteredArrayAdapter（原版下拉同款）。
     *
     * 中文化双映射：显示中文标签（如 "302 重定向"），保存回写英文原值
     * （"302_redirect"）——labelToValue 存在控件 tag 里，fieldValue() 反查。
     */
    private fun buildSelectField(item: DriverItem, value: String?) {
        val fieldBinding = OpenListFieldSelectBinding.inflate(
            layoutInflater, binding.fieldsLayout, false
        )
        val layout = fieldBinding.root
        layout.hint = buildHint(item)
        val help = item.help.takeIf { it.isNotEmpty() }?.let { OpenListI18n.fieldHelp(it) }
        if (help != null) {
            layout.isHelperTextEnabled = true
            layout.helperText = help
        }
        if (item.required) {
            layout.isErrorEnabled = true
        }
        val options = item.optionList
        // 标签→原值映射；associateBy 保证键唯一（同标签不同值的罕见情况取后者）
        val labelToValue = options.associateBy { OpenListI18n.optionLabel(item.name, it) }
        val edit = fieldBinding.editText
        edit.setAdapter(
            UnfilteredArrayAdapter(
                edit.context, R.layout.dropdown_item,
                objects = labelToValue.keys.toList()
            )
        )
        val raw = value?.takeIf { it.isNotEmpty() } ?: item.default
        // setText(x, false)：不触发过滤，直接显示标签
        edit.setText(OpenListI18n.optionLabel(item.name, raw), false)
        // 记住 标签→原值 映射，保存时 fieldValue() 换回 API 值
        edit.tag = labelToValue
        binding.fieldsLayout.addView(layout)
        fieldViews[item.name] = edit
        fieldLayouts[item.name] = layout
    }

    /**
     * 开关字段：SwitchMaterial（与原版设置页同款控件）。
     * 标签放在 switch.text 上（内置无障碍关联）；帮助文本追加在行下方。
     * textOn/textOff 置空串避免 StaticLayout NPE（本主题下未设会崩）。
     */
    private fun buildBoolField(item: DriverItem, value: String?) {
        val fieldBinding = OpenListFieldBoolBinding.inflate(
            layoutInflater, binding.fieldsLayout, false
        )
        val switch = fieldBinding.switchWidget
        switch.text = OpenListI18n.fieldLabel(item.name)
        // textOn/textOff 必须非空，否则 StaticLayout 构造时 NPE
        switch.textOn = ""
        switch.textOff = ""
        switch.isChecked = (value ?: item.default).equals("true", true) ||
            (value ?: item.default) == "1"
        buildHelpText(item)?.let { fieldBinding.root.addView(it) }
        binding.fieldsLayout.addView(fieldBinding.root)
        fieldViews[item.name] = switch
    }

    /**
     * 从控件收集一个字段的"API 值"（字符串形态，类型转换在 ViewModel.typedValue）。
     * select 需要标签→原值反查；开关输出 "true"/"false"。
     */
    private fun fieldValue(view: View?): String = when (view) {
        is com.google.android.material.switchmaterial.SwitchMaterial ->
            if (view.isChecked) "true" else "false"
        is TextInputEditText -> view.text?.toString() ?: ""
        is AutoCompleteTextView -> {
            val text = view.text?.toString() ?: ""
            @Suppress("UNCHECKED_CAST")
            val labelToValue = view.tag as? Map<String, String>
            // 用户手输了非选项文本时原样保留（核心会校验合法性）
            labelToValue?.get(text) ?: text
        }
        else -> ""
    }

    /**
     * 收集表单 → 校验 → 提交 ViewModel。
     *
     * 内联校验（对齐原版表单体验）：mount_path 为空时把错误显示在字段上
     * （红框+错误文本）而不是只 Toast。
     *
     * 坑：Material 1.14 中 EditText 的直接父级是内部 FrameLayout 而非
     * TextInputLayout，`edit.parent as? TextInputLayout` 会转型失败——
     * 必须用 build 时登记的 fieldLayouts 映射取布局。
     */
    private fun save() {
        val driver = args.driver ?: args.storage?.driver ?: return
        val state = viewModel.formState.value
        val info = state.driverInfo ?: return
        val common = mutableMapOf<String, String>()
        val additional = mutableMapOf<String, String>()
        for (item in info.common) {
            common[item.name] = fieldValue(fieldViews[item.name])
        }
        for (item in info.additional) {
            additional[item.name] = fieldValue(fieldViews[item.name])
        }
        // 内联校验如原版服务编辑表单：错误显示在字段本身，而非仅 Toast
        if (common["mount_path"].isNullOrBlank()) {
            val layout = fieldLayouts["mount_path"]
            layout?.error = getString(R.string.open_list_mount_path_error_empty)
            fieldViews["mount_path"]?.requestFocus()
            return
        }
        val name = binding.nameEdit.text?.toString()
        viewModel.save(
            EditOpenListStorageViewModel.SaveArgs(
                name, driver, common, additional,
                // 编辑场景传入原 id：挂载路径变更时避免产生重复条目
                existingStorageId = args.storage?.id
            )
        )
    }

    /**
     * 删除当前存储：ViewModel 删应用侧 + 异步清核心 → 返回结果并关闭
     * （关闭语义：删除后表单已无意义；ActivityResult 通知选择页刷新）。
     */
    private fun removeStorage() {
        val storage = args.storage ?: return
        viewModel.remove(storage)
        requireActivity().apply {
            setResult(Activity.RESULT_OK)
            finish()
        }
    }

    /**
     * Fragment 启动参数。
     * @property storage 编辑目标（null 表示新增）
     * @property driver  新增时的驱动名（编辑时可为 null，取 storage.driver）
     */
    @Parcelize
    class Args(
        val storage: OpenListStorage? = null,
        val driver: String? = null
    ) : ParcelableArgs
}
