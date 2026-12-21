package com.gitmob.app.data.repository

import com.gitmob.app.core.error.ApiResult
import com.gitmob.app.core.network.RawUrlPolicy
import com.gitmob.app.core.preferences.*
import com.gitmob.app.testutil.NetworkPreferencesFixture
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.InterruptedIOException
import java.util.concurrent.CopyOnWriteArrayList

class NetworkAccelerationRepositoryTest {
    private val policy = RawUrlPolicy()
    private val preferences = RawAccelerationPreferenceStore(NetworkPreferencesFixture())
    private val requests = CopyOnWriteArrayList<Request>()
    private fun repository(answer: (Request) -> String = { "Hello World!\n" }): NetworkAccelerationRepository {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(answer(request).toResponseBody()).build()
        }.build()
        return NetworkAccelerationRepository(preferences, client, policy)
    }

    @Test fun crudNormalizesDeduplicatesAndDeletingSelectionDisables() = runTest {
        val repo = repository()
        assertTrue(repo.save(null, " First ", "proxy.example/path") is ApiResult.Success)
        val first = preferences.settings.value!!.services.single()
        assertEquals("First", first.name)
        assertEquals("https://proxy.example/path/", first.prefix)
        // 新增即选中并进入镜像模式，避免「加了但没生效」
        assertEquals(first.id, preferences.settings.value!!.selectedId)
        assertTrue(preferences.settings.value!!.enabled)
        assertEquals(RawAccelerationSettings.MODE_MIRROR, preferences.settings.value!!.effectiveMode)
        assertTrue(repo.save(null, "Duplicate", "https://PROXY.example/path/") is ApiResult.Failure)
        // 关闭镜像模式：enabled 归位，选中项保留
        repo.setMode(RawAccelerationSettings.MODE_DIRECT)
        assertEquals(first.id, preferences.settings.value!!.selectedId)
        assertEquals(RawAccelerationSettings.MODE_DIRECT, preferences.settings.value!!.effectiveMode)
        assertNull(preferences.settings.value!!.activePrefix)
        repo.select(first.id)
        repo.delete(first.id)
        // 删掉唯一服务后回落直连
        assertNull(preferences.settings.value!!.selectedId)
        assertFalse(preferences.settings.value!!.enabled)
        assertTrue(preferences.settings.value!!.services.isEmpty())
        assertEquals(RawAccelerationSettings.MODE_DIRECT, preferences.settings.value!!.effectiveMode)
    }

    @Test fun deletingSelectedServiceSelectsTheNextOneInsteadOfGoingStuck() = runTest {
        val repo = repository()
        repo.save(null, "One", "one.example")
        repo.save(null, "Two", "two.example")
        val (one, two) = preferences.initialize().services
        repo.select(one.id)
        assertEquals(one.id, preferences.settings.value!!.selectedId)

        repo.delete(one.id)
        // 还有别的服务：顺位选中，模式保持镜像，不会停在「镜像 + 无选中」
        assertEquals(two.id, preferences.settings.value!!.selectedId)
        assertTrue(preferences.settings.value!!.enabled)
        assertEquals(RawAccelerationSettings.MODE_MIRROR, preferences.settings.value!!.effectiveMode)
        assertEquals(two.prefix, preferences.settings.value!!.activePrefix)
    }

    @Test fun addingServiceWhileInProxyModeSwitchesToMirror() = runTest {
        val repo = repository()
        repo.saveProxy(null, "Local", "http://127.0.0.1:7890")
        repo.setMode(RawAccelerationSettings.MODE_PROXY)
        assertEquals(RawAccelerationSettings.MODE_PROXY, preferences.settings.value!!.effectiveMode)

        repo.save(null, "Mirror", "mirror.example")
        // 加镜像服务就切回镜像模式，两种模式互斥
        assertEquals(RawAccelerationSettings.MODE_MIRROR, preferences.settings.value!!.effectiveMode)
        assertNotNull(preferences.settings.value!!.activePrefix)
        assertNull(preferences.settings.value!!.proxyAddress)
    }

    @Test fun validatesResponseContentAndSelectsSuccessWithoutCredentials() = runTest {
        val repo = repository { if (it.url.host == "good.example") "Hello World!\n" else "<html>blocked</html>" }
        repo.save(null, "Good", "good.example/path")
        repo.save(null, "Fake", "fake.example")
        val snapshot = preferences.initialize()
        val result = repo.testAll(snapshot) { _, _ -> } as ApiResult.Success
        assertTrue(result.data[snapshot.services[0].id] is AccelerationProbeResult.Success)
        assertEquals(AccelerationProbeResult.Failed, result.data[snapshot.services[1].id])
        assertEquals(snapshot.services[0].id, preferences.settings.value!!.selectedId)
        assertTrue(preferences.settings.value!!.enabled)
        requests.forEach {
            assertNull(it.header("Authorization"))
            assertNull(it.header("Cookie"))
            assertTrue(it.url.toString().endsWith(NetworkAccelerationRepository.PROBE_URL))
        }
    }

    @Test fun allFailuresAndTimeoutsKeepPreviousChoiceAndEnablement() = runTest {
        val repo = repository { if (it.url.host == "timeout.example") throw InterruptedIOException() else "bad" }
        repo.save(null, "Bad", "bad.example")
        repo.save(null, "Timeout", "timeout.example")
        repo.select(preferences.initialize().services.first().id)
        repo.setMode(RawAccelerationSettings.MODE_DIRECT)
        val snapshot = preferences.initialize()
        val result = repo.testAll(snapshot) { _, _ -> } as ApiResult.Success
        assertEquals(snapshot, preferences.initialize())
        assertEquals(AccelerationProbeResult.Timeout, result.data[snapshot.services[1].id])
    }

    @Test fun changedConfigurationPreventsOldProbeFromOverwritingManualSelection() = runTest {
        val repo = repository()
        repo.save(null, "One", "one.example")
        repo.save(null, "Two", "two.example")
        val before = preferences.initialize()
        repo.select(before.services[1].id)
        repo.setMode(RawAccelerationSettings.MODE_DIRECT)
        val after = preferences.initialize()
        assertTrue(repo.testAll(before) { _, _ -> } is ApiResult.Success)
        assertEquals(after, preferences.initialize())
    }

    @Test fun probingASingleServiceDoesNotChangeTheSelection() = runTest {
        val repo = repository()
        repo.save(null, "One", "one.example")
        repo.save(null, "Two", "two.example")
        val (one, two) = preferences.initialize().services
        repo.select(two.id)
        assertEquals(two.id, preferences.settings.value!!.selectedId)

        // 单条测速走 probeServices，不能改写 selectedId
        val measured = repo.probeServices(listOf(one))
        assertEquals(one.id, measured.keys.single())
        assertEquals(two.id, preferences.settings.value!!.selectedId)
    }

    @Test fun selectingAServiceDoesNotStealProxyMode() = runTest {
        val repo = repository()
        repo.save(null, "Mirror", "mirror.example")
        val service = preferences.initialize().services.single()
        repo.saveProxy(null, "Local", "http://127.0.0.1:7890")
        repo.setMode(RawAccelerationSettings.MODE_PROXY)
        assertEquals(RawAccelerationSettings.MODE_PROXY, preferences.settings.value!!.effectiveMode)

        // 代理模式下点服务列表，只改 selectedId，不该把模式切走
        repo.select(service.id)
        assertEquals(service.id, preferences.settings.value!!.selectedId)
        assertEquals(RawAccelerationSettings.MODE_PROXY, preferences.settings.value!!.effectiveMode)
    }

    @Test fun selectingAServiceFromDirectModeSwitchesToMirror() = runTest {
        val repo = repository()
        repo.save(null, "Mirror", "mirror.example")
        val service = preferences.initialize().services.single()
        repo.setMode(RawAccelerationSettings.MODE_DIRECT)
        repo.select(service.id)
        assertEquals(RawAccelerationSettings.MODE_MIRROR, preferences.settings.value!!.effectiveMode)
    }

    @Test fun tiesKeepCurrentSelectionAndFailuresCannotWin() {
        val results = linkedMapOf("a" to AccelerationProbeResult.Success(10), "b" to AccelerationProbeResult.Success(10), "c" to AccelerationProbeResult.Failed)
        assertEquals("b", fastestService(results, "b"))
        assertEquals("a", fastestService(results, "c"))
        assertNull(fastestService(mapOf("a" to AccelerationProbeResult.Timeout), "a"))
    }
}
