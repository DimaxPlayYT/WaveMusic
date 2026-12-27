package com.wavemusic

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import com.wavemusic.ui.WaveRoot
import com.wavemusic.ui.theme.WaveTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class MainActivity : ComponentActivity() {
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* без уведомления музыка всё равно играет */ }

    override fun onStop() {
        (application as WaveApp).player.checkpoint()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

        val store = (application as WaveApp).settings
        // читаем тему до первого кадра, чтобы не было вспышки неверной темы
        val initial = runBlocking { store.flow.first() }
        setContent {
            val settings by store.flow.collectAsState(initial)
            WaveTheme(settings) { WaveRoot() }
        }
    }
}
