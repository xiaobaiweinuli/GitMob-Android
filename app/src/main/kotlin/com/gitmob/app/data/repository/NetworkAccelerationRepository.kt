package com.gitmob.app.data.repository

import com.gitmob.app.R
import com.gitmob.app.core.error.UserVisibleException
import com.gitmob.app.core.error.safeCall
import com.gitmob.app.core.network.AccelerationProxy
import com.gitmob.app.core.network.RawUrlPolicy
import com.gitmob.app.core.network.readCancellable
import com.gitmob.app.core.preferences.ProxyUrl
import com.gitmob.app.core.preferences.RawAccelerationPreferenceStore
import com.gitmob.app.core.preferences.RawAccelerationService
import com.gitmob.app.core.preferences.RawAccelerationSettings
import com.gitmob.app.core.preferences.RawProxy
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.time.TimeSource

sealed interface AccelerationProbeResult {
    data class Success(val millis: Long) : AccelerationProbeResult
    data object Timeout : AccelerationProbeResult
    data object Failed : AccelerationProbeResult
}

@Singleton
class NetworkAccelerationRepository @Inject constructor(
    private val preferences: RawAccelerationPreferenceStore,
    client: OkHttpClient,
    private val policy: RawUrlPolicy,
) {
    val settings = preferences.settings
    private val probeClient = client.newBuilder().callTimeout(8, TimeUnit.SECONDS)
        .followSslRedirects(false).cache(null).build()

    suspend fun initialize() = safeCall { preferences.initialize() }

    suspend fun save(id: String?, name: String, address: String) = safeCall {
        val title = name.trim()
        if (title.isEmpty() || title.length > 40) throw UserVisibleException(R.string.acceleration_invalid_name)
        val prefix = policy.normalizePrefix(address) ?: throw UserVisibleException(R.string.acceleration_invalid_address)
        preferences.update { current ->
            if (current.services.any { it.id != id && it.prefix == prefix })
                throw UserVisibleException(R.string.acceleration_duplicate)
            if (id != null && current.services.none { it.id == id }) return@update current
            val service = RawAccelerationService(id ?: UUID.randomUUID().toString(), title, prefix)
            if (id == null) {
                // 新增即选中并切到镜像模式，避免「加了但没生效」
                current.copy(
                    services = current.services + service,
                    selectedId = service.id,
                    enabled = true,
                    mode = RawAccelerationSettings.MODE_MIRROR,
                )
            } else {
                current.copy(services = current.services.map { if (it.id == id) service else it })
            }
        }
    }

    /**
     * 选中一条镜像服务。
     * 只在直连模式下顺带切到镜像模式；已经是代理模式时不抢用户的选择
     * （否则在代理模式点一下服务列表就被静默切走）。
     */
    suspend fun select(id: String) = safeCall {
        preferences.update { current ->
            if (current.services.none { it.id == id }) return@update current
            val switchMode = current.effectiveMode != RawAccelerationSettings.MODE_PROXY
            current.copy(
                selectedId = id,
                enabled = switchMode || current.enabled,
                mode = if (switchMode) RawAccelerationSettings.MODE_MIRROR else current.mode,
            )
        }
    }

    /** 切换互斥模式；切到镜像但还没选服务时保持原样，由 UI 引导添加。 */
    /**
     * 切换模式。**总是成功**，不因为缺配置而拒绝：
     * 拒绝会让卡片点不动、展开区打不开，用户就没法去填配置。
     * 是否真正生效由 [RawAccelerationSettings.activePrefix] / [RawAccelerationSettings.proxyAddress]
     * 判定，配置不齐时它们返回 null，拦截器自然不介入。
     */
    suspend fun setMode(mode: String) = safeCall {
        if (mode !in RawAccelerationSettings.MODES) return@safeCall
        preferences.update { current ->
            current.copy(
                mode = mode,
                // 镜像模式顺手把 enabled 立起来，避免「选了但没开」
                enabled = if (mode == RawAccelerationSettings.MODE_MIRROR) {
                    current.selectedService != null
                } else {
                    current.enabled
                },
            )
        }
    }

    /** 保存自定义 HTTP / SOCKS5 代理；host 或 port 任一为空则视为关闭代理。 */
    /**
     * 新增或编辑一条代理。[id] 为 null 表示新增（新增即选中）。
     * [url] 支持 `socks5h://user:pass@host:port` 这类完整写法。
     */
    suspend fun saveProxy(id: String?, name: String, url: String) = safeCall {
        val title = name.trim().ifEmpty { ProxyUrl.hostPort(url)?.first ?: "" }
        if (title.isEmpty() || title.length > 40) throw UserVisibleException(R.string.acceleration_invalid_name)
        val normalized = ProxyUrl.normalize(url) ?: throw UserVisibleException(R.string.acceleration_invalid_proxy)
        preferences.update { current ->
            val existing = current.allProxies
            if (existing.any { it.id != id && it.url == normalized }) {
                throw UserVisibleException(R.string.acceleration_duplicate)
            }
            val proxy = RawProxy(id ?: UUID.randomUUID().toString(), title, normalized)
            val next = if (id == null) existing + proxy
            else existing.map { if (it.id == id) proxy else it }
            current.copy(
                proxies = next,
                // 新增即选中；编辑保持原选中
                selectedProxyId = if (id == null) proxy.id else current.selectedProxyId ?: proxy.id,
                // 清掉旧单代理字段，避免 allProxies 又把它算进来
                proxyHost = "",
                proxyPort = 0,
            )
        }
    }

    suspend fun selectProxy(id: String) = safeCall {
        preferences.update { current ->
            if (current.allProxies.none { it.id == id }) current
            else current.copy(selectedProxyId = id, mode = RawAccelerationSettings.MODE_PROXY)
        }
    }

    suspend fun deleteProxy(id: String) = safeCall {
        preferences.update { current ->
            val remaining = current.allProxies.filterNot { it.id == id }
            val wasSelected = current.selectedProxy?.id == id
            current.copy(
                proxies = remaining,
                selectedProxyId = if (wasSelected) remaining.firstOrNull()?.id else current.selectedProxyId,
                // 删光了就回落直连，不留「代理模式 + 无代理」的死状态
                mode = if (remaining.isEmpty() && current.effectiveMode == RawAccelerationSettings.MODE_PROXY) {
                    RawAccelerationSettings.MODE_DIRECT
                } else {
                    current.mode
                },
                proxyHost = "",
                proxyPort = 0,
            )
        }
    }

    /** 测速所有代理（含未选中的），返回 id → 结果。 */
    suspend fun testProxies(proxies: List<RawProxy>): Map<String, AccelerationProbeResult> {
        val results = coroutineScope {
            val semaphore = Semaphore(3)
            proxies.map { proxy ->
                async {
                    val result = semaphore.withPermit { probeProxy(proxy) }
                    proxy.id to result
                }
            }.awaitAll().toMap()
        }
        // SOCKS 凭据走 JVM 全局 Authenticator，测完必须还原成当前生效代理的凭据，
        // 否则测速用的那条会一直留在全局状态里
        coroutineContext.ensureActive()
        val active = runCatching { preferences.initialize() }.getOrNull()
        AccelerationProxy.installSocksAuthenticator(
            active?.proxyAddress?.let(ProxyUrl::credentials),
        )
        return results
    }

    private suspend fun probeProxy(proxy: RawProxy): AccelerationProbeResult {
        val start = TimeSource.Monotonic.markNow()
        return try {
            val request = Request.Builder().url(PROBE_URL)
                .cacheControl(CacheControl.FORCE_NETWORK).build()
            val client = proxyClient(proxy)
            val valid = client.newCall(request).readCancellable { response ->
                val source = response.body.source()
                response.code == 200 && !source.request((PROBE_BODY.size + 1).toLong()) &&
                    source.readByteArray().contentEquals(PROBE_BODY)
            }
            if (valid) AccelerationProbeResult.Success(start.elapsedNow().inWholeMilliseconds.coerceAtLeast(1))
            else AccelerationProbeResult.Failed
        } catch (_: InterruptedIOException) {
            coroutineContext.ensureActive()
            AccelerationProbeResult.Timeout
        } catch (_: IOException) {
            coroutineContext.ensureActive()
            AccelerationProbeResult.Failed
        } catch (_: IllegalArgumentException) {
            AccelerationProbeResult.Failed
        }
    }

    /** 按单条代理构造一次性 client（带认证）。 */
    private fun proxyClient(proxy: RawProxy): OkHttpClient =
        AccelerationProxy.clientFor(proxy, probeClient)


    suspend fun delete(id: String) = safeCall {
        preferences.update { current ->
            val remaining = current.services.filterNot { it.id == id }
            val wasSelected = current.selectedId == id
            // 删掉当前选中项时，还有别的服务就顺位选第一个，没有就回落直连，
            // 否则会停在「镜像模式 + 无选中服务」的死状态。
            val nextSelected = if (wasSelected) remaining.firstOrNull()?.id else current.selectedId
            current.copy(
                services = remaining,
                selectedId = nextSelected,
                enabled = current.enabled && nextSelected != null,
                mode = if (wasSelected && remaining.isEmpty()) RawAccelerationSettings.MODE_DIRECT else current.mode,
            )
        }
    }

    /** Candidate requests never change the application's selected service. */
    /** 只测速，不改任何配置。单条测试与批量测试共用。 */
    suspend fun probeServices(
        services: List<RawAccelerationService>,
        result: (String, AccelerationProbeResult) -> Unit = { _, _ -> },
    ): Map<String, AccelerationProbeResult> = coroutineScope {
        val semaphore = Semaphore(3)
        services.map { service ->
            async {
                val measured = semaphore.withPermit { probe(service) }
                result(service.id, measured)
                service.id to measured
            }
        }.awaitAll().toMap()
    }

    /**
     * 批量测速并自动择优。
     * 注意：会改写 selectedId / enabled，只用于用户明确点「批量测速」的场景；
     * 单条测速请用 [probeServices]，否则会把选中项换成被测的那条。
     */
    suspend fun testAll(snapshot: RawAccelerationSettings, result: (String, AccelerationProbeResult) -> Unit) = safeCall {
        val results = probeServices(snapshot.services) { id, measured -> result(id, measured) }
        coroutineContext.ensureActive()
        preferences.update { current ->
            if (current.revision != snapshot.revision) return@update current
            val winner = fastestService(results, current.selectedId) ?: return@update current
            current.copy(selectedId = winner, enabled = true)
        }
        results
    }

    private suspend fun probe(service: RawAccelerationService): AccelerationProbeResult {
        val start = TimeSource.Monotonic.markNow()
        return try {
            val request = Request.Builder().url(policy.rewrite(PROBE_URL, service.prefix))
                .cacheControl(CacheControl.FORCE_NETWORK).build()
            val valid = probeClient.newCall(request).readCancellable { response ->
                val source = response.body.source()
                response.code == 200 && !source.request((PROBE_BODY.size + 1).toLong()) &&
                    source.readByteArray().contentEquals(PROBE_BODY)
            }
            if (valid) AccelerationProbeResult.Success(start.elapsedNow().inWholeMilliseconds.coerceAtLeast(1))
            else AccelerationProbeResult.Failed
        } catch (_: InterruptedIOException) {
            coroutineContext.ensureActive()
            AccelerationProbeResult.Timeout
        } catch (_: IOException) {
            coroutineContext.ensureActive()
            AccelerationProbeResult.Failed
        }
    }

    companion object {
        internal const val PROBE_URL = "https://raw.githubusercontent.com/octocat/Hello-World/7fd1a60b01f91b314f59955a4e4d4e80d8edf11d/README"
        private val PROBE_BODY = "Hello World!\n".toByteArray()
    }
}

internal fun fastestService(results: Map<String, AccelerationProbeResult>, selectedId: String?): String? {
    val successes = results.mapNotNull { (id, result) -> (result as? AccelerationProbeResult.Success)?.let { id to it.millis } }
    val fastest = successes.minOfOrNull { it.second } ?: return null
    return successes.firstOrNull { it.first == selectedId && it.second == fastest }?.first
        ?: successes.first { it.second == fastest }.first
}
