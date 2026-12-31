package com.m3u.data.repository.discover

/**
 * The same series is often split differently: a list may have five seasons where TMDB has two
 * long ones. Counting from the very first episode, both still tell the same story in order.
 */
object SeasonMatch {
    /** A season of TMDB and the place of the episode in it, both as they are counted there. */
    data class Place(val season: Int, val index: Int)

    /**
     * @param listed the episode numbers of every season in the list
     * @param known how many episodes each season has on TMDB
     * @return where each episode of [season] is, or null when the seasons agree or when the list
     * has gaps, because then the count would give an episode the name of another one
     */
    fun places(listed: Map<Int, Set<Int>>, known: Map<Int, Int>, season: Int): Map<Int, Place>? {
        val mine = listed.filterKeys { it > 0 }.toSortedMap()
        val theirs = known.filter { it.key > 0 && it.value > 0 }.toSortedMap()
        val wanted = mine[season] ?: return null
        val agrees = mine.all { (number, episodes) ->
            episodes.max() <= (theirs[number] ?: 0)
        }
        if (agrees || mine.keys.toList() != (1..mine.size).toList()) return null
        if (mine.values.any { it != (1..it.size).toSet() }) return null
        if (mine.values.sumOf { it.size } > theirs.values.sum()) return null

        val order = theirs.flatMap { (number, count) -> List(count) { Place(number, it) } }
        val before = mine.headMap(season).values.sumOf { it.size }
        return wanted.associateWith { order[before + it - 1] }
    }
}
