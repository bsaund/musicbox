package com.bsaund.musicbox.library

import kotlinx.serialization.Serializable

/** A file in Dropbox's /Music folder. [path] is relative to /Music, e.g. "Pop/Queen/Greatest Hits/01 Bohemian Rhapsody.mp3". */
@Serializable
data class RemoteFile(
    val path: String,
    val size: Long,
    val contentHash: String? = null,
)

@Serializable
data class Track(
    /** Relative to /Music; also the Media3 media id. */
    val path: String,
    val title: String,
    val disc: Int,
    val number: Int?,
    val size: Long,
    val contentHash: String? = null,
)

@Serializable
data class Album(
    /** The album's folder relative to /Music. For multi-disc sets kept as sibling folders
     * ("X [Disc 1]", "X [Disc 2]") it is the shared parent plus the base name. */
    val id: String,
    val category: String,
    /** Folders between the category and the album, joined with " / "; "" if none. */
    val band: String,
    val title: String,
    /** In the box's play order: by disc, then by file name (the box sorts file names). */
    val tracks: List<Track>,
    /** The real folders holding this album's files (one per disc). */
    val folders: List<String>,
    /** Booklet barcode numbers for this album's folders (one per disc). */
    val barcodes: List<Int>,
    val cover: RemoteFile? = null,
) {
    val size: Long get() = tracks.sumOf { it.size }
}

@Serializable
data class Library(
    val albums: List<Album>,
    /** Present categories, in booklet order. */
    val categories: List<String>,
) {
    private val byId by lazy { albums.associateBy { it.id } }
    private val byTrack by lazy { albums.flatMap { a -> a.tracks.map { it.path to a } }.toMap() }

    fun album(id: String): Album? = byId[id]
    fun albumOfTrack(path: String): Album? = byTrack[path]
    fun track(path: String): Track? = byTrack[path]?.tracks?.firstOrNull { it.path == path }
    fun inCategory(category: String): List<Album> = albums.filter { it.category == category }
}
