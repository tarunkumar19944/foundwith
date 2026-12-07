package app.foundwith.data

import app.foundwith.core.RecentSearches
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Recent searches (Y, 7 Dec 2026: "Search history is not storing"): every number searched, with the
 * answer WhoHas gave, newest first. On this phone only, in [LocalStore]; signing out clears it.
 */
class SearchHistory(private val store: LocalStore) {
    private val _items = MutableStateFlow<List<SavedLookup>>(emptyList())
    val items: StateFlow<List<SavedLookup>> = _items.asStateFlow()
    private val lock = Mutex()
    @Volatile private var loaded = false

    suspend fun load(): List<SavedLookup> = lock.withLock { ensure() }

    private suspend fun ensure(): List<SavedLookup> {
        if (!loaded) { _items.value = store.searches(); loaded = true }
        return _items.value
    }

    suspend fun add(e164: String, result: LookupResult, now: Long = System.currentTimeMillis()) = change {
        RecentSearches.add(it, SavedLookup(now, result.copy(number = e164)), key)
    }

    suspend fun remove(e164: String) = change { RecentSearches.remove(it, e164, key) }

    suspend fun clear() = change { emptyList() }

    /** The answer for [e164] if it was searched in the last few minutes: shown again, no search used. */
    suspend fun fresh(e164: String, now: Long = System.currentTimeMillis()): SavedLookup? =
        lock.withLock { RecentSearches.fresh(ensure(), e164, key, { it.at }, now) }

    /** The last search of [e164], however old. */
    suspend fun latest(e164: String): SavedLookup? = lock.withLock { ensure().firstOrNull { key(it) == e164 } }

    /** Signed out: the file went with the rest; forget the copy in memory too. */
    fun forget() { _items.value = emptyList(); loaded = false }

    private suspend fun change(how: (List<SavedLookup>) -> List<SavedLookup>) = lock.withLock {
        val next = how(ensure())
        _items.value = next
        store.saveSearches(next)
    }

    private companion object {
        val key: (SavedLookup) -> String = { it.result.number }
    }
}
