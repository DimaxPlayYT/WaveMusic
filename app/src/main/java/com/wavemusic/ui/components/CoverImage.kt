package com.wavemusic.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object CoverCache {
    private val cache = LruCache<String, ImageBitmap>(80)
    private const val REMOTE = "wave-server-cover:"
    private const val REMOTE_ARTIST = "wave-server-artist:"

    /** Загрузчик фото исполнителей: «id:версия» → файл. */
    var remoteArtist: (suspend (String) -> java.io.File?)? = null

    fun clear() { cache.evictAll() }

    /** Загрузчик обложек сервера (задаётся в WaveApp): id трека → файл в кэше. */
    var remote: (suspend (String) -> java.io.File?)? = null

    suspend fun load(path: String): ImageBitmap? {
        cache.get(path)?.let { return it }
        val file: java.io.File? =
            when {
                path.startsWith(REMOTE_ARTIST) -> remoteArtist?.invoke(path.removePrefix(REMOTE_ARTIST))
                path.startsWith(REMOTE) -> remote?.invoke(path.removePrefix(REMOTE))
                else -> java.io.File(path)
            }
        if (file == null) return null
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                var s = 1
                while (bounds.outWidth / (s * 2) >= 400) s *= 2
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
            }.getOrNull()
        }
        if (bmp != null) cache.put(path, bmp)
        return bmp
    }
}

@Composable
fun CoverImage(path: String?, size: Dp, radius: Dp = 8.dp, modifier: Modifier = Modifier) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = if (path == null) null else CoverCache.load(path)
    }
    Box(
        modifier.size(size).clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.MusicNote, null, Modifier.size(size / 2), tint = MaterialTheme.colorScheme.primary)
    }
}

/** Размытая обложка как фон полноэкранного плеера (настоящее размытие — на Android 12+). */
@Composable
fun AmbientBackdrop(path: String?, modifier: Modifier = Modifier) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = if (path == null) null else CoverCache.load(path)
    }
    val b = bmp
    if (b != null) Image(b, null, modifier.blur(70.dp).alpha(0.5f), contentScale = ContentScale.Crop)
}

/** Обложка, заполняющая всё доступное место (полноэкранный плеер). */
@Composable
fun CoverImageFill(path: String?, radius: Dp, modifier: Modifier = Modifier) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = if (path == null) null else CoverCache.load(path)
    }
    Box(
        modifier.clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.MusicNote, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
    }
}
