package com.wavemusic.data.net

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.wavemusic.WaveApp
import com.wavemusic.data.model.Download
import com.wavemusic.data.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

const val DOWNLOAD_CHANNEL = "downloads"

/** Прогресс загрузок для интерфейса: id трека → процент (0 — в очереди). */
object DownloadStatus {
    val progress = MutableStateFlow<Map<String, Int>>(emptyMap())
    fun set(id: String, p: Int) = progress.update { it + (id to p) }
    fun clear(id: String) = progress.update { it - id }
}

/** Очередь скачивания на WorkManager: продолжается при закрытом приложении и ждёт нужную сеть. */
object Downloads {
    fun createChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(DOWNLOAD_CHANNEL, "Загрузки", NotificationManager.IMPORTANCE_LOW))
    }

    fun enqueue(ctx: Context, tracks: List<Track>, wifiOnly: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        for (t in tracks) {
            DownloadStatus.set(t.id, 0)
            val req = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf("id" to t.id, "title" to t.title))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag("download")
                .build()
            wm.enqueueUniqueWork("dl:${t.id}", ExistingWorkPolicy.KEEP, req)
        }
    }

    fun cancel(ctx: Context, id: String) {
        WorkManager.getInstance(ctx).cancelUniqueWork("dl:$id")
        DownloadStatus.clear(id)
    }

    fun cancelAll(ctx: Context) {
        WorkManager.getInstance(ctx).cancelAllWorkByTag("download")
        DownloadStatus.progress.value = emptyMap()
    }
}

class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as WaveApp
        val id = inputData.getString("id") ?: return Result.failure()
        val title = inputData.getString("title") ?: "Трек"
        val sid = id.removePrefix(SERVER_PREFIX)
        val dest = File(applicationContext.filesDir, "downloads/$sid.bin")
        var willRetry = false
        try {
            if (app.serverStore.session.value == null) return Result.failure()
            if (!dest.exists()) {
                // из фона на Android 12+ запуск foreground-службы может быть запрещён — тогда качаем без уведомления
                runCatching { setForeground(foreground(title)) }
                app.serverClient.download(sid, dest) { p -> DownloadStatus.set(id, p) }
            }
            app.db.downloadDao().upsert(Download(id, dest.absolutePath, dest.length(), "DONE"))
            app.db.trackDao().setOffline(id, true)
            return Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            val hopeless = e.code in 400..499 && e.code != 408 && e.code != 429
            if (hopeless || runAttemptCount >= 5) return Result.failure()
            willRetry = true
            return Result.retry()
        } catch (e: IOException) {
            if (runAttemptCount >= 5) return Result.failure()
            willRetry = true
            return Result.retry()
        } finally {
            if (willRetry) DownloadStatus.set(id, 0) else DownloadStatus.clear(id)
        }
    }

    private fun foreground(title: String): ForegroundInfo {
        val n = NotificationCompat.Builder(applicationContext, DOWNLOAD_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Wave Music: скачивание")
            .setContentText(title)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(4242, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(4242, n)
    }
}
