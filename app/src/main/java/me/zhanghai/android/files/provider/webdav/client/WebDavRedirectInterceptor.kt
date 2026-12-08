/*
 * Copyright (c) 2026 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.webdav.client

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves WebDAV redirects before dav4jvm sees the request.
 *
 * Two problems are handled here:
 *  1. dav4jvm deliberately throws on an HTTPS -> HTTP redirect, so the redirect chain must be
 *     resolved before its `DavResource.followRedirects()` runs.
 *  2. Some front ends answer 405 to PROPFIND/HEAD and only redirect ordinary GET requests, so
 *     probing with GET/HEAD and sending WebDAV methods directly to the final URL is more
 *     reliable than replaying PROPFIND against the front end.
 *
 * The final URL is cached per original URL, so later reads/writes go straight to the effective
 * host. Authentication is still owned by [OkHttpAuthenticatorInterceptor], which scopes the
 * configured credentials to the host actually being contacted.
 */
internal class WebDavRedirectInterceptor : Interceptor {
    @Volatile
    lateinit var probeClient: OkHttpClient

    @Volatile
    lateinit var probeUrlInterceptor: LastRequestUrlInterceptor

    @Volatile
    lateinit var followUpClient: OkHttpClient

    private val resolvedUrls = ConcurrentHashMap<HttpUrl, HttpUrl>()

    /** Returns the effective URL for an original URL, resolving it once if needed. */
    @Throws(IOException::class)
    fun resolve(url: HttpUrl): HttpUrl = resolvedUrls.getOrPut(url) { resolveUrl(url) }

    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val resolved = resolve(original.url)
        val request = if (resolved == original.url) {
            original
        } else {
            rewriteRequest(original, original.url, resolved)
        }

        var response = chain.proceed(request)
        // Fallback for servers that only redirect the WebDAV method itself (the GET/HEAD probe
        // didn't see a redirect). dav4jvm would refuse HTTPS -> HTTP here, so do it ourselves.
        var followUps = 0
        while (response.isRedirect && followUps < MAX_FOLLOW_UPS) {
            val target = response.header("Location")
                ?.let { response.request.url.resolve(it) }
                ?: throw IOException("Redirected without new Location: ${response.request.url}")
            val followUpRequest = rewriteRequest(response.request, response.request.url, target)
            response.close()
            response = followUpClient.newCall(followUpRequest).execute()
            ++followUps
        }
        // If the limit is hit, return the 3xx as-is so dav4jvm reports the error as before.
        return response
    }

    private fun resolveUrl(url: HttpUrl): HttpUrl {
        val finalUrl = probeFinalUrl(url)
        return if (finalUrl == url) url else discoverWebDavUrl(url, finalUrl)
    }

    private fun probeFinalUrl(url: HttpUrl): HttpUrl {
        probeUrlInterceptor.clear()
        return try {
            // Cheap probe first. OkHttp follows redirects, including HTTPS -> HTTP, because
            // probeClient has followSslRedirects enabled.
            val head = Request.Builder().url(url).head().build()
            probeClient.newCall(head).execute().use { response ->
                val finalUrl = probeUrlInterceptor.get()
                if (response.code != 405 && response.code != 501) {
                    return@use finalUrl ?: url
                }
            }
            // Front end rejected HEAD; retry with GET and close the body immediately.
            val get = Request.Builder().url(url).get().build()
            probeClient.newCall(get).execute().use {
                probeUrlInterceptor.get() ?: url
            }
        } catch (e: IOException) {
            // If probing fails, keep the original URL and let the normal request decide.
            url
        } finally {
            probeUrlInterceptor.clear()
        }
    }

    /**
     * A front end may redirect every path to the target root, dropping a mount prefix such as
     * `/openlist`. Find the actual WebDAV endpoint on the target with OPTIONS, trying the
     * original path and progressively shorter suffixes of it.
     */
    private fun discoverWebDavUrl(original: HttpUrl, final: HttpUrl): HttpUrl {
        val segments = original.pathSegments.filter { it.isNotEmpty() }
        val candidates = LinkedHashMap<String, HttpUrl>()
        fun add(url: HttpUrl) = candidates.putIfAbsent(url.toString(), url)
        add(final)
        for (drop in 0..segments.size) {
            val rest = segments.drop(drop)
            add(if (rest.isEmpty()) final else final.resolve(rest.joinToString("/")) ?: final)
        }
        for (candidate in candidates.values.take(MAX_CANDIDATES)) {
            try {
                val request = Request.Builder().url(candidate).method("OPTIONS", null).build()
                probeClient.newCall(request).execute().use { response ->
                    if (isWebDavEndpoint(response)) {
                        return candidate
                    }
                }
            } catch (e: IOException) {
                // Try the next candidate.
            }
        }
        return final
    }

    private fun isWebDavEndpoint(response: Response): Boolean =
        response.header("Dav") != null ||
                response.header("Allow")?.contains("PROPFIND", ignoreCase = true) == true

    private fun rewriteRequest(request: Request, from: HttpUrl, to: HttpUrl): Request {
        val builder = request.newBuilder().url(to)
        if (!isSameOrigin(from, to)) {
            // OkHttp drops these on cross-origin redirects for a reason. The authentication
            // interceptor will add the configured credentials back for the effective host.
            builder.removeHeader("Authorization")
            builder.removeHeader("Cookie")
            builder.removeHeader("Proxy-Authorization")
        }
        // MOVE/COPY carry the destination in a header; point it at the effective host.
        request.header("Destination")
            ?.let { from.resolve(it) }
            ?.takeIf { isSameOrigin(from, it) }
            ?.let { destination ->
                builder.header(
                    "Destination", destination.newBuilder()
                        .scheme(to.scheme)
                        .host(to.host)
                        .port(to.port)
                        .build()
                        .toString()
                )
            }
        return builder.build()
    }

    private fun isSameOrigin(first: HttpUrl, second: HttpUrl): Boolean =
        first.scheme.equals(second.scheme, ignoreCase = true) &&
                first.host.equals(second.host, ignoreCase = true) &&
                first.port == second.port

    companion object {
        // Match dav4jvm's DavResource.MAX_REDIRECTS.
        private const val MAX_FOLLOW_UPS = 5
        private const val MAX_CANDIDATES = 8
    }
}

/** Captures the URL of the last network request, including requests made while following 30x. */
internal class LastRequestUrlInterceptor : Interceptor {
    private val url = ThreadLocal<HttpUrl>()

    override fun intercept(chain: Interceptor.Chain): Response {
        url.set(chain.request().url)
        return chain.proceed(chain.request())
    }

    fun get(): HttpUrl? = url.get()

    fun clear() = url.remove()
}
