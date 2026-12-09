/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 */

package me.zhanghai.android.files.storage

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.EditOpenListStorageFragmentBinding
import me.zhanghai.android.files.openlist.DriverInfo
import me.zhanghai.android.files.openlist.DriverItem
import me.zhanghai.android.files.openlist.OpenListI18n
import me.zhanghai.android.files.openlist.openDriverGuide
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.fadeToVisibilityUnsafe
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.isFinished
import me.zhanghai.android.files.util.isReady
import me.zhanghai.android.files.util.isRunning
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.setResult
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.viewModels

/**
 * Dynamic configuration form for an OpenList storage driver. Field definitions
 * come from the embedded core's driver metadata (common + additional items).
 */
class EditOpenListStorageFragment : Fragment() {
    private val args by args<Args>()

    private val viewModel by viewModels { { EditOpenListStorageViewModel() } }

    private lateinit var binding: EditOpenListStorageFragmentBinding

    private val fieldViews = mutableMapOf<String, View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lifecycleScope.launchWhenStarted {
            launch { viewModel.loadState.collect { onLoadStateChanged(it) } }
            launch { viewModel.saveState.collect { onSaveStateChanged(it) } }
        }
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

        val toolbar = binding.toolbar
        toolbar.setTitle(
            if (args.storage != null) R.string.open_list_edit_storage
            else R.string.open_list_add_storage
        )
        toolbar.setNavigationIcon(R.drawable.close_icon_control_normal_24dp)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.open_list_storage)
        toolbar.menu.findItem(R.id.action_guide)?.icon?.setTint(
            requireContext().getColorByAttr(android.R.attr.textColorSecondary)
        )
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_guide) {
                val driver = args.driver ?: args.storage?.driver
                if (!driver.isNullOrEmpty()) {
                    openDriverGuide(
                        requireActivity(), driver, OpenListI18n.driverName(driver)
                    )
                }
                true
            } else {
                false
            }
        }

        binding.driverEdit.setText(
            OpenListI18n.driverName(args.driver ?: args.storage?.driver ?: "")
        )

        args.storage?.let { storage ->
            binding.nameEdit.setText(storage.customName ?: "")
            if (args.driver == null) {
                binding.driverEdit.setText(OpenListI18n.driverName(storage.driver))
            }
        }

        binding.removeButton.isVisible = args.storage != null
        binding.removeButton.setOnClickListener { removeStorage() }
        binding.cancelButton.setOnClickListener { finish() }
        binding.saveButton.setOnClickListener { save() }

        val driver = args.driver ?: args.storage?.driver
        if (driver.isNullOrEmpty()) {
            showToast(R.string.open_list_driver_missing)
            finish()
            return
        }
        // The ViewModel survives configuration changes; only load once. The
        // load-state flow re-emits the current state after recreation and
        // rebuilds the form via onLoadStateChanged.
        if (viewModel.formState.value.driverInfo == null) {
            viewModel.load(driver, args.storage)
        }
    }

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

    private fun onSaveStateChanged(
        state: ActionState<EditOpenListStorageViewModel.SaveArgs, EditOpenListStorageViewModel.SavedResult>
    ) {
        when (state) {
            is ActionState.Ready -> Unit
            is ActionState.Running -> {
                binding.saveButton.isEnabled = false
                binding.progress.fadeToVisibilityUnsafe(true)
            }
            is ActionState.Success -> {
                binding.progress.fadeToVisibilityUnsafe(false)
                binding.saveButton.isEnabled = true
                val result = state.result
                if (result.additionChanged || result.status.isNotEmpty() && result.status != "work") {
                    // The driver generated or updated fields (e.g. verification_id
                    // after sending an SMS code, access_token after login): refresh
                    // the form in place and stay open so the multi-step flow can
                    // continue, like the upstream OpenList UI does.
                    refreshFieldValues()
                    val message = if (result.status.isNotEmpty() && result.status != "work") {
                        getString(R.string.open_list_saved_status, result.status)
                    } else {
                        getString(R.string.open_list_saved_updated)
                    }
                    showToast(message)
                    viewModel.finishSave()
                    requireActivity().setResult(Activity.RESULT_OK)
                } else {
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
                viewModel.finishSave()
            }
        }
    }

    /** Pushes the current form state (incl. driver-generated values) into the widgets. */
    private fun refreshFieldValues() {
        val state = viewModel.formState.value
        val info = state.driverInfo ?: return
        for (item in info.common + info.additional) {
            val view = fieldViews[item.name] ?: continue
            val value = state.common[item.name] ?: state.additional[item.name] ?: continue
            when (view) {
                is androidx.appcompat.widget.SwitchCompat ->
                    view.isChecked = value.equals("true", true) || value == "1"
                is TextInputEditText -> view.setText(value)
                is MaterialAutoCompleteTextView -> {
                    @Suppress("UNCHECKED_CAST")
                    val labelToValue = view.tag as? Map<String, String>
                    val label = labelToValue?.entries?.firstOrNull { it.value == value }?.key
                        ?: value
                    view.setText(label, false)
                }
            }
        }
    }

    /** Builds the dynamic form below the name/driver fields. */
    private fun buildForm(info: DriverInfo) {
        val state = viewModel.formState.value
        fieldViews.clear()
        // Remove previously generated fields (name and driver stay at the top).
        while (binding.fieldsLayout.childCount > 2) {
            binding.fieldsLayout.removeViewAt(binding.fieldsLayout.childCount - 1)
        }

        val items = info.common + info.additional
        for (item in items) {
            val value = state.common[item.name] ?: state.additional[item.name]
            when (item.type) {
                "bool" -> buildBoolField(item, value)
                "select" -> buildSelectField(item, value)
                "number" -> buildTextField(item, value, InputType.TYPE_CLASS_NUMBER)
                "float" -> buildTextField(
                    item, value,
                    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                )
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

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /** Small section label above an input; required fields get a red asterisk. */
    private fun buildLabel(item: DriverItem): TextView =
        TextView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            val label = OpenListI18n.fieldLabel(item.name)
            text = if (item.required) {
                val asterisk = " *"
                android.text.SpannableString(label + asterisk).apply {
                    setSpan(
                        android.text.style.ForegroundColorSpan(
                            androidx.core.content.ContextCompat.getColor(
                                context, android.R.color.holo_red_light
                            )
                        ),
                        label.length, label.length + asterisk.length,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            } else {
                label
            }
            textSize = 12f
            setTextColor(context.getColorByAttr(android.R.attr.textColorSecondary))
        }

    /** Secondary help text below an input. */
    private fun buildHelp(item: DriverItem): TextView? {
        if (item.help.isEmpty()) return null
        return TextView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) }
            text = OpenListI18n.fieldHelp(item.help)
            textSize = 11f
            setTextColor(context.getColorByAttr(android.R.attr.textColorTertiary))
        }
    }

    private fun buildTextField(item: DriverItem, value: String?, inputType: Int) {
        binding.fieldsLayout.addView(buildLabel(item))
        val layout = TextInputLayout(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            // Label lives outside the box; no floating hint => no overlap.
            isHintEnabled = false
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        }
        val edit = TextInputEditText(layout.context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            this.inputType = inputType
            setText(value ?: item.default)
        }
        layout.addView(edit)
        binding.fieldsLayout.addView(layout)
        buildHelp(item)?.let { binding.fieldsLayout.addView(it) }
        fieldViews[item.name] = edit
    }

    private fun buildSelectField(item: DriverItem, value: String?) {
        binding.fieldsLayout.addView(buildLabel(item))
        val layout = TextInputLayout(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isHintEnabled = false
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        }
        val options = item.optionList
        val labelToValue = options.associateBy { OpenListI18n.optionLabel(item.name, it) }
        val edit = MaterialAutoCompleteTextView(layout.context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setAdapter(
                ArrayAdapter(
                    context, android.R.layout.simple_list_item_1,
                    labelToValue.keys.toList()
                )
            )
            val raw = value?.takeIf { it.isNotEmpty() } ?: item.default
            setText(OpenListI18n.optionLabel(item.name, raw), false)
            // Remembers label -> raw value so saving keeps the API value.
            tag = labelToValue
        }
        layout.addView(edit)
        binding.fieldsLayout.addView(layout)
        buildHelp(item)?.let { binding.fieldsLayout.addView(it) }
        fieldViews[item.name] = edit
    }

    private fun buildBoolField(item: DriverItem, value: String?) {
        binding.fieldsLayout.addView(buildLabel(item))
        val row = LinearLayout(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        // SwitchCompat (not MaterialSwitch) to stay compatible with the app
        // theme; textOn/textOff must be non-null to avoid a StaticLayout NPE.
        val switch = androidx.appcompat.widget.SwitchCompat(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
            textOn = ""
            textOff = ""
            isChecked = (value ?: item.default).equals("true", true) ||
                (value ?: item.default) == "1"
        }
        row.addView(switch)
        binding.fieldsLayout.addView(row)
        buildHelp(item)?.let { binding.fieldsLayout.addView(it) }
        fieldViews[item.name] = switch
    }

    private fun fieldValue(view: View?): String = when (view) {
        is androidx.appcompat.widget.SwitchCompat -> if (view.isChecked) "true" else "false"
        is TextInputEditText -> view.text?.toString() ?: ""
        is MaterialAutoCompleteTextView -> {
            val text = view.text?.toString() ?: ""
            @Suppress("UNCHECKED_CAST")
            val labelToValue = view.tag as? Map<String, String>
            labelToValue?.get(text) ?: text
        }
        else -> ""
    }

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
        val name = binding.nameEdit.text?.toString()
        viewModel.save(EditOpenListStorageViewModel.SaveArgs(name, driver, common, additional))
    }

    private fun removeStorage() {
        val storage = args.storage ?: return
        viewModel.remove(storage)
        requireActivity().apply {
            setResult(Activity.RESULT_OK)
            finish()
        }
    }

    @Parcelize
    class Args(
        val storage: OpenListStorage? = null,
        val driver: String? = null
    ) : ParcelableArgs
}
