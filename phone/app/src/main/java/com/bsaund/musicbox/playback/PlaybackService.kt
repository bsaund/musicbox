package com.bsaund.musicbox.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionError
import com.bsaund.musicbox.MainActivity
import com.bsaund.musicbox.MusicApp
import com.bsaund.musicbox.usage.UsageTracker
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch

/**
 * Plays music that's on the phone. Media3 gives the lock screen and notification controls,
 * headset buttons, pause when the headset disconnects, and resume after a reboot.
 * Other apps (the Worker voice assistant) can browse and play through this session.
 */
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private lateinit var app: MusicApp
    private lateinit var catalog: MediaCatalog

    override fun onCreate() {
        super.onCreate()
        app = MusicApp.of(this)
        catalog = MediaCatalog(app)
        val player = createPlayer()
        player.addListener(UsageListener(player))
        player.addListener(QueueSaver(player))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, Callback()).setSessionActivity(open).build()
        // Load the library and the search index now, off the main thread, so the first
        // search (a voice assistant's "play X" after a cold start) doesn't pay for it.
        searchExec.submit { catalog.warm() }
    }

    /**
     * Today: always this phone. Step 2 puts a MopidyPlayer (the music box) next to this
     * behind a switching player, so the lock screen and buttons drive whichever is chosen.
     */
    private fun createPlayer(): Player = ExoPlayer.Builder(this)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        searchExec.shutdown()
        session?.let {
            app.queueStore.save(it.player)
            it.player.release()
            it.release()
        }
        session = null
        super.onDestroy()
    }

    private val searchExec = com.google.common.util.concurrent.MoreExecutors.listeningDecorator(
        java.util.concurrent.Executors.newSingleThreadExecutor(),
    )
    private class CachedSearch(val query: String, val atMs: Long, val items: List<MediaItem>)
    @Volatile private var lastSearch: CachedSearch? = null

    /** The same query within 10 s reuses the answer (search() then getSearchResult()). */
    private fun searchCached(query: String): List<MediaItem> {
        val now = android.os.SystemClock.elapsedRealtime()
        lastSearch?.let { if (it.query == query && now - it.atMs < 10_000) return it.items }
        return catalog.search(query).also { lastSearch = CachedSearch(query, now, it) }
    }

    private inner class Callback : MediaLibrarySession.Callback {
        /**
         * Grant the library commands (browse and search) explicitly: the default here left out
         * search, so the Worker voice assistant's search() never got an answer (2027-01-01).
         */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS)
                .build()

        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(catalog.root(), params))

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            catalog.item(mediaId)?.let { LibraryResult.ofItem(it, null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE),
        )

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
            page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val all = catalog.children(parentId)
            val from = (page.toLong() * pageSize).coerceAtMost(all.size.toLong()).toInt()
            val to = (from + pageSize).coerceAtMost(all.size)
            return Futures.immediateFuture(LibraryResult.ofItemList(all.subList(from, to), params))
        }

        /**
         * Whole-library search for other apps (the Worker voice assistant checks what's on the phone).
         * Runs off the main thread (it blocked the session for 14 s on 2027-01-01) and keeps the last
         * answer, because search() and getSearchResult() arrive back to back for the same query.
         */
        override fun onSearch(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = Futures.transform(
            searchExec.submit<List<MediaItem>> { searchCached(query) },
            { items ->
                session.notifySearchResultChanged(browser, query, items.size, params)
                LibraryResult.ofVoid()
            },
            androidx.core.content.ContextCompat.getMainExecutor(this@PlaybackService),
        )

        override fun onGetSearchResult(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
            page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = searchExec.submit<LibraryResult<ImmutableList<MediaItem>>> {
            val all = searchCached(query)
            val from = (page.toLong() * pageSize).coerceAtMost(all.size.toLong()).toInt()
            val to = (from + pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(all.subList(from, to), params)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(catalog.resolve(mediaItems, -1, 0).mediaItems.toMutableList())

        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
            startIndex: Int, startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> =
            Futures.immediateFuture(catalog.resolve(mediaItems, startIndex, startPositionMs))

        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaItemsWithStartPosition> = Futures.immediateFuture(catalog.resumption())
    }

    /** Feeds the usage log: starts, ends, skips, pauses. */
    private inner class UsageListener(private val player: Player) : Player.Listener {
        private val tracker = UsageTracker({ e -> app.scope.launch { app.usage.dao().insert(e) } })
        private fun now() = System.currentTimeMillis()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val current = tracker.currentTrack
            if (current != null && current != mediaItem?.mediaId) tracker.left(current, 0, natural = false, now = now())
            if (mediaItem != null && player.playWhenReady) tracker.started(mediaItem.mediaId, now())
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            val old = oldPosition.mediaItem ?: return
            if (old.mediaId != newPosition.mediaItem?.mediaId) {
                tracker.left(old.mediaId, oldPosition.positionMs, reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION, now())
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            val id = player.currentMediaItem?.mediaId ?: return
            if (state == Player.STATE_READY) tracker.durationKnown(id, player.duration)
            if (state == Player.STATE_ENDED) tracker.left(id, player.currentPosition, natural = true, now = now())
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val id = player.currentMediaItem?.mediaId
            if (isPlaying && id != null && tracker.currentTrack != id) tracker.started(id, now())
        }

        // Pause/resume = someone (or a headset disconnect) paused it; buffering stalls don't count.
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (player.playbackState != Player.STATE_ENDED) tracker.playingChanged(playWhenReady, player.currentPosition, now())
        }
    }

    /** Saves the queue and position so play resumes where it stopped. */
    private inner class QueueSaver(private val player: Player) : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_TIMELINE_CHANGED)) {
                app.queueStore.save(player)
            }
        }
    }
}
