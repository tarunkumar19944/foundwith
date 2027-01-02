package app.foundwith.core

/** A number on the phone that more people have than when the person last looked. */
data class CountChange(val ref: String, val before: Int, val now: Int, val at: Long) {
    val delta: Int get() = now - before
}

/** People the viewer knows who newly have a number (their own, or a caller's): holder ids, oldest first. */
data class KnownGain(val ref: String, val ids: List<String>, val at: Long)

/** What the phone remembers between refreshes: the last count seen per number, and recent changes. */
data class ChangeLog(
    val baseline: Map<String, Int> = emptyMap(),
    val changes: Map<String, CountChange> = emptyMap(),
    /** Refs of the viewer's contacts who are on WhoHas, as last seen; null until first tracked. */
    val members: Set<String>? = null,
    /** Contacts who joined WhoHas: ref -> when it was noticed. */
    val joined: Map<String, Long> = emptyMap(),
    /** Ids of known holders per tracked number, as last seen; null until first tracked. */
    val known: Map<String, Set<String>>? = null,
    val gains: Map<String, KnownGain> = emptyMap(),
    /** Refs of people who joined with the viewer's invite link, as last seen; null until first tracked. */
    val linkRefs: Set<String>? = null,
    /** People who joined with the viewer's link: ref -> when it was noticed. Kept a week. */
    val linked: Map<String, Long> = emptyMap(),
    /**
     * Refs of the viewer's saved contacts as last seen, with or without a card (30 Nov 2026): a contact
     * nobody had has no card, so when its first holder comes, 0 -> 1 is a change, not a new card.
     * The version that tells every change tracks the numbers in the call log too (2 Jan 2027), but only those
     * the server had when it answered: a number that comes back into the call log isn't "0 -> 2".
     */
    val tracked: Set<String>? = null,
    /** When this log was last brought up to date (1 Dec 2026): a join from before then isn't news. */
    val checkedAt: Long = 0L,
    /** Refs of the viewer's contacts as last seen, to notice a new one; null until first tracked (2 Jan 2027). */
    val contacts: Set<String>? = null,
    /** Contacts the viewer saved whom others have too: ref -> when it was noticed. Kept a week. */
    val saved: Map<String, Long> = emptyMap(),
)

/**
 * The "what changed" part of Updates. Each refresh of the cards compares the new counts with the
 * baseline. A count that went up becomes (or extends) a change; a count that went down just moves
 * the baseline. Changes are kept for a week.
 */
object Changes {
    const val KEEP_MS = 7 * 24 * 60 * 60 * 1000L

    /**
     * [first]: the first refresh after install or sign-in. Everything is new then, so nothing is
     * reported as a change; the counts only become the baseline.
     */
    fun update(
        log: ChangeLog,
        totals: Map<String, Int>,
        now: Long,
        first: Boolean = false,
        members: Set<String>? = null,
        known: Map<String, Set<String>>? = null,
        linkJoined: Set<String>? = null,
        tracked: Set<String>? = null,
        memberSince: Map<String, Long> = emptyMap(),
        contacts: Set<String>? = null,
    ): ChangeLog {
        if (first) return ChangeLog(totals, emptyMap(), members, emptyMap(), known, emptyMap(), linkJoined, emptyMap(), tracked, now, contacts)
        val changes = log.changes.filterValues { now - it.at <= KEEP_MS }.toMutableMap()
        for ((ref, total) in totals) {
            // A new card isn't "more people", unless the number was already the viewer's with nobody
            // else having it: then its first holder is news (0 -> 1).
            val before = log.baseline[ref] ?: (if (log.tracked?.contains(ref) == true) 0 else continue)
            val earlier = changes[ref]
            if (total > before) {
                changes[ref] = CountChange(ref, earlier?.before ?: before, total, now)
            } else if (earlier != null) {
                // Fewer people than last time: the change shrinks, or goes once nothing is left of it.
                if (total <= earlier.before) changes.remove(ref) else changes[ref] = earlier.copy(now = total)
            }
        }
        // Cards that disappeared (number deleted, owner opted out) take their change with them.
        changes.keys.retainAll(totals.keys)

        // Contacts who joined since last time. The first time members are known, they are only the baseline.
        val joined = log.joined.filterValues { now - it <= KEEP_MS }.toMutableMap()
        if (members != null && log.members != null) for (ref in members - log.members) {
            // When they really joined, if the server says (30 Nov 2026): the phone may notice hours later.
            val at = memberSince[ref]?.takeIf { it in 1..now } ?: now
            // Joined before the phone last checked: they were already on WhoHas and only now became your
            // contact or caller. That isn't "just joined" news days later (Y, 1 Dec 2026).
            if (log.checkedAt > 0L && at < log.checkedAt - 2 * 60_000L) continue
            if (now - at <= KEEP_MS) joined[ref] = at
        }
        if (members != null) joined.keys.retainAll(members)

        // People the viewer knows who newly have a tracked number. A number tracked for the first time isn't a gain.
        val gains = log.gains.filterValues { now - it.at <= KEEP_MS }.toMutableMap()
        if (known != null && log.known != null) {
            for ((ref, ids) in known) {
                val before = log.known[ref] ?: continue
                val added = ids - before
                if (added.isNotEmpty()) gains[ref] = KnownGain(ref, ((gains[ref]?.ids ?: emptyList()) + added).distinct(), now)
            }
            gains.keys.retainAll(known.keys)
        }
        // People who joined with your link since last time. The first time the list is known, it is only the baseline.
        val linked = log.linked.filterValues { now - it <= KEEP_MS }.toMutableMap()
        if (linkJoined != null && log.linkRefs != null) for (ref in linkJoined - log.linkRefs) linked[ref] = now
        // Contacts saved since last time whom others have too (Y, 2 Jan 2027: a notification for every update,
        // contacts included). With no contacts before, they were only just allowed: nobody saved them now.
        val saved = log.saved.filterValues { now - it <= KEEP_MS }.toMutableMap()
        if (contacts != null) {
            if (!log.contacts.isNullOrEmpty()) for (ref in contacts - log.contacts) if ((totals[ref] ?: 0) > 0) saved[ref] = now
            saved.keys.retainAll(contacts)
        }
        return ChangeLog(totals, changes, members ?: log.members, joined, known ?: log.known, gains, linkJoined ?: log.linkRefs, linked,
            tracked ?: log.tracked, now, contacts ?: log.contacts, saved)
    }

    /**
     * What counts has changed: the person answered whether calls count too (2 Jan 2027), and every count can
     * jump at once. That is no news. The new counts are where the next look starts from, and what happened
     * before stays as it was told: "2 more people have it", now up to the new count.
     */
    fun rebase(log: ChangeLog, totals: Map<String, Int>, now: Long, known: Map<String, Set<String>>? = null, tracked: Set<String>? = null): ChangeLog {
        val changes = HashMap<String, CountChange>()
        for ((ref, change) in log.changes) {
            val total = totals[ref] ?: continue
            val before = total - change.delta
            if (before >= 0) changes[ref] = change.copy(before = before, now = total)
        }
        return log.copy(baseline = totals, changes = changes, known = known ?: log.known, tracked = tracked ?: log.tracked, checkedAt = now)
    }

    /** Whether a change happened on the same day as [now] (for the green "Today" line). */
    fun isToday(change: CountChange, now: Long, startOfToday: Long): Boolean = change.at in startOfToday..now
}

/** One row in the Updates list. */
data class UpdateRow(val key: String, val at: Long, val isNew: Boolean, val isToday: Boolean)

object UpdatesFeed {
    /**
     * Updates are calls from numbers the person hasn't saved, and contacts whose count went up,
     * newest first. [isNew] (the green dot) is anything since they last opened the app; it clears
     * by itself. [isToday] splits the list into Today and Earlier.
     */
    fun rows(callKeys: List<Pair<String, Long>>, changeKeys: List<Pair<String, Long>>, lastOpenedAt: Long,
             startOfToday: Long): List<UpdateRow> {
        val newest = HashMap<String, Long>()
        for ((key, at) in callKeys + changeKeys) newest[key] = maxOf(at, newest[key] ?: Long.MIN_VALUE)
        return newest.map { (key, at) -> UpdateRow(key, at, at > lastOpenedAt, at >= startOfToday) }
            .sortedByDescending { it.at }
    }
}

/** Contact entries in the sync snapshot carry the name they were saved under. */
object ContactEntry {
    private const val SEP = '\u001F'

    fun encode(raw: String, name: String?): String {
        val clean = name?.trim()?.replace(SEP, ' ')
        return if (clean.isNullOrEmpty() || Naming.looksLikeNumber(clean)) raw else raw + SEP + clean
    }

    fun raw(entry: String): String = entry.substringBefore(SEP)

    fun name(entry: String): String? = entry.substringAfter(SEP, "").ifEmpty { null }

    /** For [SnapshotDiff]: two entries are the same number when their raw parts normalise alike. */
    val normaliser: (String) -> String? = { PhoneNumbers.normalise(raw(it)) }
}

object SyncPolicy {
    /** The daily background run sends only changes; the whole address book goes once a week. */
    const val FULL_EVERY_MS = 7 * 24 * 60 * 60 * 1000L

    fun fullDue(lastFullAt: Long, now: Long): Boolean = lastFullAt <= 0L || now - lastFullAt >= FULL_EVERY_MS
}
