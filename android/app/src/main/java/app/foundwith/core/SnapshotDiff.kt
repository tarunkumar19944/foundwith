package app.foundwith.core

/**
 * What the server has accepted, as the raw strings the phone holds. The app keeps one of these
 * after every sync, so the next change on the phone can be sent as a small list of changes
 * instead of the whole address book.
 */
data class Snapshot(val contacts: Set<String> = emptySet(), val callLog: Set<String> = emptySet())

data class ChangeSet(
    val contactsAdded: List<String>,
    val contactsRemoved: List<String>,
    val callLogAdded: List<String>,
    val callLogRemoved: List<String>,
) {
    val isEmpty: Boolean
        get() = contactsAdded.isEmpty() && contactsRemoved.isEmpty() &&
            callLogAdded.isEmpty() && callLogRemoved.isEmpty()

    val largestList: Int
        get() = maxOf(contactsAdded.size, contactsRemoved.size, callLogAdded.size, callLogRemoved.size)
}

/**
 * Numbers the server didn't take (its new-number allowance was used up, or the owner opted out),
 * kept off the syncs until [until] (4 Dec 2026). Without this, every change, opening and 15-minute
 * check sent them again, and past 500 the whole address book went each time.
 */
data class HeldBack(val contacts: Set<String> = emptySet(), val callLog: Set<String> = emptySet(), val until: Long = 0L) {
    fun activeAt(now: Long): Boolean = now < until && (contacts.isNotEmpty() || callLog.isNotEmpty())
}

object SnapshotDiff {
    /** Held-back numbers are offered again once a day (the allowance grows 150 a day). */
    const val RETRY_HELD_MS = 24 * 60 * 60 * 1000L
    /** The server accepts up to this many entries per list in one changes call. */
    const val MAX_PER_LIST = 500

    /**
     * What changed since the last snapshot the server accepted. Numbers go to the server exactly as
     * saved, but a removal is only sent when nothing left in that source is the same number: the
     * same number is often saved twice ("98451 72046" as "Suresh" and "+91 98451 72046" as
     * "Plumber"), and deleting one of them must not take the number off the server.
     */
    fun diff(
        previous: Snapshot,
        current: Snapshot,
        normalise: (String) -> String? = { PhoneNumbers.normalise(it) },
    ): ChangeSet = ChangeSet(
        contactsAdded = (current.contacts - previous.contacts).sorted(),
        contactsRemoved = gone(previous.contacts - current.contacts, current.contacts, normalise),
        callLogAdded = (current.callLog - previous.callLog).sorted(),
        callLogRemoved = gone(previous.callLog - current.callLog, current.callLog, normalise),
    )

    private fun gone(removed: Set<String>, remaining: Set<String>, normalise: (String) -> String?): List<String> {
        if (removed.isEmpty()) return emptyList()
        val stillHeld = remaining.mapNotNullTo(HashSet()) { normalise(it) }
        // Entries that were never a number ("121", text) were never stored, so there is nothing to remove.
        return removed.filter { raw -> normalise(raw)?.let { it !in stillHeld } ?: false }.sorted()
    }

    /** [changes] without the additions the server held back, while the hold lasts. */
    fun withoutHeld(changes: ChangeSet, held: HeldBack, now: Long): ChangeSet =
        if (!held.activeAt(now)) changes else changes.copy(
            contactsAdded = changes.contactsAdded.filter { it !in held.contacts },
            callLogAdded = changes.callLogAdded.filter { it !in held.callLog },
        )

    /** After a full sync: whatever on the phone the server didn't take waits a day. */
    fun heldAfterFull(current: Snapshot, accepted: Snapshot, now: Long): HeldBack =
        hold(current.contacts - accepted.contacts, current.callLog - accepted.callLog, now + RETRY_HELD_MS)

    /**
     * After a changes call: additions the server didn't take join the hold. A hold still running
     * keeps its time (for what's still on the phone); otherwise the new one waits a day.
     */
    fun heldAfterChanges(
        previous: HeldBack,
        changes: ChangeSet,
        storedE164: Set<String>,
        ownE164: String?,
        current: Snapshot,
        now: Long,
        normalise: (String) -> String? = { PhoneNumbers.normalise(it) },
    ): HeldBack {
        val newContacts = changes.contactsAdded.toSet() - accepted(changes.contactsAdded, storedE164, ownE164, normalise)
        val newCalls = changes.callLogAdded.toSet() - accepted(changes.callLogAdded, storedE164, ownE164, normalise)
        val running = previous.activeAt(now)
        val keptContacts = if (running) previous.contacts.intersect(current.contacts) else emptySet()
        val keptCalls = if (running) previous.callLog.intersect(current.callLog) else emptySet()
        return hold(keptContacts + newContacts, keptCalls + newCalls, if (running) previous.until else now + RETRY_HELD_MS)
    }

    private fun hold(contacts: Set<String>, callLog: Set<String>, until: Long): HeldBack =
        if (contacts.isEmpty() && callLog.isEmpty()) HeldBack() else HeldBack(contacts, callLog, until)

    /** Too much changed at once (a restored phone, a big import): send the full address book. */
    fun needsFullSync(changes: ChangeSet): Boolean = changes.largestList > MAX_PER_LIST

    /**
     * Which of the raw numbers sent can be recorded as done. A number is done when the server
     * stored it (its E.164 form came back with a reference), when it can never match anything
     * (it normalises to nothing), or when it is the person's own number. Anything else was
     * deferred by the new-number allowance or belongs to someone who opted out; it is left out
     * so the next sync offers it again.
     */
    fun accepted(
        sent: Collection<String>,
        storedE164: Set<String>,
        ownE164: String?,
        normalise: (String) -> String? = { PhoneNumbers.normalise(it) },
    ): Set<String> = sent.filterTo(HashSet()) { raw ->
        val e164 = normalise(raw)
        e164 == null || e164 == ownE164 || e164 in storedE164
    }

    /**
     * The snapshot after a changes call that the server answered (or after finding nothing to
     * send): what is still on the phone from before, plus the additions the server took.
     */
    fun afterChanges(
        previous: Snapshot,
        current: Snapshot,
        changes: ChangeSet,
        storedE164: Set<String>,
        ownE164: String?,
        normalise: (String) -> String? = { PhoneNumbers.normalise(it) },
    ): Snapshot = Snapshot(
        contacts = previous.contacts.intersect(current.contacts) +
            accepted(changes.contactsAdded, storedE164, ownE164, normalise),
        callLog = previous.callLog.intersect(current.callLog) +
            accepted(changes.callLogAdded, storedE164, ownE164, normalise),
    )

    /** The snapshot after a full sync that the server answered. */
    fun afterFullSync(
        current: Snapshot,
        storedE164: Set<String>,
        ownE164: String?,
        normalise: (String) -> String? = { PhoneNumbers.normalise(it) },
    ): Snapshot = Snapshot(
        contacts = accepted(current.contacts, storedE164, ownE164, normalise),
        callLog = accepted(current.callLog, storedE164, ownE164, normalise),
    )
}
