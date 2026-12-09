/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * AddOpenListStorageFragment.kt —— OpenList 驱动选择页
 *
 * 【逻辑脉络】
 * "添加存储空间 → OpenList 存储"流程的第一页：列出核心注册的全部驱动
 * （87 个：115 云、阿里云盘、S3、本地…），支持中英文双语搜索，点选后
 * 进入动态配置表单。
 *
 * 交互流程（对齐原版 AddLanSmbServerFragment 的 ActivityResultContract 模式）：
 *   点击驱动 → addStorageLauncher 启动 EditOpenListStorageActivity
 *   → 用户配置并保存成功（RESULT_OK）→ 本页也关闭（整体流程结束）
 *   → 用户取消表单（RESULT_CANCELED）→ 回到本页可换一个驱动
 * 该模式避免"取消配置后选择页也跟着关"的体验问题。
 *
 * 搜索逻辑：双向匹配——原始驱动名（英文，如 "115 Cloud"）与本地化名
 * （中文，如 "115 云盘"）都参与，中文用户输 "云盘" 或英文用户输 "115"
 * 都能命中。
 */

package me.zhanghai.android.files.storage

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.AddOpenListStorageFragmentBinding
import me.zhanghai.android.files.databinding.OpenListDriverItemBinding
import me.zhanghai.android.files.openlist.OpenListApi
import me.zhanghai.android.files.openlist.OpenListI18n
import me.zhanghai.android.files.util.fadeToVisibilityUnsafe
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.showToast

/**
 * 列出内嵌 OpenList 核心支持的全部存储驱动，供"添加存储"流程选用。
 */
class AddOpenListStorageFragment : Fragment() {
    /**
     * 表单页的结果回调注册。Contract 把 EditOpenListStorageActivity 的
     * RESULT_OK 映射为 true——只有"保存成功"才关闭本选择页。
     */
    private val addStorageLauncher = registerForActivityResult(
        EditOpenListStorageActivity.Contract(), this::onAddStorageResult
    )

    private lateinit var binding: AddOpenListStorageFragmentBinding

    /** 全量驱动名（英文原始名，排序后）。加载后不再变化，作为搜索的底集。 */
    private var allDrivers: List<String> = emptyList()

    /** 当前搜索过滤后的驱动名（渲染用）。空查询 = 全量。 */
    private var filteredDrivers: List<String> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        AddOpenListStorageFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 工具栏：原版 setSupportActionBar + Up 模式（框架着色与无障碍）
        val activity = requireActivity() as AppCompatActivity
        activity.lifecycleScope.launchWhenCreated {
            activity.setSupportActionBar(binding.toolbar)
            activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
            activity.setTitle(R.string.storage_add_storage_open_list)
        }

        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = DriverAdapter()

        // 每次输入即时过滤（无防抖：87 条内存过滤开销可忽略）
        binding.searchEdit.doAfterTextChanged { filter() }

        loadDrivers()
    }

    /**
     * 异步加载驱动清单。
     * IO 线程调用（JNI + Go 遍历驱动注册表）；失败 Toast 但不关闭页面
     * （核心可能正在启动，重进即恢复）。
     */
    private fun loadDrivers() {
        binding.progress.fadeToVisibilityUnsafe(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val names = withContext(Dispatchers.IO) { OpenListApi.driverNames() }
                allDrivers = names
                filter()
            } catch (e: Exception) {
                showToast(getString(R.string.open_list_driver_load_failed, e.message))
            } finally {
                binding.progress.fadeToVisibilityUnsafe(false)
            }
        }
    }

    /**
     * 搜索过滤：原始英文名与本地化中文名双通道匹配（都转小写）。
     * 例如 "local" 命中 "Local"→「本地存储」，"云盘" 命中 "115 云盘"。
     * 过滤后整列表 notifyDataSetChanged（数据量小，无需 DiffUtil）。
     */
    private fun filter() {
        val query = binding.searchEdit.text?.toString()?.trim()?.lowercase().orEmpty()
        filteredDrivers = if (query.isEmpty()) {
            allDrivers
        } else {
            allDrivers.filter {
                it.lowercase().contains(query) ||
                    OpenListI18n.driverName(it).lowercase().contains(query)
            }
        }
        binding.recyclerView.adapter?.notifyDataSetChanged()
    }

    /**
     * 打开某驱动的配置表单。launchSafe 封装了 Activity 重建场景下的
     * 启动安全（结果回调自动重新注册）。
     */
    private fun addStorage(driver: String) {
        addStorageLauncher.launchSafe(
            EditOpenListStorageFragment.Args(driver = driver), this
        )
    }

    /**
     * 表单结果：保存成功（true）才关闭选择页；取消则留在本页换驱动。
     */
    private fun onAddStorageResult(result: Boolean) {
        if (result) {
            finish()
        }
    }

    /**
     * 驱动列表适配器。条目布局 open_list_driver_item.xml 对齐原版
     * lan_smb_server_add_item（系统列表行高与文字外观）。
     */
    private inner class DriverAdapter : RecyclerView.Adapter<DriverAdapter.ViewHolder>() {
        override fun getItemCount(): Int = filteredDrivers.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
            ViewHolder(
                OpenListDriverItemBinding.inflate(
                    LayoutInflater.from(parent.context), parent, false
                )
            )

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val driver = filteredDrivers[position]
            // 显示本地化驱动名（"115 云盘"），点击时传英文原始名给表单
            holder.binding.name.text = OpenListI18n.driverName(driver)
            holder.binding.root.setOnClickListener { addStorage(driver) }
        }

        inner class ViewHolder(val binding: OpenListDriverItemBinding) :
            RecyclerView.ViewHolder(binding.root)
    }
}
