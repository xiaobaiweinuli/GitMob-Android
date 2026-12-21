package com.gitmob.app.core.preferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProxyUrlTest {

    @Test
    fun `parses socks5h with credentials exactly as users paste it`() {
        val url = "socks5h://Default:tok3n@43.138.173.223:2260"
        assertEquals(url, ProxyUrl.normalize(url))
        assertEquals("43.138.173.223" to 2260, ProxyUrl.hostPort(url))
        assertEquals("Default" to "tok3n", ProxyUrl.credentials(url))
    }

    @Test
    fun `parses http with credentials`() {
        val url = "http://Default:tok3n@43.138.173.223:2260"
        assertEquals(url, ProxyUrl.normalize(url))
        assertEquals("Default" to "tok3n", ProxyUrl.credentials(url))
    }

    @Test
    fun `bare host and port defaults to http`() {
        assertEquals("http://1.2.3.4:7890", ProxyUrl.normalize("1.2.3.4:7890"))
        assertEquals("1.2.3.4" to 7890, ProxyUrl.hostPort("1.2.3.4:7890"))
    }

    @Test
    fun `supports all four proxy schemes`() {
        for (scheme in listOf("http", "https", "socks5", "socks5h")) {
            val url = "$scheme://host.example:1080"
            assertEquals(url, ProxyUrl.normalize(url))
        }
    }

    @Test
    fun `rejects invalid input`() {
        assertNull(ProxyUrl.normalize(""))
        assertNull(ProxyUrl.normalize("   "))
        assertNull(ProxyUrl.normalize("ftp://host:21"))
        assertNull(ProxyUrl.normalize("host"))            // 缺端口
        assertNull(ProxyUrl.normalize("host:0"))          // 端口越界
        assertNull(ProxyUrl.normalize("host:70000"))
        assertNull(ProxyUrl.normalize("http://host:8080/path"))  // 不允许路径
        assertNull(ProxyUrl.normalize("http://:8080"))    // 缺主机
    }

    @Test
    fun `mask hides the password`() {
        val masked = ProxyUrl.mask("socks5h://Default:tok3n@43.138.173.223:2260")
        assertEquals("socks5h://Default:***@43.138.173.223:2260", masked)
        // 没有凭据时原样返回
        assertEquals("http://1.2.3.4:8080", ProxyUrl.mask("http://1.2.3.4:8080"))
    }

    @Test
    fun `socks flags drive proxy type selection`() {
        assertEquals(true, RawProxy("a", "s", "socks5h://h:1080").isSocks)
        assertEquals(true, RawProxy("a", "s", "socks5://h:1080").isSocks)
        assertEquals(false, RawProxy("a", "s", "http://h:1080").isSocks)
    }

    @Test
    fun `credentials without password are allowed`() {
        assertEquals("user" to "", ProxyUrl.credentials("http://user@host:8080"))
        assertNull(ProxyUrl.credentials("http://host:8080"))
    }
}
