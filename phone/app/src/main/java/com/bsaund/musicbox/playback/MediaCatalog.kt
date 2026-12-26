package com.bsaund.musicbox.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import com.bsaund.musicbox.MusicApp
import com.bsaund.musicbox.library.Album
import com.bsaund.musicbox.library.Search
import com.bsaund.musicbox.library.Track

/**
 * Maps library entries to playable Media3 items. Only files already on the phone are
 * playable: nothing ever streams. Media ids are track paths relative to /Music;
 * albums are "album:<album id>".
 */
class MediaCatalog(private val app: MusicApp) {
    private val library get() = app.library.library.value
    private val store get() = app.localStore

    fun root(): MediaItem = MediaItem.Builder().setMediaId(ROOT).setMediaMetadata(
        MediaMetadata.Builder().setTitle("Music Box").setIsBrowsable(true).setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build(),
    ).build()

    /** Browsing (other apps, e.g. the Worker voice assistant): albums on the phone, then their tracks. */
    fun children(parentId: String): List<MediaItem> {
        val lib = library ?: return emptyList()
        return when {
            parentId == ROOT -> lib.albums.filter { a -> a.tracks.any { store.has(it.path) } }.map(::albumItem)
            parentId.startsWith(ALBUM) -> lib.album(parentId.removePrefix(ALBUM))?.let(::localTracks).orEmpty()
            else -> emptyList()
        }
    }

    fun item(mediaId: String): MediaItem? {
        val lib = library ?: return null
        if (mediaId == ROOT) return root()
        if (mediaId.startsWith(ALBUM)) return lib.album(mediaId.removePrefix(ALBUM))?.let(::albumItem)
        val album = lib.albumOfTrack(mediaId) ?: return null
        val track = lib.track(mediaId) ?: return null
        return trackItem(track, album)
    }

    /**
     * Turns what a controller asked for into playable items: track ids, album ids, or a
     * search ("play Juno") from voice. Keeps the start where the caller meant it.
     */
    fun resolve(requested: List<MediaItem>, startIndex: Int, startPositionMs: Long): MediaItemsWithStartPosition {
        val lib = library
        if (lib == null) return MediaItemsWithStartPosition(emptyList(), 0, 0)
        val single = requested.singleOrNull()
        val query = single?.requestMetadata?.searchQuery
        if (single != null && query != null) {
            if (query.isBlank()) return resumption()
            val hit = Search.find(lib.albums.filter { a -> a.tracks.any { store.has(it.path) } }, query)
                ?: return MediaItemsWithStartPosition(emptyList(), 0, 0)
            val tracks = hit.album.tracks
            val items = localTracks(hit.album)
            val start = tracks.subList(0, hit.startIndex).count { store.has(it.path) }
            return MediaItemsWithStartPosition(items, start.coerceAtMost(maxOf(0, items.size - 1)), 0)
        }
        val out = mutableListOf<MediaItem>()
        var start = 0
        for ((i, m) in requested.withIndex()) {
            if (i == startIndex) start = out.size
            if (m.mediaId.startsWith(ALBUM)) {
                lib.album(m.mediaId.removePrefix(ALBUM))?.let { out += localTracks(it) }
            } else {
                val album = lib.albumOfTrack(m.mediaId)
                val track = lib.track(m.mediaId)
                if (album != null && track != null && store.has(track.path)) out += trackItem(track, album)
            }
        }
        val idx = if (startIndex < 0) 0 else start.coerceAtMost(maxOf(0, out.size - 1))
        return MediaItemsWithStartPosition(out, idx, if (startIndex < 0) 0 else startPositionMs)
    }

    /** The saved queue, for "resume" after a restart or reboot (and the system's resume card). */
    fun resumption(): MediaItemsWithStartPosition {
        val q = app.queueStore.load() ?: return MediaItemsWithStartPosition(emptyList(), 0, 0)
        val lib = library ?: return MediaItemsWithStartPosition(emptyList(), 0, 0)
        val items = mutableListOf<MediaItem>()
        var start = 0
        for ((i, id) in q.mediaIds.withIndex()) {
            if (i == q.index) start = items.size
            val album = lib.albumOfTrack(id) ?: continue
            val track = lib.track(id) ?: continue
            if (store.has(id)) items += trackItem(track, album)
        }
        return MediaItemsWithStartPosition(items, start.coerceAtMost(maxOf(0, items.size - 1)), q.positionMs)
    }

    fun localTracks(album: Album): List<MediaItem> = album.tracks.filter { store.has(it.path) }.map { trackItem(it, album) }

    fun trackItem(track: Track, album: Album): MediaItem = MediaItem.Builder()
        .setMediaId(track.path)
        .setUri(Uri.fromFile(store.fileFor(track.path)))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(album.band.ifEmpty { album.category })
                .setAlbumTitle(album.title)
                .setTrackNumber(track.number)
                .setDiscNumber(track.disc)
                .setArtworkUri(coverUri(album))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build(),
        ).build()

    private fun albumItem(album: Album): MediaItem = MediaItem.Builder()
        .setMediaId(ALBUM + album.id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(album.title)
                .setArtist(album.band.ifEmpty { album.category })
                .setArtworkUri(coverUri(album))
                .setIsBrowsable(true)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_ALBUM)
                .build(),
        ).build()

    fun coverUri(album: Album): Uri? = album.cover?.path?.takeIf { store.has(it) }?.let { Uri.fromFile(store.fileFor(it)) }

    companion object {
        const val ROOT = "root"
        const val ALBUM = "album:"
    }
}
