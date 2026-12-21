package com.gitmob.app.core.network

import com.gitmob.app.core.preferences.RawAccelerationPreferenceStore
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 全局动态代理选择器。
 *
 * OkHttpClient 是 @Singleton，代理配置却要能随时改；把 ProxySelector 挂到 client 上，
 * 每次请求都现读设置，改完立刻生效，不用重建 client。
 * 认证由 [AccelerationProxy.authenticated] 挂的 proxyAuthenticator 处理。
 */
@Singleton
class AccelerationProxySelector @Inject constructor(
    private val preferences: RawAccelerationPreferenceStore,
) : ProxySelector() {

    override fun select(uri: URI?): List<Proxy> = listOf(currentProxy())

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        // 代理失败交给 OkHttp 抛给上层，由 safeCall 统一映射成 NetworkError
    }

    /** 读不到设置时退回直连，不能让代理配置故障导致整个 App 断网。 */
    private fun currentProxy(): Proxy {
        val settings = try {
            runBlocking { preferences.initialize() }
        } catch (_: Exception) {
            GlobalProxyHolder.update(null)
            return Proxy.NO_PROXY
        }
        val address = settings.proxyAddress
        // 把当前代理 URL 同步给认证器，省得它再去读一次设置
        GlobalProxyHolder.update(address)
        val proxy = settings.selectedProxy ?: return Proxy.NO_PROXY
        if (address == null) return Proxy.NO_PROXY
        return AccelerationProxy.javaProxy(proxy)
    }
}
