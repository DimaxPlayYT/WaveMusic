package com.wavemusic.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.waveDataStore by preferencesDataStore(name = "wave_settings")

/** Папки, выбранные пользователем для сканирования (для повторного сканирования). */
class FolderStore(private val context: Context) {
    private val key = stringSetPreferencesKey("scan_folders")
    val folders: Flow<Set<String>> = context.waveDataStore.data.map { it[key] ?: emptySet() }

    suspend fun add(uri: String) {
        context.waveDataStore.edit { it[key] = (it[key] ?: emptySet()) + uri }
    }
}
