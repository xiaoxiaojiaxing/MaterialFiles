/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.app

import androidx.core.content.edit

private const val KEY_VERSION_CODE = "key_version_code"

private const val VERSION_CODE_BELOW_1_1_0 = 17
private const val VERSION_CODE_1_1_0 = 18
private const val VERSION_CODE_1_2_0 = 22
private const val VERSION_CODE_1_3_0 = 24
private const val VERSION_CODE_1_4_0 = 26
private const val VERSION_CODE_1_5_0 = 29
private const val VERSION_CODE_1_6_0 = 32
private const val VERSION_CODE_1_7_2 = 37
// Settings data version, deliberately NOT BuildConfig.VERSION_CODE: this fork renumbered its app
// versionCode to 1 at 1.0.0, so binding this to the app versionCode would re-run every migration
// above on each launch (e.g. migrateStoragesSetting1_2_0() unconditionally rewrites the storages
// setting and would wipe saved network connections). Keep this above every threshold above, and
// bump it when adding a new migration below.
private const val VERSION_CODE_LATEST = 100

private var lastVersionCode: Int
    get() {
        if (defaultSharedPreferences.all.isEmpty()) {
            // This is a new install.
            lastVersionCode = VERSION_CODE_LATEST
            return VERSION_CODE_LATEST
        }
        return resolveSettingsVersionCode(
            defaultSharedPreferences.contains(KEY_VERSION_CODE),
            defaultSharedPreferences.getInt(KEY_VERSION_CODE, VERSION_CODE_BELOW_1_1_0)
        )
    }
    set(value) {
        defaultSharedPreferences.edit { putInt(KEY_VERSION_CODE, value) }
    }

// Visible for testing.
internal fun resolveSettingsVersionCode(hasStoredValue: Boolean, storedValue: Int): Int =
    when {
        // Install from below 1.1.0 where the key didn't exist yet: run all migrations.
        !hasStoredValue -> VERSION_CODE_BELOW_1_1_0
        // Upstream first wrote this key at 1.1.0 (versionCode 18), so stored values below 18 can
        // only come from this fork's 1.0.0, which stored BuildConfig.VERSION_CODE (= 1). Its data
        // is already in the latest format, so skip all migrations to keep saved settings intact.
        storedValue < VERSION_CODE_1_1_0 -> VERSION_CODE_LATEST
        else -> storedValue
    }

fun upgradeApp() {
    upgradeAppFrom(lastVersionCode)
    lastVersionCode = VERSION_CODE_LATEST
}

private fun upgradeAppFrom(lastVersionCode: Int) {
    if (lastVersionCode < VERSION_CODE_1_1_0) {
        upgradeAppTo1_1_0()
    }
    if (lastVersionCode < VERSION_CODE_1_2_0) {
        upgradeAppTo1_2_0()
    }
    if (lastVersionCode < VERSION_CODE_1_3_0) {
        upgradeAppTo1_3_0()
    }
    if (lastVersionCode < VERSION_CODE_1_4_0) {
        upgradeAppTo1_4_0()
    }
    if (lastVersionCode < VERSION_CODE_1_5_0) {
        upgradeAppTo1_5_0()
    }
    if (lastVersionCode < VERSION_CODE_1_6_0) {
        upgradeAppTo1_6_0()
    }
    if (lastVersionCode < VERSION_CODE_1_7_2) {
        upgradeAppTo1_7_2()
    }
    // Continue with new `if`s on lastVersionCode instead of `else if`.
}
