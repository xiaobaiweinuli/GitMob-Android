package com.gitmob.app.ui.settings

import androidx.lifecycle.viewModelScope
import com.gitmob.app.core.auth.AccountSession
import com.gitmob.app.core.error.ApiResult
import com.gitmob.app.core.error.ErrorEventBus
import com.gitmob.app.core.preferences.RawAccelerationService
import com.gitmob.app.core.preferences.RawAccelerationSettings
import com.gitmob.app.data.repository.AccelerationProbeResult
import com.gitmob.app.data.repository.NetworkAccelerationRepository
import com.gitmob.app.ui.common.AccountViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NetworkAccelerationState(
    val settings: RawAccelerationSettings? = null,
    val results: Map<String, AccelerationProbeResult> = emptyMap(),
    val pending: Set<String> = emptySet(),
    val testing: Boolean = false,
    val testingOrder: List<String> = emptyList(),
    val saving: Boolean = false,
    val failed: Boolean = false,
    /** 代理测速结果与进行中集合。 */
    val proxyResults: Map<String, AccelerationProbeResult> = emptyMap(),
    val proxyPending: Set<String> = emptySet(),
    val testingProxies: Boolean = false,
) {
    /**
     * 测试中保持原顺序（避免行跳来跳去），其余时候按「成功 → 未测 → 失败」再按延迟排序。
     * lazy：State 不可变，避免每次重组都重新排序并分配新 list。
     */
    val orderedServices: List<RawAccelerationService> by lazy(LazyThreadSafetyMode.NONE) {
        val services = settings?.services.orEmpty()
        if (testing) {
            val positions = testingOrder.withIndex().associate { it.value to it.index }
            services.sortedBy { positions[it.id] ?: Int.MAX_VALUE }
        } else {
            services.sortedWith(
                compareBy<RawAccelerationService> {
                    when (results[it.id]) {
                        is AccelerationProbeResult.Success -> 0
                        null -> 1
                        else -> 2
                    }
                }.thenBy { (results[it.id] as? AccelerationProbeResult.Success)?.millis ?: 0L },
            )
        }
    }
}

/**
 * 网络加速设置：镜像前缀服务（只改 raw 资源地址）与自定义 HTTP/SOCKS5 代理（作用于所有请求）。
 *
 * 继承 [AccountViewModel] 以便换账号时自动取消全部工作，和其他设置页保持一致。
 */
@HiltViewModel
class NetworkAccelerationViewModel @Inject constructor(
    private val repository: NetworkAccelerationRepository,
    private val errors: ErrorEventBus,
    session: AccountSession,
) : AccountViewModel(session) {

    private val mutableState = MutableStateFlow(NetworkAccelerationState())
    val state = mutableState.asStateFlow()
    private var testJob: Job? = null
    private var testGeneration = 0L
    private var proxyTestJob: Job? = null

    init {
        viewModelScope.launch {
            repository.settings.collect { settings ->
                mutableState.update { old ->
                    // 只有地址没变的服务才保留测速结果，改过地址的作废
                    val unchanged = settings?.services.orEmpty()
                        .filter { service -> old.settings?.services?.any { it.id == service.id && it.prefix == service.prefix } == true }
                        .map { it.id }
                        .toSet()
                    old.copy(settings = settings, results = old.results.filterKeys { it in unchanged })
                }
            }
        }
        initialize()
    }

    fun initialize() {
        viewModelScope.launch {
            mutableState.update { it.copy(failed = false) }
            val result = repository.initialize()
            mutableState.update { it.copy(failed = result is ApiResult.Failure) }
            report(result)
        }
    }

    fun select(id: String) = change { repository.select(id) }

    /**
     * 切换互斥模式（直连 / 镜像 / 自定义代理）。
     * 一定切过去 —— 配置没填时也要能展开配置区，否则用户无处可填。
     * 配置不齐不弹提示：展开区本身就是引导，再报错属于误报。
     */
    fun setMode(mode: String) {
        val settings = state.value.settings ?: return
        if (settings.effectiveMode == mode) return
        change { repository.setMode(mode) }
    }

    fun delete(id: String) = change { repository.delete(id) }

    fun saveProxy(id: String?, name: String, url: String, done: () -> Unit) {
        if (state.value.saving) return
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val result = repository.saveProxy(id, name, url)
                if (result is ApiResult.Success) done() else report(result)
            } finally {
                mutableState.update { it.copy(saving = false) }
            }
        }
    }

    fun selectProxy(id: String) = change { repository.selectProxy(id) }

    fun deleteProxy(id: String) = change { repository.deleteProxy(id) }

    /** 单条镜像服务测速。 */
    fun testOne(id: String) {
        val service = state.value.settings?.services?.find { it.id == id } ?: return
        if (id in state.value.pending) return
        mutableState.update { it.copy(pending = it.pending + id) }
        viewModelScope.launch {
            try {
                // 用无副作用的 probeServices：单测不能改写 selectedId
                val measured = repository.probeServices(listOf(service))[id]
                if (measured != null && accountEpoch.isCurrent) {
                    mutableState.update { it.copy(results = it.results + (id to measured)) }
                }
            } finally {
                mutableState.update { it.copy(pending = it.pending - id) }
            }
        }
    }

    /** 单条代理测速。 */
    fun testProxyOne(id: String) {
        val proxy = state.value.settings?.allProxies?.find { it.id == id } ?: return
        if (id in state.value.proxyPending) return
        mutableState.update { it.copy(proxyPending = it.proxyPending + id) }
        viewModelScope.launch {
            try {
                val results = repository.testProxies(listOf(proxy))
                if (accountEpoch.isCurrent) {
                    mutableState.update { it.copy(proxyResults = it.proxyResults + results) }
                }
            } finally {
                mutableState.update { it.copy(proxyPending = it.proxyPending - id) }
            }
        }
    }

    /** 代理测速：结果写进 proxyResults，切换/编辑后作废。 */
    fun testProxies() {
        val settings = state.value.settings ?: return
        val proxies = settings.allProxies
        if (proxies.isEmpty() || state.value.testingProxies) return
        mutableState.update { it.copy(testingProxies = true, proxyPending = proxies.map { p -> p.id }.toSet()) }
        proxyTestJob = viewModelScope.launch {
            try {
                val results = repository.testProxies(proxies)
                if (accountEpoch.isCurrent) {
                    mutableState.update { it.copy(proxyResults = results, proxyPending = emptySet()) }
                }
            } finally {
                mutableState.update { it.copy(testingProxies = false, proxyPending = emptySet()) }
            }
        }
    }

    fun save(id: String?, name: String, address: String, done: () -> Unit) {
        if (state.value.saving) return
        stopTest()
        mutableState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val result = repository.save(id, name, address)
                if (result is ApiResult.Success) done() else report(result)
            } finally {
                mutableState.update { it.copy(saving = false) }
            }
        }
    }

    /** 开始测速；正在测速时再点一次是「停止」。 */
    fun test() {
        if (state.value.testing) {
            stopTest()
            return
        }
        val settings = state.value.settings ?: return
        if (settings.services.isEmpty()) return
        mutableState.update {
            it.copy(
                testing = true,
                testingOrder = it.orderedServices.map { service -> service.id },
                pending = settings.services.map { service -> service.id }.toSet(),
                results = emptyMap(),
            )
        }
        val generation = ++testGeneration
        testJob = viewModelScope.launch {
            try {
                report(
                    repository.testAll(settings) { id, result ->
                        if (generation == testGeneration) {
                            mutableState.update { it.copy(results = it.results + (id to result), pending = it.pending - id) }
                        }
                    },
                )
            } finally {
                if (generation == testGeneration) mutableState.update { it.copy(testing = false, pending = emptySet()) }
            }
        }
    }

    private fun stopTest() {
        testGeneration++
        testJob?.cancel()
        testJob = null
        mutableState.update { it.copy(testing = false, pending = emptySet()) }
    }

    private fun change(block: suspend () -> ApiResult<*>) {
        stopTest()
        viewModelScope.launch { report(block()) }
    }

    private suspend fun report(result: ApiResult<*>) {
        if (result is ApiResult.Failure) errors.emit(result.error, accountEpoch)
    }
}
