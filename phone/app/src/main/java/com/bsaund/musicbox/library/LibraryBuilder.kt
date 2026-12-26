package com.bsaund.musicbox.library

/**
 * Turns the flat Dropbox file list into the binder's category -> band -> album tree.
 *
 * Rules (matching the music box where it matters):
 * - Skips macOS "._" files and anything in a dot-folder.
 * - An album is a folder holding audio files. Its tracks are sorted by file name,
 *   which is the order the box plays them in, so "track 8" means the same on both.
 * - Disc folders ("CD 1", "Disc2") with no audio of their own in the parent are
 *   grouped into the parent album; sibling folders "X [Disc 1]", "X [Disc 2]" are
 *   grouped into one album "X".
 * - Barcodes come from /Music/.barcode_config ({"570": "Kevin's Favorites/Raffi/Bananaphone"}),
 *   matched case-insensitively (Dropbox may not report folder case exactly).
 */
object LibraryBuilder {
    /** The booklet's category order (code/barcode_map.py CATEGORIES), minus Controls. */
    val BOOKLET_ORDER = listOf(
        "Kevin's Favorites", "Pop", "Classical", "Film", "Personal", "Radio",
        "Religious", "Videogame", "z_Extra", "Other",
    )
    val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "flac", "ogg", "opus", "wav")
    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png")

    /** Covers bigger than this are not fetched for every album. */
    const val MAX_COVER_BYTES = 3L * 1024 * 1024

    private val DISC_FOLDER = Regex("""^(?:disc|disk|cd)\s*0*(\d{1,2})$""", RegexOption.IGNORE_CASE)
    private val DISC_SUFFIX = Regex("""^(.*?)[\s\-_]*[\[(]\s*(?:disc|disk|cd)\s*0*(\d{1,2})\s*[\])]\s*$""", RegexOption.IGNORE_CASE)
    private val DISC_PREFIX_FILE = Regex("""^(?:disc|cd)\s*0*(\d{1,2})\s*-\s*""", RegexOption.IGNORE_CASE)
    private val LEADING_NUMBER = Regex("""^(?:[A-Z]?\d{1,2}[-.\s])?(\d{1,3})(?:[\s.\-_]+|$)""")

    fun build(files: List<RemoteFile>, barcodeConfig: Map<Int, String> = emptyMap()): Library {
        val visible = files.filter { f -> f.path.split('/').none { it.startsWith(".") } }
        val audioByFolder = visible.filter { ext(it.path) in AUDIO_EXTENSIONS && it.path.contains('/') }
            .groupBy { parent(it.path) }
        val imagesByFolder = visible.filter { ext(it.path) in IMAGE_EXTENSIONS }.groupBy { parent(it.path) }

        // Album root for each audio folder, plus its disc number.
        data class Placement(val root: String, val title: String?, val disc: Int)
        fun place(folder: String): Placement {
            val name = folder.substringAfterLast('/')
            val par = parent(folder)
            if (folder.contains('/')) {
                DISC_FOLDER.matchEntire(name)?.let { m ->
                    if (par.contains('/') && audioByFolder[par] == null) return Placement(par, null, m.groupValues[1].toInt())
                }
                DISC_SUFFIX.matchEntire(name)?.let { m ->
                    val base = m.groupValues[1].trim()
                    if (base.isNotEmpty()) return Placement("$par/$base", base, m.groupValues[2].toInt())
                }
            }
            return Placement(folder, null, 1)
        }

        val barcodesByFolder = barcodeConfig.entries.groupBy({ it.value.trimEnd('/').lowercase() }, { it.key })

        val grouped = audioByFolder.keys.groupBy { place(it).root }
        val albums = grouped.map { (root, folders) ->
            val sortedFolders = folders.sortedWith(compareBy({ place(it).disc }, { it }))
            val multiDisc = sortedFolders.size > 1
            val tracks = sortedFolders.flatMap { folder ->
                val disc = place(folder).disc
                audioByFolder.getValue(folder).sortedBy { it.path }.map { f -> track(f, if (multiDisc) disc else null) }
            }
            val segments = root.split('/')
            val category = segments.first()
            val title = place(sortedFolders.first()).title ?: segments.last()
            val band = if (segments.size > 2) segments.subList(1, segments.size - 1).joinToString(" / ") else ""
            val covers = (sortedFolders + root + parent(sortedFolders.first())).distinct()
                .flatMap { imagesByFolder[it].orEmpty() }
            Album(
                id = root,
                category = category,
                band = band,
                title = if (segments.size == 1) category else title,
                tracks = tracks,
                folders = sortedFolders,
                barcodes = sortedFolders.flatMap { barcodesByFolder[it.lowercase()].orEmpty() }.sorted(),
                cover = bestCover(covers),
            )
        }.sortedWith(compareBy({ categoryRank(it.category) }, { it.category }, { it.band.lowercase() }, { it.title.lowercase() }))

        val categories = albums.map { it.category }.distinct()
        return Library(albums, categories)
    }

    private fun track(f: RemoteFile, discFromFolder: Int?): Track {
        var name = f.path.substringAfterLast('/').substringBeforeLast('.')
        var disc = discFromFolder ?: 1
        DISC_PREFIX_FILE.find(name)?.let { m ->
            disc = m.groupValues[1].toInt()
            name = name.substring(m.range.last + 1)
        }
        var number: Int? = null
        LEADING_NUMBER.find(name)?.let { m ->
            number = m.groupValues[1].toIntOrNull()
            name = name.substring(m.range.last + 1)
        }
        val title = name.trim().trimStart('-', '.', '_', ' ').trim().ifEmpty { f.path.substringAfterLast('/') }
        return Track(f.path, title, disc, number, f.size, f.contentHash)
    }

    private fun bestCover(images: List<RemoteFile>): RemoteFile? = images
        .filter { it.size in 1..MAX_COVER_BYTES }
        .sortedWith(
            compareBy<RemoteFile>(
                { it.path.substringAfterLast('/').contains("small", ignoreCase = true) },
                { !Regex("cover|folder|front", RegexOption.IGNORE_CASE).containsMatchIn(it.path.substringAfterLast('/')) },
            ).thenByDescending { it.size },
        ).firstOrNull()

    fun categoryRank(category: String): Int =
        BOOKLET_ORDER.indexOf(category).let { if (it < 0) BOOKLET_ORDER.size else it }

    private fun parent(path: String) = path.substringBeforeLast('/', "")
    private fun ext(path: String) = path.substringAfterLast('.', "").lowercase()
}
