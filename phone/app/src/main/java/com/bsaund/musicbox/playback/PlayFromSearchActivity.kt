package com.bsaund.musicbox.playback

import android.app.SearchManager
import android.content.ComponentName
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bsaund.musicbox.MusicApp

/**
 * "Play Juno": Android's MEDIA_PLAY_FROM_SEARCH, sent by voice assistants (including the
 * Worker app). Invisible; hands the query to the playback service and closes.
 * An empty query means "play music": resume where it stopped.
 */
class PlayFromSearchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val query = listOf(
            intent.getStringExtra(SearchManager.QUERY),
            intent.getStringExtra(MediaStore.EXTRA_MEDIA_TITLE),
            intent.getStringExtra(MediaStore.EXTRA_MEDIA_ALBUM),
            intent.getStringExtra(MediaStore.EXTRA_MEDIA_ARTIST),
        ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
        if (query.isNotBlank()) {
            // Say why nothing plays instead of failing silently.
            val catalog = MediaCatalog(MusicApp.of(this))
            val playable = catalog.resolve(listOf(MediaItem.Builder().setMediaId("search")
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(query).build()).build()), 0, 0).mediaItems
            if (playable.isEmpty()) {
                val best = catalog.search(query, limit = 1).firstOrNull()?.mediaMetadata
                val msg = if (best != null) "\"${best.albumTitle ?: best.title}\" isn't on the phone yet" else "No music matches \"$query\""
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                finish()
                return
            }
        }
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        future.addListener({
            val controller = runCatching { future.get() }.getOrNull()
            if (controller == null) {
                finish()
                return@addListener
            }
            val request = MediaItem.Builder().setMediaId("search")
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(query).build()).build()
            controller.setMediaItems(listOf(request))
            controller.prepare()
            controller.play()
            window.decorView.postDelayed({
                controller.release()
                finish()
            }, 1500)
        }, ContextCompat.getMainExecutor(this))
    }
}
