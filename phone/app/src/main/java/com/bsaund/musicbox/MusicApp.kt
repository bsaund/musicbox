package com.bsaund.musicbox

import android.app.Application
import android.content.Context
import com.bsaund.musicbox.dropbox.DropboxAccount
import com.bsaund.musicbox.library.LibraryRepository
import com.bsaund.musicbox.playback.QueueStore
import com.bsaund.musicbox.sync.KeepStore
import com.bsaund.musicbox.sync.LocalStore
import com.bsaund.musicbox.sync.SyncScheduler
import com.bsaund.musicbox.usage.UsageDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex

/** Holds the app's long-lived pieces; reach it with MusicApp.of(context). */
class MusicApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val dropbox by lazy { DropboxAccount(this) }
    val localStore by lazy { LocalStore(this) }
    val keepStore by lazy { KeepStore(this) }
    val library by lazy { LibraryRepository(this) }
    val usage by lazy { UsageDb.open(this) }
    val queueStore by lazy { QueueStore(this) }
    /** Remote for the Pi music box; runs only while the app is on screen. */
    val box by lazy { com.bsaund.musicbox.box.MusicBoxRemote(this, scope) }

    /** Only one sync (manual or daily) touches the files at a time. */
    val syncLock = Mutex()

    override fun onCreate() {
        super.onCreate()
        SyncScheduler.scheduleDaily(this)
    }

    companion object {
        fun of(context: Context): MusicApp = context.applicationContext as MusicApp
    }
}
