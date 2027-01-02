package com.bsaund.musicbox

import android.Manifest
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bsaund.musicbox.playback.PlaybackService
import com.bsaund.musicbox.sync.SyncScheduler
import com.bsaund.musicbox.ui.MusicBoxUi
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val controller = mutableStateOf<MediaController?>(null)
    private var controllerFuture: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent { MusicBoxUi(MusicApp.of(this), controller.value, this) }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({ controller.value = runCatching { future.get() }.getOrNull() }, ContextCompat.getMainExecutor(this))
        MusicApp.of(this).box.start()
    }

    override fun onResume() {
        super.onResume()
        val app = MusicApp.of(this)
        if (app.dropbox.finishSignIn()) {
            // First sign-in: read the library, then start copying on Wi-Fi.
            lifecycleScope.launch {
                runCatching { app.library.refresh() }
                SyncScheduler.syncNow(this@MainActivity)
            }
        }
    }

    override fun onStop() {
        MusicApp.of(this).box.stop()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller.value = null
        super.onStop()
    }
}
