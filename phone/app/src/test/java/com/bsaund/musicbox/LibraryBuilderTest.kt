package com.bsaund.musicbox

import com.bsaund.musicbox.library.BarcodeConfig
import com.bsaund.musicbox.library.LibraryBuilder
import com.bsaund.musicbox.library.RemoteFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LibraryBuilderTest {
    private val lib = Fixtures.library

    @Test
    fun categoriesInBookletOrder() {
        assertEquals(listOf("Kevin's Favorites", "Pop", "Classical", "Film", "Videogame", "z_Extra"), lib.categories)
    }

    @Test
    fun skipsMacJunkFiles() {
        assertTrue(lib.albums.flatMap { it.tracks }.none { it.path.substringAfterLast('/').startsWith("._") })
        assertTrue(lib.albums.mapNotNull { it.cover }.none { it.path.substringAfterLast('/').startsWith("._") })
    }

    @Test
    fun bananaphoneMatchesTheBoxOrderAndBarcode() {
        val a = lib.album("Kevin's Favorites/Raffi/Bananaphone")!!
        assertEquals("Raffi", a.band)
        assertEquals("Bananaphone", a.title)
        assertEquals(listOf(570), a.barcodes)
        assertEquals(16, a.tracks.size)
        // Track 8 is the one Kevin skips to; same position as on the box.
        assertEquals("C-A-N-A-D-A", a.tracks[7].title)
        assertEquals(8, a.tracks[7].number)
        assertEquals("Raffi - Bananaphone (Official Audio)", a.tracks[0].title)
        assertNotNull(a.cover)
    }

    @Test
    fun siblingDiscFoldersBecomeOneAlbum() {
        val ff = lib.album("Videogame/Nobuo Uematsu/FINAL FANTASY VII Original Sound Track")!!
        assertEquals("FINAL FANTASY VII Original Sound Track", ff.title)
        assertEquals(listOf(549, 550, 551, 552), ff.barcodes)
        assertEquals(4, ff.folders.size)
        assertEquals(listOf(1, 2, 3, 4), ff.tracks.map { it.disc }.distinct())
        assertEquals(audioFilesIn(ff.folders), ff.tracks.size)
        assertNull(lib.album("Videogame/Nobuo Uematsu/FINAL FANTASY VII Original Sound Track [Disc 1]"))
    }

    @Test
    fun discFoldersStaySeparateWhenParentHasMusic() {
        // Ummagumma has tracks itself and in Disc1/Disc2, with a barcode each, like the box.
        assertEquals(listOf(502), lib.album("z_Extra/Pink Floyd/Ummagumma")!!.barcodes)
        assertEquals(listOf(503), lib.album("z_Extra/Pink Floyd/Ummagumma/Disc1")!!.barcodes)
    }

    @Test
    fun discPrefixInFileNames() {
        val juno = lib.album("Film/Juno")!!
        assertEquals("", juno.band)
        assertEquals("All I Want Is You", juno.tracks[0].title)
        assertEquals(1, juno.tracks[0].number)
    }

    @Test
    fun deepFoldersKeepTheirBandPath() {
        val meddle = lib.album("z_Extra/Pink Floyd/Oh, By the Way/Pink Floyd - Meddle (1971) [EAC - FLAC]")!!
        assertEquals("Pink Floyd / Oh, By the Way", meddle.band)
        assertEquals(listOf(464), meddle.barcodes)
    }

    @Test
    fun barcodesMatchIgnoringCase() {
        val files = listOf(RemoteFile("pop/queen/greatest hits/01 Bohemian Rhapsody.mp3", 10))
        val lib = LibraryBuilder.build(files, mapOf(531 to "Pop/Queen/Greatest Hits"))
        assertEquals(listOf(531), lib.albums.single().barcodes)
    }

    @Test
    fun coverPrefersRealCoverOverSmallThumbnail() {
        val files = listOf(
            RemoteFile("Pop/A/B/01 x.mp3", 10),
            RemoteFile("Pop/A/B/AlbumArtSmall.jpg", 5_000),
            RemoteFile("Pop/A/B/Folder.jpg", 40_000),
            RemoteFile("Pop/A/B/huge.png", 50_000_000),
        )
        assertEquals("Pop/A/B/Folder.jpg", LibraryBuilder.build(files).albums.single().cover!!.path)
    }

    @Test
    fun badBarcodeConfigIsEmpty() {
        assertTrue(BarcodeConfig.parse("{not json").isEmpty())
        assertEquals(mapOf(1 to "a"), BarcodeConfig.parse("""{"1": "a", "x": "b"}"""))
    }

    /** Smoke test on Brad's whole library, when this machine has it (not in git). */
    @Test
    fun wholeLibraryIfPresent() {
        val root = File(System.getProperty("user.home"), "Dropbox/Music")
        if (!root.isDirectory) return
        val files = root.walkTopDown().filter { it.isFile }.map {
            RemoteFile(it.relativeTo(root).invariantSeparatorsPath, it.length())
        }.toList()
        val cfg = BarcodeConfig.parse(File(root, ".barcode_config").readText())
        val lib = LibraryBuilder.build(files, cfg)
        val folders = lib.albums.flatMap { it.folders }.toSet()
        assertTrue("albums: ${lib.albums.size}", lib.albums.size in 400..520)
        assertFalse(lib.albums.any { it.tracks.isEmpty() })
        // Every barcode that points at a music folder lands on an album.
        val musicBarcodes = cfg.filterValues { it in folders }
        assertEquals(musicBarcodes.keys.sorted(), lib.albums.flatMap { it.barcodes }.sorted())
        println("whole library: ${lib.albums.size} albums, ${lib.albums.sumOf { it.tracks.size }} tracks, " +
            "${lib.albums.count { it.cover != null }} with covers, ${lib.albums.count { it.barcodes.isNotEmpty() }} with barcodes")
    }

    private fun audioFilesIn(folders: List<String>) = Fixtures.files.count { f ->
        f.path.substringBeforeLast('/') in folders && f.path.endsWith(".mp3") && !f.path.substringAfterLast('/').startsWith("._")
    }
}

class LibrarySerializationTest {
    @Test
    fun savedLibraryRoundTrips() {
        val json = kotlinx.serialization.json.Json
        val text = json.encodeToString(com.bsaund.musicbox.library.Library.serializer(), Fixtures.library)
        val back = json.decodeFromString(com.bsaund.musicbox.library.Library.serializer(), text)
        assertEquals(Fixtures.library.albums, back.albums)
        assertEquals("C-A-N-A-D-A", back.track("Kevin's Favorites/Raffi/Bananaphone/08 - C-A-N-A-D-A.mp3")!!.title)
        assertNotNull(back.albumOfTrack("Film/Juno/Disc 1 - 01 - All I Want Is You.mp3"))
    }
}
