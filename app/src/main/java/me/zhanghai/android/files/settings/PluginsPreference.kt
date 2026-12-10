/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * PluginsPreference.kt —— 设置页中打开插件管理页的入口项
 * （与 BookmarkDirectoriesPreference 同构：onClick 启动列表 Activity）
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.util.AttributeSet
import androidx.annotation.AttrRes
import androidx.annotation.StyleRes
import androidx.preference.Preference
import me.zhanghai.android.files.plugin.PluginListActivity
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.startActivitySafe

class PluginsPreference : Preference {
    constructor(context: Context) : super(context)

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

    constructor(context: Context, attrs: AttributeSet?, @AttrRes defStyleAttr: Int) : super(
        context, attrs, defStyleAttr
    )

    constructor(
        context: Context,
        attrs: AttributeSet?,
        @AttrRes defStyleAttr: Int,
        @StyleRes defStyleRes: Int
    ) : super(context, attrs, defStyleAttr, defStyleRes)

    init {
        // 不持久化：它只是一个跳转入口，无取值
        isPersistent = false
    }

    override fun onClick() {
        context.startActivitySafe(PluginListActivity::class.createIntent())
    }
}
