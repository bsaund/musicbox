package com.bsaund.musicbox

import com.bsaund.musicbox.library.LibraryBuilder
import com.bsaund.musicbox.library.RemoteFile
import com.bsaund.musicbox.library.Search
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Times search over the whole real library (needs /tmp/all_music_paths.tsv; skipped otherwise). */
class SearchSpeedTest {
    @Test
    fun wholeLibrary() {
        val f = File("/tmp/all_music_paths.tsv")
        assumeTrue(f.exists())
        val files = f.readLines().filter { it.isNotBlank() }.map { val (p, s) = it.split('\t'); RemoteFile(p, s.toLong(), "h") }
        val lib = LibraryBuilder.build(files, emptyMap())
        repeat(3) {
            val t0 = System.nanoTime()
            Search.find(lib.albums, "bananaphone")
            val t1 = System.nanoTime()
            Search.results(lib.albums, "bananaphone")
            val t2 = System.nanoTime()
            println("SPEED ${lib.albums.size} albums ${lib.albums.sumOf { it.tracks.size }} tracks: find ${(t1 - t0) / 1_000_000} ms, results ${(t2 - t1) / 1_000_000} ms")
        }
    }
}
