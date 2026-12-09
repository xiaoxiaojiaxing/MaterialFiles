/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 */

package me.zhanghai.android.files.storage

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.showToast

/**
 * Lists every storage driver supported by the embedded OpenList core so a new
 * OpenList-backed storage can be added from the "Add storage" flow.
 */
class AddOpenListStorageFragment : Fragment() {
    private lateinit var binding: AddOpenListStorageFragmentBinding

    private var allDrivers: List<String> = emptyList()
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

        binding.toolbar.setTitle(R.string.storage_add_storage_open_list)
        binding.toolbar.setNavigationIcon(R.drawable.close_icon_control_normal_24dp)
        binding.toolbar.setNavigationOnClickListener { requireActivity().finish() }

        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = DriverAdapter()

        binding.searchEdit.doAfterTextChanged { filter() }

        loadDrivers()
    }

    private fun loadDrivers() {
        binding.progress.visibility = View.VISIBLE
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val names = withContext(Dispatchers.IO) { OpenListApi.driverNames() }
                allDrivers = names
                filter()
            } catch (e: Exception) {
                showToast(getString(R.string.open_list_driver_load_failed, e.message))
            } finally {
                binding.progress.visibility = View.GONE
            }
        }
    }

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
            holder.binding.name.text = OpenListI18n.driverName(driver)
            holder.binding.root.setOnClickListener {
                startActivitySafe(
                    EditOpenListStorageActivity::class.createIntent()
                        .putArgs(EditOpenListStorageFragment.Args(driver = driver))
                )
                requireActivity().finish()
            }
        }

        inner class ViewHolder(val binding: OpenListDriverItemBinding) :
            RecyclerView.ViewHolder(binding.root)
    }

    private fun startActivitySafe(intent: android.content.Intent) {
        runCatching { startActivity(intent) }
            .onFailure { showToast(it.message ?: "error") }
    }
}
