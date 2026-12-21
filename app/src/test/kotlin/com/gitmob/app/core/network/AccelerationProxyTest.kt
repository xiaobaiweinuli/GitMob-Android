package com.gitmob.app.core.network

import com.gitmob.app.core.preferences.ProxyUrl
import com.gitmob.app.core.preferences.RawProxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.Authenticator as JavaAuthenticator
import java.net.PasswordAuthentication

class AccelerationProxyTest {

    @After
    fun clearAuthenticator() {
        AccelerationProxy.installSocksAuthenticator(null)
    }

    @Test
    fun `socks5 proxy gets credentials from the jvm authenticator`() {
        val proxy = RawProxy("p", "S", "socks5h://Default:tok3n@43.138.173.223:2260")
        AccelerationProxy.installSocksAuthenticator(ProxyUrl.credentials(proxy.url))

        val auth = JavaAuthenticator.requestPasswordAuthentication(
            "43.138.173.223",
            null,
            2260,
            "SOCKS5",
            "socks5 auth",
            "basic",
            null,
            JavaAuthenticator.RequestorType.PROXY,
        )
        assertNotNull("SOCKS 握手需要拿到凭据", auth)
        assertEquals("Default", auth!!.userName)
        assertEquals("tok3n", String(auth.password))
    }

    @Test
    fun `installing null clears the socks authenticator`() {
        AccelerationProxy.installSocksAuthenticator("user" to "pass")
        AccelerationProxy.installSocksAuthenticator(null)

        val auth = JavaAuthenticator.requestPasswordAuthentication(
            "host",
            null,
            1080,
            "SOCKS5",
            "socks5 auth",
            "basic",
            null,
            JavaAuthenticator.RequestorType.PROXY,
        )
        assertNull("清空后不能再返回凭据", auth)
    }

    @Test
    fun `socks proxy uses socks type and resolved address`() {
        val socks = RawProxy("p", "S", "socks5://user:pass@proxy.example:1080")
        val javaProxy = AccelerationProxy.javaProxy(socks)
        assertEquals(java.net.Proxy.Type.SOCKS, javaProxy.type())
        val address = javaProxy.address() as java.net.InetSocketAddress
        assertEquals(1080, address.port)
    }

    @Test
    fun `http proxy uses http type and unresolved address`() {
        val http = RawProxy("p", "H", "http://proxy.example:8080")
        val javaProxy = AccelerationProxy.javaProxy(http)
        assertEquals(java.net.Proxy.Type.HTTP, javaProxy.type())
        val address = javaProxy.address() as java.net.InetSocketAddress
        assertEquals(8080, address.port)
        assertEquals(true, address.isUnresolved)
    }

    @Test
    fun `null proxy becomes NO_PROXY`() {
        assertEquals(java.net.Proxy.NO_PROXY, AccelerationProxy.javaProxy(null))
    }

    @Test
    fun `holder installs socks credentials when a socks proxy is selected`() {
        GlobalProxyHolder.update("socks5h://u:p@1.2.3.4:1080")
        val auth = JavaAuthenticator.requestPasswordAuthentication(
            "1.2.3.4", null, 1080, "SOCKS5", "socks5 auth", "basic", null,
            JavaAuthenticator.RequestorType.PROXY,
        )
        assertEquals("u", auth?.userName)
        assertEquals("p", String(auth!!.password))

        GlobalProxyHolder.update(null)
        val cleared = JavaAuthenticator.requestPasswordAuthentication(
            "1.2.3.4", null, 1080, "SOCKS5", "socks5 auth", "basic", null,
            JavaAuthenticator.RequestorType.PROXY,
        )
        assertNull(cleared)
    }
}
