/*
 * Copyright (c) 2026 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.common

import me.zhanghai.android.files.app.okHttpClient
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Resolves an HTTP(S) front-end redirect for non-HTTP storages (FTP, SFTP, SMB).
 *
 * Those protocols have no 3xx redirect of their own. When a domain is only a front end that
 * redirects to the real server, we probe https://host/ and http://host/ with OkHttp's own
 * redirect following (including HTTPS -> HTTP) and use the final host for the protocol
 * connection. The service port configured by the user is kept: the port in an HTTP redirect
 * points to the HTTP front end, not to FTP/SFTP/SMB.
 *
 * Resolution is intentionally performed on every connection attempt so that a changed
 * redirect target is picked up on the next use. Failures are ignored and the configured host
 * is used instead.
 */
object HostRedirectResolver {
    data class Endpoint(val host: String, val port: Int?)

    @Throws(IOException::class)
    fun resolve(host: String): Endpoint? {
        if (host.isEmpty() || isIpAddress(host)) {
            return null
        }
        val client = probeClient()
        for (scheme in arrayOf("https", "http")) {
            val url = okhttp3.HttpUrl.Builder().scheme(scheme).host(host).build()
            val interceptor = LastUrlInterceptor()
            val probingClient = client.newBuilder().addNetworkInterceptor(interceptor).build()
            try {
                val request = Request.Builder().url(url).head().build()
                probingClient.newCall(request).execute().use { response ->
                    interceptor.get()?.let { finalUrl ->
                        if (!finalUrl.host.equals(host, ignoreCase = true)) {
                            return Endpoint(finalUrl.host, finalUrl.port)
                        }
                    }
                    // Some front ends reject HEAD; retry with GET.
                    if (response.code == 405 || response.code == 501) {
                        val getRequest = Request.Builder().url(url).get().build()
                        probingClient.newCall(getRequest).execute().use {
                            interceptor.get()?.let { finalUrl ->
                                if (!finalUrl.host.equals(host, ignoreCase = true)) {
                                    return Endpoint(finalUrl.host, finalUrl.port)
                                }
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                // Try the next scheme, then fall back to the configured host.
            }
        }
        return null
    }

    internal fun endpointFromFinalUrl(originalHost: String, finalUrl: okhttp3.HttpUrl): Endpoint? =
        if (finalUrl.host.equals(originalHost, ignoreCase = true)) {
            null
        } else {
            Endpoint(finalUrl.host, finalUrl.port)
        }

    private fun probeClient(): OkHttpClient =
        okHttpClient.newBuilder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()

    private fun isIpAddress(host: String): Boolean =
        try {
            InetAddress.getByName(host).hostAddress == host
        } catch (e: Exception) {
            false
        }

    private class LastUrlInterceptor : Interceptor {
        private val url = ThreadLocal<okhttp3.HttpUrl>()

        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            url.set(chain.request().url)
            return chain.proceed(chain.request())
        }

        fun get(): okhttp3.HttpUrl? = url.get()
    }
}
