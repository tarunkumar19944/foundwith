package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecentSearchesTest {
    private data class S(val number: String, val at: Long)
    private val key: (S) -> String = { it.number }

    @Test
    fun newestFirstEachNumberOnce() {
        var list = emptyList<S>()
        list = RecentSearches.add(list, S("+911", 1), key)
        list = RecentSearches.add(list, S("+912", 2), key)
        list = RecentSearches.add(list, S("+911", 3), key)
        assertEquals(listOf(S("+911", 3), S("+912", 2)), list)
    }

    @Test
    fun keepsTheLastFifty() {
        var list = emptyList<S>()
        for (i in 1..60) list = RecentSearches.add(list, S("+91$i", i.toLong()), key)
        assertEquals(50, list.size)
        assertEquals("+9160", list.first().number)
        assertEquals("+9111", list.last().number)
    }

    @Test
    fun removeTakesOneNumberOut() {
        val list = listOf(S("+911", 2), S("+912", 1))
        assertEquals(listOf(S("+912", 1)), RecentSearches.remove(list, "+911", key))
    }

    @Test
    fun aSearchFromAFewMinutesAgoIsReused() {
        val list = listOf(S("+911", 1_000_000))
        val at: (S) -> Long = { it.at }
        assertEquals(S("+911", 1_000_000), RecentSearches.fresh(list, "+911", key, at, now = 1_000_000 + 9 * 60_000))
        assertNull(RecentSearches.fresh(list, "+911", key, at, now = 1_000_000 + 11 * 60_000))
        assertNull(RecentSearches.fresh(list, "+912", key, at, now = 1_000_000))
    }
}
