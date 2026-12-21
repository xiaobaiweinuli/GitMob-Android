package com.gitmob.app.ui.settings

import com.gitmob.app.core.preferences.RawAccelerationService
import com.gitmob.app.core.preferences.RawAccelerationSettings
import com.gitmob.app.core.preferences.RawProxy
import org.junit.Assert.assertEquals
import org.junit.Test

/** 设置页入口摘要：必须跟着真正生效的模式走。 */
class AccelerationEntrySummaryTest {
    private val fallback = "未启用"
    private val direct = "直连 GitHub"

    private fun summary(settings: RawAccelerationSettings?) =
        accelerationEntrySummary(settings, fallback, direct)

    @Test
    fun `null settings falls back to direct`() {
        assertEquals(direct, summary(null))
    }

    @Test
    fun `direct mode shows direct`() {
        assertEquals(direct, summary(RawAccelerationSettings(mode = RawAccelerationSettings.MODE_DIRECT)))
    }

    @Test
    fun `mirror mode shows the selected service name`() {
        val settings = RawAccelerationSettings(
            services = listOf(RawAccelerationService("s1", "GHProxy", "https://p.example/")),
            selectedId = "s1",
            enabled = true,
            mode = RawAccelerationSettings.MODE_MIRROR,
        )
        assertEquals("GHProxy", summary(settings))
    }

    @Test
    fun `proxy mode shows the selected proxy name not the mirror service`() {
        // 这是原来的 bug：选了代理，入口还显示镜像服务名
        val settings = RawAccelerationSettings(
            services = listOf(RawAccelerationService("s1", "GHProxy", "https://p.example/")),
            selectedId = "s1",
            enabled = true,
            proxies = listOf(RawProxy("p1", "家里", "http://127.0.0.1:7890")),
            selectedProxyId = "p1",
            mode = RawAccelerationSettings.MODE_PROXY,
        )
        assertEquals("家里", summary(settings))
    }

    @Test
    fun `mirror mode without a selected service falls back`() {
        val settings = RawAccelerationSettings(mode = RawAccelerationSettings.MODE_MIRROR)
        assertEquals(fallback, summary(settings))
    }

    @Test
    fun `proxy mode without a selected proxy falls back`() {
        val settings = RawAccelerationSettings(mode = RawAccelerationSettings.MODE_PROXY)
        assertEquals(fallback, summary(settings))
    }
}
