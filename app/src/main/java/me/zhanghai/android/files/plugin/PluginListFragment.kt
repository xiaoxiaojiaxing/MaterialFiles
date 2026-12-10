/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * PluginListFragment.kt —— 插件管理页（发现的插件列表）
 *
 * 【逻辑脉络】
 * 展示 PluginManager.discover() 的结果：每行一个插件（名称 + 能力摘要）。
 * 点击条目：
 *   - 插件有设置页（capabilities.settingsActivity）→ 显式 Intent 打开
 *   - 无设置页 → Toast 提示无可用设置
 * 长按条目 → 弹出"清除该 MIME 的打开默认值"等快捷操作（预留）。
 * 列表在 onResume 刷新（从插件设置页返回后状态最新）。
 *
 * UI 与 AddOpenListStorageFragment 同构：setSupportActionBar + Up 箭头、
 * AppBar 内 LinearProgressIndicator、RecyclerView 列表。
 */

package me.zhanghai.android.files.plugin

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.PluginItemBinding
import me.zhanghai.android.files.databinding.PluginListFragmentBinding
import me.zhanghai.android.files.plugin.api.PluginContract
import me.zhanghai.android.files.util.fadeToVisibilityUnsafe
import me.zhanghai.android.files.util.showToast

class PluginListFragment : Fragment() {
    private lateinit var binding: PluginListFragmentBinding

    /** 当前展示的插件（点击定位用）。 */
    private var plugins: List<PluginDescriptor> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        PluginListFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.lifecycleScope.launchWhenCreated {
            activity.setSupportActionBar(binding.toolbar)
            activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
            activity.setTitle(R.string.plugin_list_title)
        }

        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = PluginAdapter()
    }

    override fun onResume() {
        super.onResume()
        // 每次可见都重扫：插件可能在外部被安装/卸载
        reload()
    }

    private fun reload() {
        binding.progress.fadeToVisibilityUnsafe(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                // discover 走 PackageManager，轻量；放 IO 保险
                val list = withContext(Dispatchers.IO) {
                    PluginManager.discover(requireContext())
                }
                plugins = list
                binding.recyclerView.adapter?.notifyDataSetChanged()
                if (list.isEmpty()) {
                    showToast(R.string.plugin_list_empty)
                }
            } catch (e: Exception) {
                showToast(getString(R.string.plugin_list_load_failed, e.message))
            } finally {
                binding.progress.fadeToVisibilityUnsafe(false)
            }
        }
    }

    /**
     * 条目点击：有设置页则打开（显式 Intent，不在宿主进程加载插件代码），
     * 无设置页则提示。
     */
    private fun onItemClick(descriptor: PluginDescriptor) {
        val context = requireContext()
        // 绑定获取 capabilities（含 settingsActivity）；轻量级，直接同步等
        PluginManager.bind(context, descriptor, object : PluginManager.BindCallback {
            override fun onBound(
                service: me.zhanghai.android.files.plugin.api.IPluginService,
                capabilities: PluginCapabilities
            ) {
                val settingsActivity = capabilities.settingsActivity
                if (settingsActivity.isNullOrEmpty()) {
                    showToast(R.string.plugin_no_settings)
                    return
                }
                runCatching {
                    startActivity(
                        Intent().setComponent(
                            ComponentName(descriptor.packageName, settingsActivity)
                        )
                    )
                }.onFailure {
                    showToast(getString(R.string.plugin_settings_open_failed, it.message))
                }
            }

            override fun onError(reason: String) {
                showToast(getString(R.string.plugin_bind_failed, reason))
            }
        })
    }

    private inner class PluginAdapter : RecyclerView.Adapter<PluginAdapter.ViewHolder>() {
        override fun getItemCount(): Int = plugins.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
            ViewHolder(
                PluginItemBinding.inflate(
                    LayoutInflater.from(parent.context), parent, false
                )
            )

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val descriptor = plugins[position]
            holder.binding.name.text = descriptor.label
            holder.binding.summary.text = getString(
                R.string.plugin_item_summary,
                "v${descriptor.apiVersion}"
            )
            holder.binding.root.setOnClickListener { onItemClick(descriptor) }
        }

        inner class ViewHolder(val binding: PluginItemBinding) :
            RecyclerView.ViewHolder(binding.root)
    }
}
