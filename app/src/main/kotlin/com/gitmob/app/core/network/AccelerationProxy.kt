package com.gitmob.app.core.network

import com.gitmob.app.core.preferences.ProxyUrl
import com.gitmob.app.core.preferences.RawProxy
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import java.net.Authenticator as JavaAuthenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * 把 [RawProxy] 变成 OkHttp / JVM 可用的代理配置。
 *
 * 认证分两条完全不同的路径，这是 SOCKS5 最容易踩的坑：
 *
 * - **HTTP / HTTPS 代理**：认证是 HTTP 层的 407 + `Proxy-Authorization` 头，
 *   用 OkHttp 的 `proxyAuthenticator` 处理。
 * - **SOCKS5 代理**：认证发生在 SOCKS 握手阶段（RFC 1929），**不是 HTTP**，
 *   OkHttp 的 `proxyAuthenticator` 对它无效。必须由 JVM 的
 *   [JavaAuthenticator.setDefault] 提供，且它是**进程级全局**的。
 *
 * 因此全局 client 用 [GlobalProxyHolder] + 全局 Authenticator，
 * 测速则用一次性 client（HTTP 走 proxyAuthenticator，SOCKS 用同一个全局 Authenticator，
 * 因为同一时刻只会测一条，不会互相干扰）。
 */
internal object AccelerationProxy {

    /** 只负责选代理，不带认证。仅供 [clientFor] 使用。 */
    private fun selectorFor(proxy: RawProxy?): ProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = listOf(javaProxy(proxy))

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: java.io.IOException?) = Unit
    }

    /** 构造一个挂了这条代理（含认证）的 client。 */
    fun clientFor(proxy: RawProxy, base: OkHttpClient): OkHttpClient {
        // SOCKS 的凭据必须交给 JVM，HTTP 的交给 OkHttp
        if (proxy.isSocks) installSocksAuthenticator(ProxyUrl.credentials(proxy.url))
        return base.newBuilder()
            .proxySelector(selectorFor(proxy))
            .proxyAuthenticator(authenticator { ProxyUrl.credentials(proxy.url) })
            .build()
    }

    /**
     * 407 时补一次 Proxy-Authorization（仅 HTTP 代理有效）。
     * 已经带过就不重放，避免凭据被反复提交。
     */
    fun authenticator(credentialsProvider: () -> Pair<String, String>?): Authenticator =
        Authenticator { _, response ->
            if (response.request.header("Proxy-Authorization") != null) return@Authenticator null
            val credentials = credentialsProvider() ?: return@Authenticator null
            response.request.newBuilder()
                .header("Proxy-Authorization", Credentials.basic(credentials.first, credentials.second))
                .build()
        }

    /**
     * SOCKS5 的用户名/密码认证。JVM 只认全局 Authenticator，所以这里做一次安装。
     * 传入 null 表示清空，避免凭据泄漏给后续直连。
     */
    @Synchronized
    fun installSocksAuthenticator(credentials: Pair<String, String>?) {
        JavaAuthenticator.setDefault(
            if (credentials == null) null else object : JavaAuthenticator() {
                override fun getPasswordAuthentication(): PasswordAuthentication? =
                    PasswordAuthentication(credentials.first, credentials.second.toCharArray())
            },
        )
    }

    /**
     * java.net.Proxy：认证信息不在这里，见类注释。
     *
     * 注意 DNS 语义：`InetSocketAddress(host, port)` 解析的是**代理服务器自身**的地址，
     * 这一步必须做（本地得先连上代理）。目标域名的解析方式由 SOCKS 协议层决定 ——
     * Java 的 SOCKS 实现把域名原样交给代理，即 socks5h 的远端解析语义。
     * HTTP 代理则用 unresolved，让 OkHttp 自己按 URL 发 CONNECT。
     */
    fun javaProxy(proxy: RawProxy?): Proxy {
        val hostPort = proxy?.let { ProxyUrl.hostPort(it.url) } ?: return Proxy.NO_PROXY
        val type = if (proxy.isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP
        val address = if (proxy.isSocks) {
            InetSocketAddress(hostPort.first, hostPort.second)
        } else {
            InetSocketAddress.createUnresolved(hostPort.first, hostPort.second)
        }
        return Proxy(type, address)
    }
}

/** 全局当前代理 URL 的持有者：selector 每次请求前写入，认证器读取。 */
internal object GlobalProxyHolder {
    @Volatile private var url: String? = null

    fun update(value: String?) {
        url = value
        // SOCKS 的凭据走 JVM 全局 Authenticator，随选中项一起换
        if (value != null && value.startsWith("socks", ignoreCase = true)) {
            AccelerationProxy.installSocksAuthenticator(ProxyUrl.credentials(value))
        } else if (value == null) {
            AccelerationProxy.installSocksAuthenticator(null)
        }
    }

    fun current(): String? = url
}
