package com.gitmob.app.core.preferences

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.linkHandlingDataStore by preferencesDataStore("link_handling_preference_store")

/**
 * 「GitHub 链接用 GitMob 打开」的引导状态。
 * 只记录「引导弹窗还要不要再弹」——系统里的域名批准状态无法由应用写入，每次都现读。
 */
@Singleton
class LinkHandlingPreferenceStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val promptDismissedKey = booleanPreferencesKey("prompt_dismissed")

    val promptDismissed: Flow<Boolean> = context.linkHandlingDataStore.data
        .catch { error ->
            if (error is IOException) {
                Log.e("GitMob-LinkHandling", "读取链接处理偏好失败，回退默认值", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs -> prefs[promptDismissedKey] ?: false }

    suspend fun dismissPrompt() {
        context.linkHandlingDataStore.edit { it[promptDismissedKey] = true }
    }

    suspend fun resetPrompt() {
        context.linkHandlingDataStore.edit { it.remove(promptDismissedKey) }
    }
}
