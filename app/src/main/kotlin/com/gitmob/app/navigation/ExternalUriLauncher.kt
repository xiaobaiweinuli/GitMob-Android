package com.gitmob.app.navigation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.net.toUri
import com.gitmob.app.core.auth.AccountContext
import com.gitmob.app.core.network.RawUrlPolicy
import com.gitmob.app.core.preferences.RawAccelerationPreferenceStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import javax.inject.Inject
import javax.inject.Singleton

internal val LocalExternalUriLauncher = staticCompositionLocalOf<ExternalUriLauncher?> { null }

/** Mapping happens after internal navigation has examined the original URI. */
@Singleton
class ExternalUriLauncher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: RawAccelerationPreferenceStore,
    private val policy: RawUrlPolicy,
) {
    internal suspend fun destination(uri: String): String =
        if (policy.accepts(uri)) policy.rewrite(uri, preferences.initialize().activePrefix) else uri

    suspend fun openUri(uri: String) {
        val target = destination(uri)
        ensureLaunchActive()
        launch(target, browser = false)
    }

    suspend fun openBrowser(uri: String): Boolean {
        val target = destination(uri)
        ensureLaunchActive()
        return openResolvedBrowser(target)
    }

    private suspend fun ensureLaunchActive() {
        currentCoroutineContext().ensureActive()
        AccountContext.current()?.ensureCurrent()
    }

    /** Launch a resolved address; GitHub/Gist deep-link fallbacks do not require raw settings. */
    fun openResolvedBrowser(uri: String): Boolean = try {
        launch(uri, browser = true)
        true
    } catch (_: ActivityNotFoundException) { false }
      catch (_: SecurityException) { false }
      catch (_: IllegalArgumentException) { false }

    private fun launch(uri: String, browser: Boolean) {
        val target = uri.toUri()
        require(target.scheme?.lowercase() in setOf("https", "http", "mailto") && target.userInfo.isNullOrEmpty())
        val intent = if (browser) context.browserIntent(target)
        else Intent(Intent.ACTION_VIEW, target).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

/**
 * 交给系统默认浏览器（含 Via 这类第三方浏览器）；本应用接管了该域名（App Link 被批准）时，
 * 用一个中性 https 地址问系统「默认浏览器是谁」，最后才退回候选列表与 CATEGORY_APP_BROWSER 选择器。
 */
internal fun Context.browserIntent(target: Uri): Intent {
    val intent = Intent(Intent.ACTION_VIEW, target).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val pm = packageManager
    val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    if (resolved != null && resolved != packageName && resolved != RESOLVER_PACKAGE) {
        // 系统默认浏览器：直接指定包名，不再弹「打开方式」选择器
        intent.setPackage(resolved)
        return intent
    }
    // 本应用已接管该域名（github.com 被批准为 App Link），或没有默认处理者：
    // 换一个本应用不处理的地址，问系统的「默认浏览器」是谁。
    val defaultBrowser = pm.resolveActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE),
        PackageManager.MATCH_DEFAULT_ONLY,
    )?.activityInfo?.packageName
    if (defaultBrowser != null && defaultBrowser != packageName && defaultBrowser != RESOLVER_PACKAGE) {
        intent.setPackage(defaultBrowser)
        return intent
    }
    val browser = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo.packageName }
        .distinct()
        .firstOrNull { it != packageName }
    if (browser != null) intent.setPackage(browser)
    else intent.selector = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER).selector
    return intent
}

/** 系统选择器（ResolverActivity）的包名，不能拿来 setPackage。 */
private const val RESOLVER_PACKAGE = "android"
