/*
 * Copyright (c) 2026 The Material Files Authors
 * All Rights Reserved.
 */

package me.zhanghai.android.files.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AppUpgraderTest {
    @Test
    fun `resolveSettingsVersionCode - no stored value runs all migrations`() {
        assertEquals(17, resolveSettingsVersionCode(false, 17))
    }

    @Test
    fun `resolveSettingsVersionCode - fork 1_0_0 stored app versionCode skips migrations`() {
        // Fork 1.0.0 wrote BuildConfig.VERSION_CODE (1) into key_version_code. Its data is
        // already in the latest format, so migrations must not re-run (they would wipe storages).
        assertEquals(100, resolveSettingsVersionCode(true, 1))
    }

    @Test
    fun `resolveSettingsVersionCode - upstream version codes are preserved`() {
        assertEquals(18, resolveSettingsVersionCode(true, 18))
        assertEquals(24, resolveSettingsVersionCode(true, 24))
        assertEquals(41, resolveSettingsVersionCode(true, 41))
    }

    @Test
    fun `resolveSettingsVersionCode - already latest is preserved`() {
        assertEquals(100, resolveSettingsVersionCode(true, 100))
    }
}
