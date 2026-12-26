package com.bsaund.musicbox

import com.bsaund.musicbox.library.Search
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchTest {
    private val albums = Fixtures.library.albums

    @Test
    fun albumTitle() {
        assertEquals("Film/Juno", Search.find(albums, "Juno")!!.album.id)
        assertEquals("Film/Juno", Search.find(albums, "play juno")!!.album.id)
    }

    @Test
    fun bandName() {
        assertEquals("Kevin's Favorites/Raffi/Bananaphone", Search.find(albums, "Raffi")!!.album.id)
    }

    @Test
    fun trackTitleStartsAtThatTrack() {
        val hit = Search.find(albums, "C-A-N-A-D-A")!!
        assertEquals("Kevin's Favorites/Raffi/Bananaphone", hit.album.id)
        assertEquals(7, hit.startIndex)
    }

    @Test
    fun byBand() {
        val hit = Search.find(albums, "Bohemian Rhapsody by Queen")!!
        assertEquals("Pop/Queen/Greatest Hits", hit.album.id)
        assertEquals("Bohemian Rhapsody", hit.album.tracks[hit.startIndex].title)
    }

    @Test
    fun accentsAndPunctuation() {
        assertEquals("Classical/Orff/Orff_ Carmina Burana", Search.find(albums, "carmina burana")!!.album.id)
    }

    @Test
    fun prefersAlbumsOnThePhoneOnTies() {
        val hit = Search.find(albums, "disc1", available = { it.id.endsWith("Disc1") })
        assertEquals("z_Extra/Pink Floyd/Ummagumma/Disc1", hit!!.album.id)
    }

    @Test
    fun noMatch() {
        assertNull(Search.find(albums, "zzzz nothing"))
        assertNull(Search.find(albums, ""))
    }
}
