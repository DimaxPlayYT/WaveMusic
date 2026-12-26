package com.wavemusic.player

import android.media.audiofx.Equalizer
import kotlinx.coroutines.flow.MutableStateFlow

data class EqConfig(val enabled: Boolean = false, val levels: List<Int> = emptyList())
data class EqInfo(val centerFreqsHz: List<Int>, val minLevel: Int, val maxLevel: Int, val presets: List<String>)

/**
 * Эквалайзер Android (AudioEffect) на аудиосессии плеера. Работает, пока поддерживается устройством:
 * если производитель не даёт эффект, info останется null и интерфейс скажет об этом.
 */
object AudioFx {
    val desired = MutableStateFlow(EqConfig())
    val info = MutableStateFlow<EqInfo?>(null)
    private var eq: Equalizer? = null

    @Synchronized
    fun attach(sessionId: Int) {
        runCatching { eq?.release() }
        eq = null
        info.value = null
        if (sessionId == 0) return
        try {
            val e = Equalizer(0, sessionId)
            val range = e.bandLevelRange
            eq = e
            info.value = EqInfo(
                centerFreqsHz = (0 until e.numberOfBands.toInt()).map { e.getCenterFreq(it.toShort()) / 1000 },
                minLevel = range[0].toInt(),
                maxLevel = range[1].toInt(),
                presets = (0 until e.numberOfPresets.toInt()).map { e.getPresetName(it.toShort()) },
            )
            apply(desired.value)
        } catch (t: Throwable) {
            eq = null
            info.value = null
        }
    }

    @Synchronized
    fun apply(cfg: EqConfig) {
        val e = eq ?: return
        runCatching {
            val range = e.bandLevelRange
            cfg.levels.forEachIndexed { i, level ->
                if (i < e.numberOfBands) e.setBandLevel(i.toShort(), level.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
            }
            e.setEnabled(cfg.enabled)
        }
    }

    /** Применяет пресет устройства и возвращает полученные уровни полос. */
    @Synchronized
    fun usePreset(index: Int): List<Int> {
        val e = eq ?: return emptyList()
        runCatching { e.usePreset(index.toShort()) }
        return runCatching { (0 until e.numberOfBands.toInt()).map { e.getBandLevel(it.toShort()).toInt() } }.getOrDefault(emptyList())
    }

    @Synchronized
    fun currentLevels(): List<Int> {
        val e = eq ?: return emptyList()
        return runCatching { (0 until e.numberOfBands.toInt()).map { e.getBandLevel(it.toShort()).toInt() } }.getOrDefault(emptyList())
    }
}
