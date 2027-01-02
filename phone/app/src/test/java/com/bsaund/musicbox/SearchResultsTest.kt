package com.bsaund.musicbox

import com.bsaund.musicbox.library.Search
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Home search bar: results update as you type. */
class SearchResultsTest {
    private val albums = Fixtures.library.albums

    @Test
    fun partialWordFindsAlbum() {
        val r = Search.results(albums, "bana")
        assertEquals("Kevin's Favorites/Raffi/Bananaphone", r.first().album.id)
        assertEquals(null, r.first().trackIndex)
    }

    @Test
    fun songWordsInAnyOrder() {
        val r = Search.results(albums, "toe shake")
        assertTrue(r.any { it.trackIndex != null && it.album.tracks[it.trackIndex!!].title == "Shake A Toe" })
    }

    @Test
    fun songHitPointsAtThatTrack() {
        val r = Search.results(albums, "canada").first { it.trackIndex != null }
        assertEquals(7, r.trackIndex)
    }

    @Test
    fun albumsRankAboveSongs() {
        val r = Search.results(albums, "juno")
        assertEquals("Film/Juno", r.first().album.id)
        assertEquals(null, r.first().trackIndex)
    }

    @Test
    fun emptyQueryGivesNothing() {
        assertTrue(Search.results(albums, "  ").isEmpty())
        assertTrue(Search.results(albums, "zzzz").isEmpty())
    }
}
