package me.zhanghai.android.files.provider.webdav.client

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class WebDavRedirectInterceptorTest {
    private fun drain(server: MockWebServer): List<RecordedRequest> {
        val requests = mutableListOf<RecordedRequest>()
        while (true) {
            requests += server.takeRequest(1, TimeUnit.SECONDS) ?: break
        }
        return requests
    }

    @Test
    fun resolvesFrontEndRedirectAndAuthenticatesTarget() {
        val heldCertificate = HeldCertificate.Builder()
            .commonName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val certificates = HandshakeCertificates.Builder()
            .heldCertificate(heldCertificate)
            .addTrustedCertificate(heldCertificate.certificate)
            .build()

        val loopback = InetAddress.getByName("127.0.0.1")
        fun MockWebServer.loopbackUrl(path: String) =
            url(path).newBuilder().host("127.0.0.1").build()

        val httpsServer = MockWebServer()
        httpsServer.useHttps(certificates.sslSocketFactory())
        httpsServer.start(loopback, 0)
        val httpServer = MockWebServer()
        httpServer.start(loopback, 0)
        try {
            val target = httpServer.loopbackUrl("/moved/?token=abc").toString()

            // Front end rejects WebDAV methods and HEAD, but redirects a normal GET.
            httpsServer.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse.Builder()
                        .code(if (request.method == "HEAD") 405 else 302)
                        .addHeader("Location", target)
                        .build()
            }
            var propfindCount = 0
            httpServer.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when {
                    request.method == "GET" -> MockResponse.Builder().code(200).body("ok").build()
                    request.method == "PROPFIND" && propfindCount++ == 0 ->
                        MockResponse.Builder()
                            .code(401)
                            .addHeader("WWW-Authenticate", "Basic realm=\"dav\"")
                            .body("unauthorized")
                            .build()
                    else -> MockResponse.Builder()
                        .code(207)
                        .body("""<?xml version="1.0"?><D:multistatus xmlns:D="DAV:"/>""")
                        .build()
                }
            }

            val authority = Authority(Protocol.DAVS, "a.xyz", 443, "user")
            val authenticator = object : Authenticator {
                override fun getAuthentication(authority: Authority): Authentication =
                    PasswordAuthentication("pass")
            }
            val authInterceptor = Client.OkHttpAuthenticatorInterceptor(
                authenticator, authority, useRequestHost = true
            )
            val sslFactory = certificates.sslSocketFactory()
            val trustManager = certificates.trustManager
            val probeUrlInterceptor = LastRequestUrlInterceptor()
            val probeClient = OkHttpClient.Builder()
                .followRedirects(true)
                .followSslRedirects(true)
                .sslSocketFactory(sslFactory, trustManager)
                .addNetworkInterceptor(probeUrlInterceptor)
                .addNetworkInterceptor(authInterceptor)
                .authenticator(authInterceptor)
                .build()
            val followUpClient = OkHttpClient.Builder()
                .followRedirects(false)
                .sslSocketFactory(sslFactory, trustManager)
                .addNetworkInterceptor(authInterceptor)
                .authenticator(authInterceptor)
                .build()
            val redirectInterceptor = WebDavRedirectInterceptor().apply {
                this.probeClient = probeClient
                this.probeUrlInterceptor = probeUrlInterceptor
                this.followUpClient = followUpClient
            }
            val client = OkHttpClient.Builder()
                .followRedirects(false)
                .sslSocketFactory(sslFactory, trustManager)
                .addInterceptor(redirectInterceptor)
                .addNetworkInterceptor(authInterceptor)
                .authenticator(authInterceptor)
                .build()

            val request = Request.Builder()
                .url(httpsServer.loopbackUrl("/dav/"))
                .method("PROPFIND", "<D:propfind/>".toRequestBody("application/xml".toMediaType()))
                .header("Destination", httpsServer.loopbackUrl("/dav/source").toString())
                .build()
            client.newCall(request).execute().use { response ->
                assertEquals(207, response.code)
            }

            val onFrontEnd = drain(httpsServer)
            val onTarget = drain(httpServer)
            println("FRONTEND: " + onFrontEnd.joinToString { "${it.method} ${it.url}" })
            println("TARGET: " + onTarget.joinToString { "${it.method} ${it.url.encodedPath}" })
            assertTrue(onFrontEnd.any { it.method == "HEAD" })
            assertTrue(onFrontEnd.any { it.method == "GET" })

            val propfinds = onTarget.filter { it.method == "PROPFIND" }
            assertEquals(2, propfinds.size)
            assertNull(propfinds[0].headers["Authorization"])
            val authenticatedPropfind = propfinds[1]
            assertEquals("/moved/", authenticatedPropfind.url.encodedPath)
            assertEquals("token=abc", authenticatedPropfind.url.encodedQuery)
            assertEquals("<D:propfind/>", authenticatedPropfind.body!!.utf8())
            assertTrue(authenticatedPropfind.headers["Authorization"]!!.startsWith("Basic "))
            assertEquals(
                httpServer.loopbackUrl("/dav/source").toString(),
                authenticatedPropfind.headers["Destination"]
            )
        } finally {
            httpsServer.close()
            httpServer.close()
        }
    }

    @Test
    fun mapsFrontEndPrefixToTargetWebDavPath() {
        val heldCertificate = HeldCertificate.Builder()
            .commonName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val certificates = HandshakeCertificates.Builder()
            .heldCertificate(heldCertificate)
            .addTrustedCertificate(heldCertificate.certificate)
            .build()
        val loopback = InetAddress.getByName("127.0.0.1")
        fun MockWebServer.loopbackUrl(path: String) =
            url(path).newBuilder().host("127.0.0.1").build()

        val httpsServer = MockWebServer()
        httpsServer.useHttps(certificates.sslSocketFactory())
        httpsServer.start(loopback, 0)
        val httpServer = MockWebServer()
        httpServer.start(loopback, 0)
        try {
            httpsServer.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse.Builder()
                        .code(302)
                        .addHeader("Location", httpServer.loopbackUrl("/").toString())
                        .build()
            }
            httpServer.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when {
                    request.method == "GET" -> MockResponse.Builder().code(200).body("ok").build()
                    request.method == "OPTIONS" && request.url.encodedPath == "/dav" ->
                        MockResponse.Builder()
                            .code(200)
                            .addHeader("Dav", "1, 2")
                            .addHeader("Allow", "OPTIONS, PROPFIND")
                            .build()
                    request.method == "PROPFIND" && request.url.encodedPath == "/dav" ->
                        MockResponse.Builder()
                            .code(207)
                            .body("""<?xml version="1.0"?><D:multistatus xmlns:D="DAV:"/>""")
                            .build()
                    else -> MockResponse.Builder().code(405).build()
                }
            }

            val sslFactory = certificates.sslSocketFactory()
            val trustManager = certificates.trustManager
            val probeUrlInterceptor = LastRequestUrlInterceptor()
            val probeClient = OkHttpClient.Builder()
                .followRedirects(true)
                .followSslRedirects(true)
                .sslSocketFactory(sslFactory, trustManager)
                .addNetworkInterceptor(probeUrlInterceptor)
                .build()
            val followUpClient = OkHttpClient.Builder()
                .followRedirects(false)
                .sslSocketFactory(sslFactory, trustManager)
                .build()
            val redirectInterceptor = WebDavRedirectInterceptor().apply {
                this.probeClient = probeClient
                this.probeUrlInterceptor = probeUrlInterceptor
                this.followUpClient = followUpClient
            }
            val client = OkHttpClient.Builder()
                .followRedirects(false)
                .sslSocketFactory(sslFactory, trustManager)
                .addInterceptor(redirectInterceptor)
                .build()

            val request = Request.Builder()
                .url(httpsServer.loopbackUrl("/openlist/dav"))
                .method("PROPFIND", "<D:propfind/>".toRequestBody("application/xml".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                assertEquals(207, response.code)
            }

            val onTarget = drain(httpServer)
            println("PREFIX TARGET: " + onTarget.joinToString { "${it.method} ${it.url.encodedPath}" })
            assertTrue(onTarget.any { it.method == "HEAD" })
            assertTrue(onTarget.any { it.method == "GET" })
            assertTrue(onTarget.any { it.method == "OPTIONS" && it.url.encodedPath == "/dav" })
            val propfinds = onTarget.filter { it.method == "PROPFIND" }
            assertEquals(1, propfinds.size)
            assertEquals("/dav", propfinds[0].url.encodedPath)
        } finally {
            httpsServer.close()
            httpServer.close()
        }
    }
}
