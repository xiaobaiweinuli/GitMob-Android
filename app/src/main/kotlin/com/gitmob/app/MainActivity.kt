package com.gitmob.app

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.content.Intent
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.core.os.BundleCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gitmob.app.core.error.ErrorEventBus
import com.gitmob.app.core.auth.AccountSession
import com.gitmob.app.core.event.RepoUpdateEventBus
import com.gitmob.app.navigation.ExternalUriHandler
import com.gitmob.app.navigation.GitMobNavGraph
import com.gitmob.app.navigation.DeepLinkRequest
import com.gitmob.app.navigation.PendingDeepLink
import com.gitmob.app.navigation.EXTRA_DEEP_LINK_REQUEST
import com.gitmob.app.ui.update.AppUpdateViewModel
import com.gitmob.app.ui.update.AppUpdateSettings
import com.gitmob.app.ui.update.AppUpdateDialogHost
import com.gitmob.app.ui.theme.GitMobTheme
import com.gitmob.app.ui.common.ProvideDateTimeFormatter
import com.gitmob.app.ui.theme.isDarkTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var errorEventBus: ErrorEventBus
    @Inject lateinit var repoUpdateEventBus: RepoUpdateEventBus
    @Inject lateinit var accountSession: AccountSession
    @Inject lateinit var rawWebResources: com.gitmob.app.ui.common.RawWebResourceLoader.Factory
    @Inject lateinit var externalUris: com.gitmob.app.navigation.ExternalUriLauncher

    private val startupViewModel: StartupViewModel by viewModels()
    private val appUpdateViewModel: AppUpdateViewModel by viewModels()
    private var pendingDeepLink by mutableStateOf<PendingDeepLink?>(null)

    /**
     * 启动链路（KernelSU 同款零依赖配方，分析见 文档/splash-screen-deep-analysis.md §10）：
     * 1. 系统启动窗背景来自 themes.xml 的 windowBackground（values / values-night 双份，
     *    深浅色自动正确），API 31+ 中央是系统默认的 launcher 图标——不引 core-splashscreen、
     *    不声明任何 windowSplashScreen* 属性；
     * 2. OnPreDrawListener 挂起首帧（官方文档标准手法，等价于库的 setKeepOnScreenCondition）：
     *    isReady 之前不允许绘制任何一帧 → 系统启动窗一直盖着"登录态解析 + 主题加载 +
     *    全 App 首次组合"整段，就绪后系统淡出直接揭开完整主页（否则空首帧会提前放走
     *    启动窗，变成"白淡入白"+ 裸露等待——当年的问题正是这么来的）；
     * 3. setContent 里的 return@setContent 是第二道门：就绪前不构造主题/导航树，
     *    避免用默认主题白建一遍再整树重建（这一帧反正被挂起，用户看不见）。
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 重建时以已保存状态为准；null 表示已消费，不能回退到系统保留的启动 Intent。
        pendingDeepLink = if (savedInstanceState != null) {
            BundleCompat.getSerializable(savedInstanceState, STATE_PENDING_DEEP_LINK, PendingDeepLink::class.java)
        } else {
            intent.pendingDeepLink()
        }
        enableEdgeToEdge()

        val content: View = findViewById(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean =
                    if (startupViewModel.isReady.value) {
                        content.viewTreeObserver.removeOnPreDrawListener(this)
                        true
                    } else {
                        false
                    }
            },
        )

        setContent {
            val accountState by startupViewModel.accountState.collectAsStateWithLifecycle()
            val isReady by startupViewModel.isReady.collectAsStateWithLifecycle()
            val themePreference by startupViewModel.themePreference.collectAsStateWithLifecycle()
            val bottomTabs by startupViewModel.bottomTabs.collectAsStateWithLifecycle()
            val linkPromptDismissed by startupViewModel.linkPromptDismissed.collectAsStateWithLifecycle()

            if (!isReady) return@setContent

            LaunchedEffect(Unit) {
                withFrameNanos { }
                appUpdateViewModel.onAppReady()
            }
            val lifecycleState by lifecycle.currentStateAsState()

            val isDarkTheme = themePreference.isDarkTheme(isSystemInDarkTheme())
            SideEffect {
                val systemBarStyle = SystemBarStyle.auto(
                    lightScrim = Color.TRANSPARENT,
                    darkScrim = Color.TRANSPARENT,
                    detectDarkMode = { isDarkTheme },
                )
                enableEdgeToEdge(
                    statusBarStyle = systemBarStyle,
                    navigationBarStyle = systemBarStyle,
                )
            }

            ProvideDateTimeFormatter {
                GitMobTheme(preference = themePreference) {
                    val windowBackground = MaterialTheme.colorScheme.surface.toArgb()
                    LaunchedEffect(windowBackground) {
                        window.setBackgroundDrawable(ColorDrawable(windowBackground))
                    }

                    val externalScope = rememberCoroutineScope()
                    val epoch = accountSession.epoch
                    val uriHandler = remember(externalUris, externalScope, epoch, errorEventBus) {
                        ExternalUriHandler(externalUris, externalScope, epoch, errorEventBus)
                    }
                    androidx.compose.runtime.CompositionLocalProvider(
                        com.gitmob.app.ui.common.LocalRawWebResourceLoader provides rawWebResources,
                        com.gitmob.app.navigation.LocalExternalUriLauncher provides externalUris,
                        androidx.compose.ui.platform.LocalUriHandler provides uriHandler,
                    ) {
                        Surface(modifier = Modifier) {
                            GitMobNavGraph(
                                accountState = accountState,
                                accountSession = accountSession,
                                errorEventBus = errorEventBus,
                                repoUpdateEventBus = repoUpdateEventBus,
                                themePreference = themePreference,
                                bottomTabs = bottomTabs,
                                linkPromptDismissed = linkPromptDismissed,
                                onDismissLinkPrompt = startupViewModel::dismissLinkPrompt,
                                enablePredictiveBack = themePreference.enablePredictiveBack,
                                pendingDeepLink = pendingDeepLink,
                                onDeepLinkConsumed = ::consumeDeepLink,
                                onDeepLinkRequested = { pendingDeepLink = PendingDeepLink(it) },
                                updateSettings = { epoch -> AppUpdateSettings(appUpdateViewModel, epoch) },
                            )
                            if (lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
                                AppUpdateDialogHost(appUpdateViewModel, accountSession.epoch)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putSerializable(STATE_PENDING_DEEP_LINK, pendingDeepLink)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink = intent.pendingDeepLink()
    }

    @Suppress("DEPRECATION")
    private fun Intent.pendingDeepLink(): PendingDeepLink? =
        (getSerializableExtra(EXTRA_DEEP_LINK_REQUEST) as? DeepLinkRequest)?.let { PendingDeepLink(it) }

    internal fun consumeDeepLink(id: String) {
        if (pendingDeepLink?.id == id) pendingDeepLink = null
    }

    private companion object {
        const val STATE_PENDING_DEEP_LINK = "pending_deep_link"
    }
}
