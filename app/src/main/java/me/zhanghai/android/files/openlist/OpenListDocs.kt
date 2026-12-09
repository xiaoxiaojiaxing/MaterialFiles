/*
 * Copyright (c) 2026 Material Files (enhance fork) contributors
 * All Rights Reserved.
 */

package me.zhanghai.android.files.openlist

/**
 * Maps OpenList driver names to the official guide pages on
 * https://doc.oplist.org.cn/guide/drivers/ . Guides are loaded from the web at
 * runtime so the content stays current; drivers without a dedicated page fall
 * back to the guide index.
 */
object OpenListDocs {
    const val GUIDE_INDEX = "https://doc.oplist.org.cn/guide/drivers"

    private val SLUGS = mapOf(
        "115 Cloud" to "115",
        "115 Open" to "115_open",
        "115 Share" to "115",
        "123 Open" to "123_open",
        "123Pan" to "123",
        "123PanLink" to "123",
        "123PanShare" to "123",
        "139Yun" to "139",
        "189Cloud" to "189",
        "189CloudPC" to "189",
        "189CloudTV" to "189",
        "AliDoc" to "alidoc",
        "Alias" to "alias",
        "Aliyundrive" to "aliyundrive_open",
        "AliyundriveOpen" to "aliyundrive_open",
        "AliyundriveShare" to "aliyundrive_open",
        "BaiduNetdisk" to "baidu",
        "BaiduPhoto" to "baidu_photo",
        "Bunny Storage" to "bunny_storage",
        "CNB Releases" to "cnb_releases",
        "ChaoXingGroupDrive" to "chaoxing",
        "Chunk" to "chunk",
        "Cloudreve" to "cloudreve",
        "Cloudreve V4" to "cloudreve_v4",
        "Crypt" to "crypt",
        "Degoo" to "degoo",
        "Doubao" to "doubao",
        "DoubaoNew" to "doubao",
        "DoubaoShare" to "doubao",
        "Dropbox" to "dropbox",
        "Emby" to "emby",
        "FTP" to "ftp",
        "FebBox" to "febbox",
        "GitHub API" to "github",
        "GitHub Releases" to "github_releases",
        "GoogleDrive" to "google_drive",
        "GooglePhoto" to "google_photos",
        "GuangYaPan" to "guangyapan",
        "HalalCloud" to "halalcloud",
        "HalalCloudOpen" to "halalcloud",
        "ILanZou" to "ilanzou",
        "KodBox" to "kodbox",
        "Lanzou" to "lanzou",
        "LenovoNasShare" to "lenovo_nas_share",
        "Local" to "local",
        "MediaFire" to "mediafire",
        "MediaTrack" to "mediatrack",
        "Mega_nz" to "mega",
        "Misskey" to "misskey",
        "MoPan" to "mopan",
        "NeteaseMusic" to "163music",
        "Onedrive" to "onedrive",
        "Onedrive Sharelink" to "onedrive",
        "OnedriveAPP" to "onedrive_app",
        "OpenList" to "openlist",
        "OpenListShare" to "openlist",
        "PikPak" to "pikpak",
        "PikPakShare" to "pikpak",
        "Quark" to "quark",
        "QuarkOpen" to "quark",
        "QuarkTV" to "quark",
        "S3" to "s3",
        "SFTP" to "sftp",
        "SMB" to "smb",
        "Seafile" to "seafile",
        "Strm" to "strm",
        "Teambition" to "teambition",
        "Teldrive" to "teldrive",
        "Terabox" to "terabox",
        "Thunder" to "thunder",
        "ThunderBrowser" to "thunder",
        "ThunderX" to "thunder",
        "USS" to "uss",
        "UrlTree" to "url_tree",
        "WPS" to "wps",
        "WebDav" to "webdav",
        "WeiYun" to "weiyun",
        "WoPan" to "wopan",
        "YandexDisk" to "yandex",
        "cloudflare_imgbed" to "cloudflare-imgbed",
    )

    /** URL of the official "add storage" guide for the given driver. */
    fun guideUrl(driver: String): String {
        val slug = SLUGS[driver] ?: return GUIDE_INDEX
        return "$GUIDE_INDEX/$slug"
    }
}
