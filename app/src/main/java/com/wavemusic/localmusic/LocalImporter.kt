package com.wavemusic.localmusic

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.wavemusic.catalog.LocalCatalogProvider
import com.wavemusic.data.db.TrackDao
import com.wavemusic.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Импорт локальных файлов и папок через Storage Access Framework.
 * Файлы не копируются — хранится постоянная ссылка. Обложки сохраняются в filesDir/covers.
 */
class LocalImporter(private val context: Context, private val dao: TrackDao) {
    private val coversDir = File(context.filesDir, "covers").apply { mkdirs() }

    suspend fun importFiles(uris: List<Uri>, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int =
        process(uris, onProgress)

    suspend fun scanFolder(tree: Uri, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int {
        runCatching {
            context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val files = withContext(Dispatchers.IO) { listAudio(tree) }
        return process(files, onProgress)
    }

    /** Возвращает число реально добавленных треков. Уже известные файлы пропускаются без чтения. */
    private suspend fun process(uris: List<Uri>, onProgress: (Int, Int) -> Unit): Int = withContext(Dispatchers.IO) {
        val known = dao.localUris().toHashSet()
        val fresh = uris.filter { it.toString() !in known }
        var added = 0
        fresh.chunked(CHUNK).forEachIndexed { i, chunk ->
            val tracks = chunk.mapNotNull { runCatching { toTrack(it) }.getOrNull() }
            if (tracks.isNotEmpty()) added += dao.insertAll(tracks).count { it != -1L }
            onProgress(minOf((i + 1) * CHUNK, fresh.size), fresh.size)
        }
        added
    }

    private fun listAudio(tree: Uri): List<Uri> {
        val out = mutableListOf<Uri>()
        fun walk(docId: String) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            context.contentResolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_MIME_TYPE),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val mime = c.getString(1) ?: ""
                    when {
                        mime == DocumentsContract.Document.MIME_TYPE_DIR -> walk(id)
                        mime.startsWith("audio/") || mime == "application/ogg" ->
                            out += DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    }
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(tree))
        return out
    }

    private fun toTrack(uri: Uri): Track {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            fun meta(key: Int) = mmr.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            return Track(
                id = UUID.randomUUID().toString(),
                title = meta(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?: displayName(uri)?.substringBeforeLast('.') ?: "Без названия",
                artistName = meta(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                albumTitle = meta(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                genre = meta(MediaMetadataRetriever.METADATA_KEY_GENRE),
                year = meta(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull(),
                durationMs = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull(),
                coverUri = mmr.embeddedPicture?.let { saveCover(it) },
                sourceId = LocalCatalogProvider.SOURCE_ID,
                sourceUri = uri.toString(),
                availableOffline = true,
            )
        } finally {
            mmr.release()
        }
    }

    /** Пользовательская обложка из выбранной картинки. Возвращает путь к файлу. */
    fun saveCoverFromUri(uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { saveCover(it) }
    }.getOrNull()

    private fun saveCover(bytes: ByteArray): String? {
        val hash = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        val file = File(coversDir, "$hash.jpg")
        if (file.exists()) return file.absolutePath
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1024) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bmp.recycle()
        return file.absolutePath
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private companion object { const val CHUNK = 50 }
}
