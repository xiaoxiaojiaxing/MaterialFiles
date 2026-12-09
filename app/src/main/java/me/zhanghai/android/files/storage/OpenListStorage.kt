/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 *
 * OpenListStorage.kt —— OpenList 驱动存储实体
 *
 * 【逻辑脉络】
 * 本类是"用户在应用里添加的一个云盘存储"在 MaterialFiles 体系中的化身。
 * 它继承 Storage（Parcelable），与 WebDavServer/FtpServer 平级：
 *   1. 被 Settings.STORAGES 以 Parcel 序列化持久化（类名不可被 R8 改名，
 *      proguard-rules.pro 的 -keep 规则保证这点）；
 *   2. 出现在导航抽屉（NavigationItems）；
 *   3. path 属性把它映射为一条 WebDAV 路径——这是全设计的关键：
 *      核心已把所有云盘驱动"翻译"成回环 WebDAV（127.0.0.1:15244），
 *      于是本类不需要任何新的文件系统 Provider，直接复用原版 WebDAV 通道。
 *
 * 数据流（浏览文件时）：
 *   filelist 点击本存储 → path = webdav://admin@127.0.0.1:15244/dav/<mountPath>
 *   → provider/webdav（dav4jvm + Basic 认证）
 *   → 核心 net/http WebDAV（bootstrap.run 的 webdavAuth 包装）
 *   → internal/op + internal/fs → 具体云盘驱动（115/S3/...）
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
 * 由 OpenList 驱动支撑的存储（115 云、阿里云盘、S3、OneDrive…）。
 *
 * @property id        应用侧存储 id（导航/列表定位用；与核心记录 id 是两套体系）
 * @property customName 用户自定义名称（null 时用 getDefaultName 生成"驱动名 (挂载路径)"）
 * @property driver    驱动注册名，如 "115 Cloud"、"S3"；与核心 driver 字段一致
 * @property mountPath 挂载路径（核心内唯一，如 "115"）；映射到 WebDAV 子路径
 * @property addition  驱动专属配置 JSON 字符串（含保存时驱动自动生成的令牌等）
 * @property settings  完整核心记录 JSON（common+addition+id+status），
 *                     编辑表单时用它回填/作为更新基线，避免丢字段
 * @property disabled  核心侧禁用标志（init 失败等情况由核心置位）
 */
@Parcelize
class OpenListStorage(
    override val id: Long,
    override val customName: String?,
    /** 驱动注册名，例如 "115 Cloud"、"S3"、"Google Drive"。 */
    val driver: String,
    /** 核心内的挂载路径，例如 "115"（全局唯一且不可重复）。 */
    val mountPath: String,
    /** 驱动专属配置（OpenList "addition"），JSON 对象字符串。 */
    val addition: String,
    /** 完整存储记录字段（common + addition）JSON，编辑/同步时的权威来源。 */
    val settings: String = "",
    val disabled: Boolean = false
) : Storage() {
    /**
     * 可空 id 的便捷构造：id 为 null 时随机生成（新存储尚未有应用侧 id）。
     * Random.nextLong() 的碰撞概率可忽略；与原版其他存储的生成方式一致。
     */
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

    /** 导航抽屉图标：沿用"计算机"图标表示网络/远端存储。 */
    override val iconRes: Int
        @DrawableRes
        get() = R.drawable.computer_icon_white_24dp

    /**
     * 默认显示名："中文驱动名 (挂载路径)"，如 "115 云盘 (115)"。
     * 驱动名经 OpenListI18n 本地化；括号内挂载路径保证同驱动多实例可区分。
     */
    override fun getDefaultName(context: Context): String =
        "${me.zhanghai.android.files.openlist.OpenListI18n.driverName(driver)} ($mountPath)"

    /** 列表副标题：原始驱动名 → 挂载路径（诊断用，显示英文驱动名便于对照日志）。 */
    override val description: String
        get() = "$driver → /$mountPath"

    /**
     * 核心回环 WebDAV 的访问权威：固定 127.0.0.1 + 动态端口 + admin 用户。
     * 端口默认 15244；若核心启动时端口被占会自动偏移（OpenList 端口递增逻辑），
     * 这里每次 getter 实时读 OpenListRuntime.httpPort 以跟随实际端口。
     */
    val localAuthority: Authority
        get() = Authority(Protocol.DAV, "127.0.0.1", OpenListRuntime.httpPort, OpenListRuntime.ADMIN_USERNAME)

    /**
     * 认证凭据：Basic 认证的密码是首次启动生成的随机口令
     * （存于应用私有 SharedPreferences），防止本机其他应用偷读回环端口。
     */
    val authentication: Authentication
        get() = PasswordAuthentication(OpenListRuntime.webdavPassword())

    /**
     * 对外暴露的 NIO2 路径——上层（filelist/filejob）唯一感知的入口。
     * 路径结构：WebDAV 根 → dav/<mountPath>（核心把每个存储挂在 /dav/ 之下）。
     */
    override val path: Path
        get() = localAuthority.createWebDavRootPath().resolve("dav/$mountPath")

    /**
     * 编辑入口：打开 EditOpenListStorageActivity，携带本实体作为参数
     * （Activity 侧再取 driver/settings 回填动态表单）。
     */
    override fun createEditIntent(): Intent =
        EditOpenListStorageActivity::class.createIntent()
            .putArgs(EditOpenListStorageFragment.Args(this))
}
