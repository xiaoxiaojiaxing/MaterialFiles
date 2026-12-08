/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 */

package me.zhanghai.android.files.storage

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.openlist.OpenListRuntime
import me.zhanghai.android.files.provider.webdav.client.Authentication
import me.zhanghai.android.files.provider.webdav.client.Authority
import me.zhanghai.android.files.provider.webdav.client.PasswordAuthentication
import me.zhanghai.android.files.provider.webdav.client.Protocol
import me.zhanghai.android.files.provider.webdav.createWebDavRootPath
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs
import kotlin.random.Random

/**
 * A storage backed by an OpenList driver (115 Cloud, S3, OneDrive, ...) running
 * in the embedded OpenList core. Files are browsed through the core's local
 * WebDAV endpoint using the existing WebDAV file system provider.
 */
@Parcelize
class OpenListStorage(
    override val id: Long,
    override val customName: String?,
    /** Driver registry name, e.g. "115 Cloud", "S3", "Google Drive". */
    val driver: String,
    /** Mount path inside OpenList, e.g. "115" (unique across storages). */
    val mountPath: String,
    /** Driver-specific options as a JSON object string (OpenList "addition"). */
    val addition: String,
    /** The full OpenList storage record fields (common + addition) as JSON. */
    val settings: String = "",
    val disabled: Boolean = false
) : Storage() {
    constructor(
        id: Long?,
        customName: String?,
        driver: String,
        mountPath: String,
        addition: String,
        settings: String = "",
        disabled: Boolean = false
    ) : this(
        id ?: Random.nextLong(), customName, driver, mountPath, addition, settings, disabled
    )

    override val iconRes: Int
        @DrawableRes
        get() = R.drawable.computer_icon_white_24dp

    override fun getDefaultName(context: Context): String =
        "${me.zhanghai.android.files.openlist.OpenListI18n.driverName(driver)} ($mountPath)"

    override val description: String
        get() = "$driver → /$mountPath"

    val localAuthority: Authority
        get() = Authority(Protocol.DAV, "127.0.0.1", OpenListRuntime.httpPort, OpenListRuntime.ADMIN_USERNAME)

    val authentication: Authentication
        get() = PasswordAuthentication(OpenListRuntime.webdavPassword())

    override val path: Path
        get() = localAuthority.createWebDavRootPath().resolve("dav/$mountPath")

    override fun createEditIntent(): Intent =
        EditOpenListStorageActivity::class.createIntent()
            .putArgs(EditOpenListStorageFragment.Args(this))
}
