package com.gitmob.app.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class RawAccelerationService(val id: String, val name: String, val prefix: String)

/**
 * 一条自定义代理。[url] 是用户输入的原始地址，已规范化成 `scheme://[user:pass@]host:port`。
 *
 * 支持 http / https / socks5 / socks5h 四种 scheme；带用户名密码的走 Proxy-Authorization
 * （HTTP）或 SOCKS 认证，不是靠 URL 里的 userInfo。
 */
@Serializable
data class RawProxy(
    val id: String,
    val name: String,
    val url: String,
) {
    /** socks5 / socks5h 走 SOCKS，其余走 HTTP。socks5h 表示域名解析交给代理解析。 */
    val isSocks: Boolean
        get() = url.startsWith("socks", ignoreCase = true)

    /** 打码后的地址。lazy：mask 要切字符串，列表滚动时不必每帧重算。 */
    val displayUrl: String by lazy(LazyThreadSafetyMode.NONE) { ProxyUrl.mask(url) }
}

/** 代理地址的解析/规范化/脱敏。纯函数，方便单测。 */
object ProxyUrl {
    private val SCHEMES = listOf("socks5h", "socks5", "socks4a", "socks4", "https", "http")

    /**
     * 解析用户输入。允许省略 scheme（按 http 处理）、允许只写 host:port。
     * 返回规范化后的 `scheme://[user:pass@]host:port`，非法返回 null。
     */
    fun normalize(input: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        // 没有 scheme 就补 http://
        val withScheme = if ("://" in text) text else "http://$text"
        val scheme = withScheme.substringBefore("://").lowercase()
        if (scheme !in SCHEMES) return null
        val rest = withScheme.substringAfter("://")
        if (rest.isBlank()) return null

        val userInfo = rest.substringBeforeLast('@', "").takeIf { '@' in rest }
        val hostPort = if (userInfo != null) rest.substringAfterLast('@') else rest
        if (hostPort.isBlank() || '/' in hostPort || '?' in hostPort || '#' in hostPort) return null

        val host = hostPort.substringBeforeLast(':', missingDelimiterValue = "")
        val port = hostPort.substringAfterLast(':', missingDelimiterValue = "")
        if (host.isBlank()) return null
        val portValue = port.toIntOrNull() ?: return null
        if (portValue !in 1..65535) return null
        // 主机不能含空格
        if (host.any { it.isWhitespace() }) return null

        val credentials = userInfo?.takeIf { it.isNotBlank() }
        return buildString {
            append(scheme).append("://")
            if (credentials != null) append(credentials).append('@')
            append(host).append(':').append(portValue)
        }
    }

    /** 主机:端口，供 InetSocketAddress 使用。 */
    fun hostPort(url: String): Pair<String, Int>? {
        val rest = url.substringAfter("://", url)
        val hostPort = if ('@' in rest) rest.substringAfterLast('@') else rest
        val host = hostPort.substringBeforeLast(':', missingDelimiterValue = "")
        val port = hostPort.substringAfterLast(':', missingDelimiterValue = "").toIntOrNull()
        if (host.isBlank() || port == null || port !in 1..65535) return null
        return host to port
    }

    /** 用户名与密码；没有认证信息返回 null。 */
    fun credentials(url: String): Pair<String, String>? {
        val rest = url.substringAfter("://", url)
        if ('@' !in rest) return null
        val userInfo = rest.substringBeforeLast('@')
        if (userInfo.isBlank()) return null
        val user = userInfo.substringBefore(':', userInfo)
        val password = if (':' in userInfo) userInfo.substringAfter(':') else ""
        return user to password
    }

    /** 展示用：把密码换成星号，避免截图/日志泄露。 */
    fun mask(url: String): String {
        val rest = url.substringAfter("://", url)
        if ('@' !in rest) return url
        val scheme = url.substringBefore("://")
        val userInfo = rest.substringBeforeLast('@')
        val hostPort = rest.substringAfterLast('@')
        val user = userInfo.substringBefore(':', userInfo)
        return "$scheme://$user:***@$hostPort"
    }
}

@Serializable
data class RawAccelerationSettings(
    val services: List<RawAccelerationService> = emptyList(),
    val selectedId: String? = null,
    /** 旧字段：仅用于读旧数据推断模式，新代码统一看 [effectiveMode]。 */
    val enabled: Boolean = false,
    val revision: Long = 0,
    /** 旧单代理字段：只用于读旧数据，新代码走 [proxies] / [selectedProxyId]。 */
    val proxyType: String = PROXY_HTTP,
    val proxyHost: String = "",
    val proxyPort: Int = 0,
    /** 自定义代理列表。 */
    val proxies: List<RawProxy> = emptyList(),
    val selectedProxyId: String? = null,
    /** 三种互斥模式：直连 / 镜像加速 / 自定义代理。null = 旧数据，按下面的规则推断。 */
    val mode: String? = null,
) {
    /** 旧数据迁移：有可用代理地址就是代理模式，启用过镜像就是镜像模式，否则直连。 */
    val effectiveMode: String
        get() = mode ?: when {
            proxyHost.isNotBlank() && proxyPort in 1..65535 -> MODE_PROXY
            enabled && services.any { it.id == selectedId } -> MODE_MIRROR
            else -> MODE_DIRECT
        }

    /** 镜像前缀只对 raw 资源生效，且只在镜像模式下。 */
    val activePrefix: String?
        get() = if (effectiveMode == MODE_MIRROR) services.find { it.id == selectedId }?.prefix else null

    /**
     * 旧数据迁移：单代理字段自动转成列表里的一条。
     * lazy：data class 不可变，避免每次重组都重建列表。
     */
    val allProxies: List<RawProxy> by lazy(LazyThreadSafetyMode.NONE) {
        if (proxies.isNotEmpty()) {
            proxies
        } else {
            val legacy = proxyHost.trim()
            if (legacy.isNotEmpty() && proxyPort in 1..65535) {
                val scheme = if (proxyType == PROXY_SOCKS) "socks5" else "http"
                listOf(RawProxy(LEGACY_PROXY_ID, "代理", "$scheme://$legacy:$proxyPort"))
            } else {
                emptyList()
            }
        }
    }

    /** 当前选中的代理；未显式选中时取第一条。 */
    val selectedProxy: RawProxy? by lazy(LazyThreadSafetyMode.NONE) {
        allProxies.firstOrNull { it.id == selectedProxyId } ?: allProxies.firstOrNull()
    }

    /** 代理地址只在代理模式下生效，且必须能解析出 host:port。 */
    val proxyAddress: String?
        get() = if (effectiveMode == MODE_PROXY) {
            selectedProxy?.url?.takeIf { ProxyUrl.hostPort(it) != null }
        } else null

    /** 已选中的镜像服务；镜像模式下用于校验能否真正启用。 */
    val selectedService: RawAccelerationService?
        get() = services.find { it.id == selectedId }

    companion object {
        const val PROXY_HTTP = "HTTP"
        const val PROXY_SOCKS = "SOCKS"

        /** 旧单代理字段迁移后的固定 id。 */
        const val LEGACY_PROXY_ID = "legacy-proxy"

        const val MODE_DIRECT = "DIRECT"
        const val MODE_MIRROR = "MIRROR"
        const val MODE_PROXY = "PROXY"

        val MODES = listOf(MODE_DIRECT, MODE_MIRROR, MODE_PROXY)
    }
}

private val Context.rawAccelerationDataStore by preferencesDataStore("raw_acceleration")

@Singleton
class RawAccelerationPreferenceStore internal constructor(private val dataStore: DataStore<Preferences>) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.rawAccelerationDataStore)

    private val mutex = Mutex()
    private val key = stringPreferencesKey("settings")
    private val json = Json { ignoreUnknownKeys = true }
    private val snapshot = MutableStateFlow<RawAccelerationSettings?>(null)
    val settings = snapshot.asStateFlow()

    /** Failed reads never publish defaults or overwrite the saved selection. */
    suspend fun initialize(): RawAccelerationSettings = mutex.withLock { load() }

    suspend fun update(transform: (RawAccelerationSettings) -> RawAccelerationSettings): RawAccelerationSettings = mutex.withLock {
        val current = load()
        val next = transform(current)
        if (next == current) return@withLock current
        val saved = next.copy(revision = current.revision + 1)
        dataStore.edit { it[key] = json.encodeToString(saved) }
        snapshot.value = saved
        saved
    }

    private suspend fun load(): RawAccelerationSettings {
        snapshot.value?.let { return it }
        val preferences = try { withTimeout(5_000) { dataStore.data.first() } }
            catch (_: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                throw IOException("Network preferences read timed out")
            }
        val loaded = try {
            preferences[key]?.let { json.decodeFromString<RawAccelerationSettings>(it) } ?: RawAccelerationSettings()
        } catch (error: SerializationException) {
            throw IOException("Invalid network preferences", error)
        }
        snapshot.value = loaded
        return loaded
    }
}
