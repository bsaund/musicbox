package com.bsaund.musicbox.library

import java.text.Normalizer

/** What to play for a spoken request like "play Juno" or "play Bananaphone by Raffi". */
data class SearchHit(val album: Album, val startIndex: Int = 0)

object Search {
    private val MARKS = Regex("\\p{M}+")
    private val NON_WORD = Regex("[^a-z0-9]+")
    /** Titles repeat on every search; normalizing 6.5k of them each time took ~0.25 s (seconds on the phone). */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun normalize(s: String): String = cache.getOrPut(s) {
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "")
            .lowercase().replace("&", " and ").replace(NON_WORD, " ").trim()
    }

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

    /** One row in the search list: an album, or one song in it ([trackIndex]). */
    data class Result(val album: Album, val trackIndex: Int?, val score: Int)

    /**
     * Search-as-you-type results for the Home search bar: every query word must start a
     * word in the album title, band or song title ("bana" finds Bananaphone, "shake toe"
     * finds Shake A Toe). Albums rank above bands above songs; albums on the phone first.
     */
    fun results(albums: List<Album>, query: String, available: (Album) -> Boolean = { true }, limit: Int = 60): List<Result> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        fun hit(text: String): Int? {
            val t = normalize(text)
            val tw = t.split(' ')
            if (!words.all { w -> tw.any { it.startsWith(w) } }) {
                // "canada" should still find "C-A-N-A-D-A": compare with the spaces taken out.
                return if (t.replace(" ", "").contains(words.joinToString(""))) 5 else null
            }
            return when {
                t == words.joinToString(" ") -> 30
                t.startsWith(words.first()) -> 20
                else -> 10
            }
        }
        val out = mutableListOf<Result>()
        for (a in albums) {
            val bonus = if (available(a)) 5 else 0
            val albumScore = hit(a.title)?.let { 300 + it } ?: hit(a.band)?.let { 200 + it }
            if (albumScore != null) out += Result(a, null, albumScore + bonus)
            a.tracks.forEachIndexed { i, t -> hit(t.title)?.let { out += Result(a, i, 100 + it + bonus) } }
        }
        return out.sortedWith(compareByDescending<Result> { it.score }.thenBy { it.album.title }).take(limit)
    }

    /** 30 exact, 20 starts with, 10 contains; null if no match. */
    private fun matchScore(text: String, q: String): Int? = when {
        text.isEmpty() -> null
        text == q -> 30
        text.startsWith(q) -> 20
        " $text ".contains(" $q ") -> 10
        else -> null
    }
}
