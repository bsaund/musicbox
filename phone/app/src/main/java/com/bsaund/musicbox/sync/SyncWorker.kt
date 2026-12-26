package com.bsaund.musicbox.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.bsaund.musicbox.MusicApp
import com.bsaund.musicbox.R
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

/**
 * Copies the chosen albums' original files from Dropbox to the phone, on Wi-Fi only
 * (cell data costs money). Re-plans when the choices change mid-sync,
 * stops the moment the network becomes metered, and keeps 1 GB of the phone free.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = MusicApp.of(context)

    override suspend fun doWork(): Result = app.syncLock.withLock { sync() }

    private suspend fun sync(): Result {
        if (!app.dropbox.signedIn.value) return Result.failure(workDataOf(KEY_MESSAGE to "Not signed in to Dropbox"))
        tryForeground("Checking Dropbox…")
        val library = try {
            app.library.refresh()
        } catch (e: Exception) {
            Log.w(TAG, "library refresh failed", e)
            app.library.library.value ?: return Result.retry()
        }
        var failures = 0
        replan@ while (true) {
            val keep = app.keepStore.keep.value
            val plan = SyncPlanner.plan(library, keep, app.localStore.entries.value)
            app.localStore.remove(plan.deletes)
            if (plan.downloads.isEmpty()) break
            var doneBytes = 0L
            for ((i, f) in plan.downloads.withIndex()) {
                if (isStopped) return Result.retry()
                if (metered()) return Result.retry()
                if (app.keepStore.keep.value != keep) continue@replan
                if (app.localStore.freeBytes() - f.size < RESERVE_BYTES) {
                    app.localStore.flush()
                    return Result.failure(workDataOf(KEY_MESSAGE to "Phone almost full: stopped with 1 GB left"))
                }
                try {
                    app.dropbox.download(f.path, app.localStore.fileFor(f.path))
                    app.localStore.put(f.path, LocalEntry(f.size, f.contentHash), flush = i % 20 == 19)
                } catch (e: Exception) {
                    failures++
                    Log.w(TAG, "download failed: ${f.path}", e)
                }
                doneBytes += f.size
                setProgress(workDataOf(KEY_DONE to doneBytes, KEY_TOTAL to plan.downloadBytes, KEY_FILE to f.path))
                if (i % 10 == 0) tryForeground("Copying music: ${mb(doneBytes)} of ${mb(plan.downloadBytes)}")
            }
            app.localStore.flush()
            if (failures > 0) return Result.retry()
        }
        app.localStore.flush()
        return Result.success()
    }

    private fun metered(): Boolean =
        (applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered

    /** A visible notification lets a long copy run past WorkManager's 10 minutes. Not allowed from the background on newer Android; then it just runs in slices. */
    private suspend fun tryForeground(text: String) {
        try {
            setForeground(foregroundInfo(text))
        } catch (e: Exception) {
            Log.i(TAG, "no foreground: ${e.message}")
        }
    }

    private fun foregroundInfo(text: String): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Copying music", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Music Box")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIFICATION_ID, n)
    }

    companion object {
        const val TAG = "SyncWorker"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_FILE = "file"
        const val KEY_MESSAGE = "message"
        const val RESERVE_BYTES = 1L shl 30
        private const val CHANNEL = "sync"
        private const val NOTIFICATION_ID = 7
        fun mb(bytes: Long) = if (bytes >= 1L shl 30) "%.1f GB".format(bytes / 1e9) else "${bytes / 1_000_000} MB"
    }
}

object SyncScheduler {
    const val NOW = "sync-now"
    private const val DAILY = "sync-daily"
    private val wifi = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()

    /** Copy now if on Wi-Fi, else as soon as Wi-Fi is back. */
    fun syncNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(wifi).build(),
        )
    }

    /** Pick up new or changed music once a day, on Wi-Fi while charging. */
    fun scheduleDaily(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            DAILY, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS).setConstraints(constraints).build(),
        )
    }
}
