package app.foundwith.core

/**
 * Recent searches (Y, 7 Dec 2026): the numbers searched on this phone, newest first, each once,
 * the last [MAX]. Kept only on the phone; signing out clears them with everything else.
 */
object RecentSearches {
    const val MAX = 50

    /** A search done this recently is shown again instead of using another search (Back from its card). */
    const val REUSE_MS = 10 * 60 * 1000L

    /** [item] goes on top; an older search of the same number goes. */
    fun <T> add(list: List<T>, item: T, key: (T) -> String, max: Int = MAX): List<T> =
        (listOf(item) + list.filter { key(it) != key(item) }).take(max)

    fun <T> remove(list: List<T>, number: String, key: (T) -> String): List<T> = list.filter { key(it) != number }

    /** The saved answer for [number] when it was searched within [maxAgeMs], else null. */
    fun <T> fresh(list: List<T>, number: String, key: (T) -> String, at: (T) -> Long, now: Long, maxAgeMs: Long = REUSE_MS): T? =
        list.firstOrNull { key(it) == number }?.takeIf { now - at(it) in 0..maxAgeMs }
}
