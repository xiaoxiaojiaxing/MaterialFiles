/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * PluginListActivity.kt —— 插件管理页的 Activity 壳
 * （与 AddOpenListStorageActivity 同构：ensureSubDecor + 装入 Fragment）
 */

package me.zhanghai.android.files.plugin

import android.os.Bundle
import android.view.View
import androidx.fragment.app.commit
import me.zhanghai.android.files.app.AppActivity

class PluginListActivity : AppActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null) {
            supportFragmentManager.commit { add(android.R.id.content, PluginListFragment()) }
        }
    }
}
