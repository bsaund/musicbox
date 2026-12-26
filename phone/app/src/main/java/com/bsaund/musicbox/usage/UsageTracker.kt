package com.bsaund.musicbox.usage

/**
 * Turns player callbacks into usage events: a track started, finished, was skipped,
 * paused or resumed. Pure logic so it can be tested; the service feeds it.
 */
class UsageTracker(private val emit: (UsageEvent) -> Unit, private val source: String = "phone") {
    private var current: String? = null
    private var currentDuration: Long = 0
    private var paused = false

    val currentTrack: String? get() = current

    fun started(mediaId: String, now: Long) {
        if (current == mediaId) return
        current = mediaId
        currentDuration = 0
        paused = false
        emit(UsageEvent(ts = now, type = START, mediaId = mediaId, source = source))
    }

    fun durationKnown(mediaId: String, durationMs: Long) {
        if (mediaId == current && durationMs > 0) currentDuration = durationMs
    }

    /** The player moved off [mediaId] at [positionMs]; [natural] when it simply reached the end. */
    fun left(mediaId: String, positionMs: Long, natural: Boolean, now: Long) {
        if (mediaId != current) return
        val done = natural || (currentDuration > 0 && positionMs >= currentDuration * 9 / 10)
        emit(
            UsageEvent(
                ts = now, type = if (done) END else SKIP, mediaId = mediaId,
                positionMs = positionMs, durationMs = currentDuration.takeIf { it > 0 }, source = source,
            ),
        )
        current = null
        paused = false
    }

    fun playingChanged(isPlaying: Boolean, positionMs: Long, now: Long) {
        val id = current ?: return
        if (!isPlaying && !paused) {
            paused = true
            emit(UsageEvent(ts = now, type = PAUSE, mediaId = id, positionMs = positionMs, source = source))
        } else if (isPlaying && paused) {
            paused = false
            emit(UsageEvent(ts = now, type = RESUME, mediaId = id, positionMs = positionMs, source = source))
        }
    }

    companion object {
        const val START = "start"
        const val END = "end"
        const val SKIP = "skip"
        const val PAUSE = "pause"
        const val RESUME = "resume"
    }
}
