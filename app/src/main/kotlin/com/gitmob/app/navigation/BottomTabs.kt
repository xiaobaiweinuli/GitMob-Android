package com.gitmob.app.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import com.gitmob.app.R

/**
 * 底部导航栏的 Tab。SETTINGS 固定显示在末尾（隐藏它就再也进不了设置），
 * 其余 Tab 的顺序与显隐由用户在「设置 → 底部导航栏」里自定义。
 */
enum class BottomTab(
    val id: String,
    val route: Route,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val customizable: Boolean = true,
) {
    HOME("home", HomeRoute, R.string.nav_tab_home, Icons.Default.Home),
    REPOS("repos", ReposRoute, R.string.common_repository, Icons.Default.Storage),
    STARS("stars", StarsRoute, R.string.nav_tab_stars, Icons.Default.Star),
    GIST("gist", GistRoute, R.string.nav_tab_gist, Icons.Default.Code),
    TRENDING("trending", TrendingRoute, R.string.nav_tab_trending, Icons.AutoMirrored.Filled.TrendingUp),
    SETTINGS("settings", SettingsRoute, R.string.nav_tab_settings, Icons.Default.Settings, customizable = false);

    companion object {
        fun fromId(id: String): BottomTab? = entries.firstOrNull { it.id == id }

        /** 可自定义顺序与显隐的 Tab，默认顺序即声明顺序。 */
        val customizableTabs: List<BottomTab> = entries.filter { it.customizable }

        /** 默认底部栏：全部 Tab。 */
        val defaultVisible: List<BottomTab> = entries.toList()

        /** 至少保留这么多个可见的可自定义 Tab，避免底部栏只剩「设置」。 */
        const val MIN_VISIBLE = 2
    }
}

/** 当前生效的底部 Tab（含固定的设置）。测试里不提供时用默认全部 Tab。 */
internal val LocalBottomTabs = compositionLocalOf { BottomTab.defaultVisible }
