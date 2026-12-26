package com.wavemusic.data.net

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ServerSession(val url: String, val token: String, val username: String, val isAdmin: Boolean = false)

/** Адрес сервера и токен входа. Токен хранится в зашифрованном хранилище Android (Keystore). */
class ServerStore(context: Context) {
    private val prefs: SharedPreferences = try {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "wave_server_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        context.getSharedPreferences("wave_server_plain", Context.MODE_PRIVATE)
    }

    private val _session = MutableStateFlow(read())
    val session: StateFlow<ServerSession?> = _session.asStateFlow()

    val url: String? get() = prefs.getString("url", null)
    val token: String? get() = prefs.getString("token", null)
    val lastUsername: String get() = prefs.getString("username", "") ?: ""

    fun save(url: String, token: String, username: String, isAdmin: Boolean) {
        prefs.edit().putString("url", url).putString("token", token).putString("username", username)
            .putBoolean("admin", isAdmin).apply()
        _session.value = ServerSession(url, token, username, isAdmin)
    }

    fun setAdmin(isAdmin: Boolean) {
        val cur = _session.value ?: return
        prefs.edit().putBoolean("admin", isAdmin).apply()
        _session.value = cur.copy(isAdmin = isAdmin)
    }

    /** Выход или истёкшая сессия: токен удаляется, адрес и имя остаются для удобства входа. */
    fun expire() {
        prefs.edit().remove("token").apply()
        _session.value = null
    }

    private fun read(): ServerSession? {
        val u = prefs.getString("url", null)
        val t = prefs.getString("token", null)
        val n = prefs.getString("username", null)
        return if (u != null && t != null && n != null) ServerSession(u, t, n, prefs.getBoolean("admin", false)) else null
    }
}
