package com.bsaund.musicbox.sync

import com.bsaund.musicbox.library.Album
import com.bsaund.musicbox.library.Library
import com.bsaund.musicbox.library.RemoteFile
import kotlinx.serialization.Serializable

/** What Brad chose to keep on the phone: whole categories and/or single albums. */
@Serializable
data class KeepSet(
    val categories: Set<String> = emptySet(),
    val albums: Set<String> = emptySet(),
    /** Albums switched off inside a kept category. */
    val excluded: Set<String> = emptySet(),
) {
    fun keeps(album: Album): Boolean =
        album.id !in excluded && (album.id in albums || album.category in categories)

    fun toggleAlbum(album: Album): KeepSet =
        if (keeps(album)) {
            val withoutAlbum = copy(albums = albums - album.id)
            if (withoutAlbum.keeps(album)) withoutAlbum.copy(excluded = excluded + album.id) else withoutAlbum
        } else {
            copy(albums = albums + album.id, excluded = excluded - album.id)
        }

    fun toggleCategory(category: String, library: Library): KeepSet {
        val inCat = library.inCategory(category).map { it.id }.toSet()
        return if (category in categories) {
            copy(categories = categories - category, excluded = excluded - inCat, albums = albums - inCat)
        } else {
            copy(categories = categories + category, excluded = excluded - inCat)
        }
    }
}

/** A file already on the phone, as recorded in the local manifest. */
@Serializable
data class LocalEntry(val size: Long, val contentHash: String? = null)

data class SyncPlan(
    val downloads: List<RemoteFile>,
    val deletes: List<String>,
    /** Size of everything that should be on the phone once synced (music + covers). */
    val wantedBytes: Long,
    val downloadBytes: Long,
) {
    val isDone get() = downloads.isEmpty() && deletes.isEmpty()
}

object SyncPlanner {
    /**
     * Music files of kept albums, plus every album's cover (small, so the binder has art),
     * compared against what's on the phone. A file is fetched again when Dropbox's
     * content hash or size differs from the copy on the phone.
     */
    fun plan(library: Library, keep: KeepSet, local: Map<String, LocalEntry>): SyncPlan {
        val wanted = LinkedHashMap<String, RemoteFile>()
        for (album in library.albums) {
            album.cover?.let { wanted[it.path] = it }
        }
        for (album in library.albums.filter(keep::keeps)) {
            for (t in album.tracks) wanted[t.path] = RemoteFile(t.path, t.size, t.contentHash)
        }
        val downloads = wanted.values.filter { f ->
            val have = local[f.path]
            have == null || have.size != f.size ||
                (have.contentHash != null && f.contentHash != null && have.contentHash != f.contentHash)
        }
        val deletes = local.keys.filter { it !in wanted }.sorted()
        return SyncPlan(downloads, deletes, wanted.values.sumOf { it.size }, downloads.sumOf { it.size })
    }

    /** Bytes the keep set needs for music alone (for the size meter while choosing). */
    fun keptMusicBytes(library: Library, keep: KeepSet): Long =
        library.albums.filter(keep::keeps).sumOf { it.size }
}
