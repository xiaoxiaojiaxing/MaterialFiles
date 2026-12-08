/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.webdav.client

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.provider.common.UriAuthority
import me.zhanghai.android.files.util.takeIfNotEmpty
import okhttp3.HttpUrl

@Parcelize
data class Authority(
    val protocol: Protocol,
    val host: String,
    val port: Int,
    val username: String
) : Parcelable {
    fun toUriAuthority(): UriAuthority {
        val userInfo = username.takeIfNotEmpty()
        val uriPort = port.takeIf { it != protocol.defaultPort }
        return UriAuthority(userInfo, host, uriPort)
    }

    override fun toString(): String = toUriAuthority().toString()

    companion object {
        /** Builds the authority actually being contacted, e.g. after a redirect. */
        fun fromHttpUrl(url: HttpUrl, username: String): Authority {
            val protocol = if (url.scheme.equals("https", ignoreCase = true)) {
                Protocol.DAVS
            } else {
                Protocol.DAV
            }
            return Authority(protocol, url.host, url.port, username)
        }
    }
}
