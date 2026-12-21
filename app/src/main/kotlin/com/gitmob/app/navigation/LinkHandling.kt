package com.gitmob.app.navigation

import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** 被 GitMob 接管的域名，和 AndroidManifest 里的 intent-filter 保持一致。 */
internal val MANAGED_LINK_HOSTS = listOf("github.com", "gist.github.com")

enum class LinkHandlingState {
    /** Android 11 及以下没有 per-domain 用户批准，只能在「默认打开」里手动选。 */
    UNSUPPORTED,
    APPROVED,
    NOT_APPROVED,
    /** 系统尚未记录状态（刚装完、还没触发验证）。 */
    UNKNOWN,
}

/**
 * 读取某个域名当前是否已由用户批准给本应用。只读 —— 写入那个开关是 system-only 接口，
 * 应用无法代劳，只能把用户送到系统的「打开支持的链接」页。
 */
internal fun Context.linkHandlingState(host: String): LinkHandlingState {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return LinkHandlingState.UNSUPPORTED
    val manager = getSystemService(DomainVerificationManager::class.java)
        ?: return LinkHandlingState.UNSUPPORTED
    val userState = runCatching { manager.getDomainVerificationUserState(packageName) }.getOrNull()
        ?: return LinkHandlingState.UNKNOWN
    return userState.stateOf(host)
}

internal fun Context.allLinksApproved(): Boolean =
    MANAGED_LINK_HOSTS.all { linkHandlingState(it) == LinkHandlingState.APPROVED }

private fun DomainVerificationUserState.stateOf(host: String): LinkHandlingState {
    if (!isLinkHandlingAllowed) return LinkHandlingState.NOT_APPROVED
    return when (hostToStateMap[host]) {
        DomainVerificationUserState.DOMAIN_STATE_SELECTED,
        DomainVerificationUserState.DOMAIN_STATE_VERIFIED,
        -> LinkHandlingState.APPROVED
        DomainVerificationUserState.DOMAIN_STATE_NONE -> LinkHandlingState.NOT_APPROVED
        else -> LinkHandlingState.UNKNOWN
    }
}

/** 跳到系统的「打开支持的链接」页；开关本身仍要用户拨。 */
internal fun Context.openSupportedLinkSettings() {
    val data = Uri.parse("package:$packageName")
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, data)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, data)
    }
    runCatching { startActivity(intent) }
}
