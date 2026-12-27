package com.wavemusic.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "wave_prefs")

enum class ThemeMode(val label: String) { System("Системная"), Light("Светлая"), Dark("Тёмная") }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.Dark,
    val amoled: Boolean = true,
    val accentIndex: Int = 0,
    val displayName: String = "",
    val defaultMood: Int = 1,
    val crossfade: Int = 0,
    val streamRate: Int = 0,
    val searchHistory: List<String> = emptyList(),
    val eqEnabled: Boolean = false,
    val eqLevels: List<Int> = emptyList(),
    val wifiOnlyDownloads: Boolean = true,
    val autoDownloadLikes: Boolean = false,
)

/** Настройки приложения (тема, имя, эквалайзер, история поиска). */
class SettingsStore(private val context: Context) {
    private val kTheme = stringPreferencesKey("theme")
    private val kAmoled = booleanPreferencesKey("amoled")
    private val kAccent = intPreferencesKey("accent")
    private val kName = stringPreferencesKey("display_name")
    private val kMood = intPreferencesKey("default_mood")
    private val kFade = intPreferencesKey("crossfade_seconds")
    private val kRate = intPreferencesKey("stream_kbps")
    private val kHistory = stringPreferencesKey("search_history")
    private val kEqOn = booleanPreferencesKey("eq_on")
    private val kEqLevels = stringPreferencesKey("eq_levels")
    private val kWifiOnly = booleanPreferencesKey("wifi_only_downloads")
    private val kAutoLikes = booleanPreferencesKey("auto_download_likes")

    val flow: Flow<AppSettings> = context.settingsDataStore.data.map { p ->
        AppSettings(
            themeMode = runCatching { ThemeMode.valueOf(p[kTheme] ?: "Dark") }.getOrDefault(ThemeMode.Dark),
            amoled = p[kAmoled] ?: true,
            accentIndex = p[kAccent] ?: 0,
            displayName = p[kName] ?: "",
            defaultMood = p[kMood] ?: 1,
            crossfade = (p[kFade] ?: 0).coerceIn(0, 8),
            streamRate = (p[kRate] ?: 0).takeIf { it == 128 || it == 192 } ?: 0,
            searchHistory = (p[kHistory] ?: "").split('\n').filter { it.isNotBlank() },
            eqEnabled = p[kEqOn] ?: false,
            eqLevels = (p[kEqLevels] ?: "").split(',').mapNotNull { it.trim().toIntOrNull() },
            wifiOnlyDownloads = p[kWifiOnly] ?: true,
            autoDownloadLikes = p[kAutoLikes] ?: false,
        )
    }

    suspend fun setTheme(m: ThemeMode) { context.settingsDataStore.edit { it[kTheme] = m.name } }
    suspend fun setAmoled(v: Boolean) { context.settingsDataStore.edit { it[kAmoled] = v } }
    suspend fun setAccent(i: Int) { context.settingsDataStore.edit { it[kAccent] = i } }
    suspend fun setName(n: String) { context.settingsDataStore.edit { it[kName] = n.trim() } }
    suspend fun setFade(seconds: Int) { context.settingsDataStore.edit { it[kFade] = seconds } }
    suspend fun setRate(kbps: Int) { context.settingsDataStore.edit { it[kRate] = kbps } }
    suspend fun setMood(i: Int) { context.settingsDataStore.edit { it[kMood] = i } }
    suspend fun setEq(enabled: Boolean, levels: List<Int>) {
        context.settingsDataStore.edit { it[kEqOn] = enabled; it[kEqLevels] = levels.joinToString(",") }
    }

    suspend fun setWifiOnly(v: Boolean) { context.settingsDataStore.edit { it[kWifiOnly] = v } }
    suspend fun setAutoDownloadLikes(v: Boolean) { context.settingsDataStore.edit { it[kAutoLikes] = v } }

    suspend fun addSearch(q: String) {
        val query = q.trim()
        if (query.length < 2) return
        context.settingsDataStore.edit { p ->
            val cur = (p[kHistory] ?: "").split('\n').filter { it.isNotBlank() && !it.equals(query, ignoreCase = true) }
            p[kHistory] = (listOf(query) + cur).take(10).joinToString("\n")
        }
    }

    suspend fun clearSearchHistory() { context.settingsDataStore.edit { it.remove(kHistory) } }
}
