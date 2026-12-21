package com.gitmob.app.core.preferences

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gitmob.app.navigation.BottomTab
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.bottomTabDataStore by preferencesDataStore("bottom_tab_preference_store")

/** 底部导航栏的自定义状态：order 是全部可自定义 Tab 的顺序，hidden 是其中被隐藏的。 */
data class BottomTabPreference(
    val isLoaded: Boolean = false,
    val order: List<BottomTab> = BottomTab.customizableTabs,
    val hidden: Set<String> = emptySet(),
) {
    /** 实际渲染的底部栏：可见的可自定义 Tab 保持 order 顺序，设置固定排在最后。 */
    val visible: List<BottomTab> get() = order.filter { it.id !in hidden } + BottomTab.SETTINGS
}

@Singleton
class BottomTabPreferenceStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val orderKey = stringPreferencesKey("bottom_tab_order")
    private val hiddenKey = stringPreferencesKey("bottom_tab_hidden")

    val preference: Flow<BottomTabPreference> = context.bottomTabDataStore.data
        .catch { error ->
            if (error is IOException) {
                Log.e("GitMob-BottomTabs", "读取底部栏设置失败，回退默认值", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            BottomTabPreference(
                isLoaded = true,
                order = normalizeOrder(prefs[orderKey]),
                hidden = normalizeHidden(prefs[hiddenKey], prefs[orderKey]),
            )
        }

    suspend fun setOrder(tabs: List<BottomTab>) {
        context.bottomTabDataStore.edit { it[orderKey] = tabs.joinToString(",") { tab -> tab.id } }
    }

    suspend fun setHidden(ids: Set<String>) {
        context.bottomTabDataStore.edit { it[hiddenKey] = ids.joinToString(",") }
    }
    suspend fun reset() {
        context.bottomTabDataStore.edit { prefs ->
            prefs.remove(orderKey)
            prefs.remove(hiddenKey)
        }
    }}

/** 补齐缺失的 Tab 并去掉未知/重复 id；存储里的顺序就是声明顺序。 */
internal fun normalizeOrder(stored: String?): List<BottomTab> {
    val ordered = stored.orEmpty().split(',')
        .mapNotNull(BottomTab::fromId)
        .filter { it.customizable }
        .distinct()
        .toMutableList()
    BottomTab.customizableTabs.forEach { if (it !in ordered) ordered.add(it) }
    return ordered
}

/** 隐藏集合只保留合法 id，并保证至少 MIN_VISIBLE 个可见 Tab。 */
internal fun normalizeHidden(stored: String?, orderStored: String?): Set<String> {
    val order = normalizeOrder(orderStored)
    val hidden = stored.orEmpty().split(',').map(String::trim).filter { it.isNotEmpty() }
        .mapNotNull { id -> BottomTab.fromId(id)?.takeIf { it.customizable }?.id }
        .toSet()
    val visibleCount = order.count { it.id !in hidden }
    return if (visibleCount >= BottomTab.MIN_VISIBLE) hidden
    else hidden - order.take(BottomTab.MIN_VISIBLE).map { it.id }.toSet()
}
