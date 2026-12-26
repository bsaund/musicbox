package com.bsaund.musicbox

import com.bsaund.musicbox.playback.QueueState
import com.bsaund.musicbox.usage.UsageEvent
import com.bsaund.musicbox.usage.UsageTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageTrackerTest {
    private val events = mutableListOf<UsageEvent>()
    private val t = UsageTracker({ events += it })

    @Test
    fun fullPlayThenSkip() {
        t.started("a.mp3", 1)
        t.durationKnown("a.mp3", 200_000)
        t.left("a.mp3", 200_000, natural = true, now = 2)
        t.started("b.mp3", 3)
        t.durationKnown("b.mp3", 180_000)
        t.left("b.mp3", 12_000, natural = false, now = 4)
        assertEquals(listOf("start", "end", "start", "skip"), events.map { it.type })
        assertEquals(12_000L, events.last().positionMs)
        assertEquals(180_000L, events.last().durationMs)
    }

    @Test
    fun nextNearTheEndCountsAsFinished() {
        t.started("a.mp3", 1)
        t.durationKnown("a.mp3", 100_000)
        t.left("a.mp3", 95_000, natural = false, now = 2)
        assertEquals("end", events.last().type)
    }

    @Test
    fun pauseResumeOnceEach() {
        t.started("a.mp3", 1)
        t.playingChanged(false, 5_000, 2)
        t.playingChanged(false, 5_000, 3)
        t.playingChanged(true, 5_000, 4)
        assertEquals(listOf("start", "pause", "resume"), events.map { it.type })
    }

    @Test
    fun ignoresStaleLeaves() {
        t.started("b.mp3", 1)
        t.left("a.mp3", 1_000, natural = false, now = 2)
        t.started("b.mp3", 3)
        assertEquals(listOf("start"), events.map { it.type })
    }

    @Test
    fun jsonLineMatchesBoxLogShape() {
        val line = UsageEvent(ts = 5, type = "skip", mediaId = "Film/Juno/x.mp3", positionMs = 3).toJsonLine()
        assertEquals("""{"ts":5,"event":"skip","path":"Film/Juno/x.mp3","position_ms":3,"source":"phone"}""", line)
    }

    @Test
    fun queueStateRoundTripAndClamp() {
        val q = QueueState(listOf("a", "b"), 1, 4_000)
        assertEquals(q, QueueState.decode(q.encode()))
        assertEquals(1, QueueState.decode("""{"mediaIds":["a","b"],"index":9,"positionMs":-1}""")!!.index)
        assertNull(QueueState.decode("garbage"))
        assertNull(QueueState.decode("""{"mediaIds":[],"index":0,"positionMs":0}"""))
    }
}
