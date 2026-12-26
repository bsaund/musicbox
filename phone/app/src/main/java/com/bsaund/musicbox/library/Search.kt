package com.bsaund.musicbox.library

import java.text.Normalizer

/** What to play for a spoken request like "play Juno" or "play Bananaphone by Raffi". */
data class SearchHit(val album: Album, val startIndex: Int = 0)

object Search {
    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase().replace("&", " and ").replace(Regex("[^a-z0-9]+"), " ").trim()

    /**
     * Best match for [query] among [albums]. Album titles beat band names, which beat
     * track titles; exact beats prefix beats contains. "X by Y" filters by band.
     * Albums on the phone ([available]) win ties.
     */
    fun find(albums: List<Album>, query: String, available: (Album) -> Boolean = { true }): SearchHit? {
        var q = normalize(query).removePrefix("play ").removeSuffix(" album").trim()
        if (q.isEmpty()) return null
        var byBand: String? = null
        val by = q.lastIndexOf(" by ")
        if (by > 0) {
            byBand = q.substring(by + 4).trim()
            q = q.substring(0, by).trim()
        }
        data class Scored(val hit: SearchHit, val score: Int)
        val scored = mutableListOf<Scored>()
        for (a in albums) {
            val band = normalize(a.band)
            if (byBand != null && !band.contains(byBand)) continue
            val bonus = if (available(a)) 1 else 0
            val title = normalize(a.title)
            matchScore(title, q)?.let { scored += Scored(SearchHit(a), 300 + it + bonus) }
            if (byBand == null) matchScore(band, q)?.let { scored += Scored(SearchHit(a), 200 + it + bonus) }
            a.tracks.forEachIndexed { i, t ->
                matchScore(normalize(t.title), q)?.let { scored += Scored(SearchHit(a, i), 100 + it + bonus) }
            }
        }
        return scored.maxByOrNull { it.score }?.hit
    }

    /** 30 exact, 20 starts with, 10 contains; null if no match. */
    private fun matchScore(text: String, q: String): Int? = when {
        text.isEmpty() -> null
        text == q -> 30
        text.startsWith(q) -> 20
        Regex("\\b" + Regex.escape(q) + "\\b").containsMatchIn(text) -> 10
        else -> null
    }
}
