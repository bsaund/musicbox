package com.bsaund.musicbox

import com.bsaund.musicbox.sync.KeepSet
import com.bsaund.musicbox.sync.LocalEntry
import com.bsaund.musicbox.sync.SyncPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlanTest {
    private val lib = Fixtures.library
    private val banana = lib.album("Kevin's Favorites/Raffi/Bananaphone")!!
    private val juno = lib.album("Film/Juno")!!
    private val covers = lib.albums.mapNotNull { it.cover }

    @Test
    fun nothingKeptFetchesOnlyCovers() {
        val plan = SyncPlanner.plan(lib, KeepSet(), emptyMap())
        assertEquals(covers.map { it.path }.toSet(), plan.downloads.map { it.path }.toSet())
    }

    @Test
    fun keptAlbumIsDownloadedOnce() {
        val keep = KeepSet().toggleAlbum(banana)
        val plan = SyncPlanner.plan(lib, keep, emptyMap())
        assertTrue(banana.tracks.all { t -> plan.downloads.any { it.path == t.path } })
        // After download, nothing left to do.
        val local = plan.downloads.associate { it.path to LocalEntry(it.size, it.contentHash) }
        assertTrue(SyncPlanner.plan(lib, keep, local).isDone)
    }

    @Test
    fun changedFileIsFetchedAgain() {
        val keep = KeepSet().toggleAlbum(banana)
        val local = SyncPlanner.plan(lib, keep, emptyMap()).downloads.associate { it.path to LocalEntry(it.size, it.contentHash) }
            .toMutableMap()
        val first = banana.tracks.first().path
        local[first] = local.getValue(first).copy(contentHash = "old")
        assertEquals(listOf(first), SyncPlanner.plan(lib, keep, local).downloads.map { it.path })
    }

    @Test
    fun deselectedAlbumIsRemoved() {
        val keep = KeepSet().toggleAlbum(banana)
        val local = SyncPlanner.plan(lib, keep, emptyMap()).downloads.associate { it.path to LocalEntry(it.size, it.contentHash) }
        val plan = SyncPlanner.plan(lib, keep.toggleAlbum(banana), local)
        assertEquals(banana.tracks.map { it.path }.sorted(), plan.deletes)
    }

    @Test
    fun categoryKeepWithOneAlbumSwitchedOff() {
        val keep = KeepSet().toggleCategory("Film", lib).toggleCategory("Kevin's Favorites", lib).toggleAlbum(banana)
        assertTrue(keep.keeps(juno))
        assertFalse(keep.keeps(banana))
        assertTrue(keep.toggleAlbum(banana).keeps(banana))
        assertEquals(juno.size, SyncPlanner.keptMusicBytes(lib, keep))
    }

    @Test
    fun categoryOffClearsItsAlbumChoices() {
        val keep = KeepSet().toggleCategory("Kevin's Favorites", lib).toggleAlbum(banana).toggleCategory("Kevin's Favorites", lib)
        assertEquals(KeepSet(), keep)
    }
}
