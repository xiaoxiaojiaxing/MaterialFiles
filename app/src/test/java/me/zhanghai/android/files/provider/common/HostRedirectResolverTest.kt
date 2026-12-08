package me.zhanghai.android.files.provider.common

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HostRedirectResolverTest {
    @Test
    fun extractsRedirectedHostFromFinalUrl() {
        val finalUrl = "http://113.201.50.78:24173/".toHttpUrl()
        val endpoint = HostRedirectResolver.endpointFromFinalUrl("xiaojamal.ccwu.cc", finalUrl)

        assertEquals("113.201.50.78", endpoint!!.host)
        assertEquals(24173, endpoint.port)
    }

    @Test
    fun ignoresFinalUrlOnSameHost() {
        val finalUrl = "https://xiaojamal.ccwu.cc/".toHttpUrl()

        assertNull(HostRedirectResolver.endpointFromFinalUrl("xiaojamal.ccwu.cc", finalUrl))
        assertNull(HostRedirectResolver.endpointFromFinalUrl("XIAOJAMAL.CCWU.CC", finalUrl))
    }
}
