package app.foundwith.core

/**
 * One call as WhoHas saw it itself (24 Dec 2026). The version of WhoHas without the call log permission is
 * the phone's caller ID app: Android tells it a call's number as the call starts, and the phone's state
 * tells when it was picked up and when it ended.
 */
data class OwnCall(
    val id: Long,
    /** Null for a hidden number. */
    val raw: String?,
    val outgoing: Boolean,
    val startedAt: Long,
    val pickedUpAt: Long? = null,
    val endedAt: Long? = null,
    /** Whether it was picked up can't be told: it came during another call, or Phone isn't allowed. */
    val unsure: Boolean = false,
)

/** WhoHas's own list of calls, oldest first, and how it reads in the words of a call log. */
object OwnCalls {
    const val KEEP = 500
    const val KEEP_MS = 90L * 24 * 60 * 60 * 1000

    /** Android can tell of one call twice. */
    private const val SAME_MS = 3_000L
    /** Nobody talks this long: the end was never seen (phone switched off, or WhoHas stopped by the phone). */
    private const val LOST_MS = 4L * 60 * 60 * 1000

    fun started(calls: List<OwnCall>, raw: String?, outgoing: Boolean, now: Long): List<OwnCall> {
        val number = raw?.trim()?.ifEmpty { null }
        val last = calls.lastOrNull()
        if (last != null && last.endedAt == null && last.raw == number && last.outgoing == outgoing && now - last.startedAt in 0..SAME_MS) return calls
        val settled = calls.map { if (it.endedAt == null && lost(it, now)) closed(it) else it }
        val during = settled.any { it.endedAt == null && (it.outgoing || it.pickedUpAt != null) }
        val id = maxOf(now, (last?.id ?: 0L) + 1)
        return (settled + OwnCall(id, number, outgoing, now, unsure = during))
            .filter { now - it.startedAt <= KEEP_MS }.takeLast(KEEP)
    }

    /**
     * The phone was picked up. [older]: it is ringing again already, so this word came late and is about a
     * call before the newest one (Android can deliver it seconds late).
     */
    fun pickedUp(calls: List<OwnCall>, at: Long, older: Boolean = false): List<OwnCall> {
        val newest = calls.lastOrNull { it.endedAt == null }
        return calls.map {
            if (it.endedAt != null || it.outgoing || it.unsure || it.pickedUpAt != null || (older && it === newest)) it
            else it.copy(pickedUpAt = maxOf(at, it.startedAt))
        }
    }

    /** The phone is quiet again. [older]: as in [pickedUp]. [sure]: false when the phone's state isn't known, only that no call is on. */
    fun ended(calls: List<OwnCall>, at: Long, older: Boolean = false, sure: Boolean = true): List<OwnCall> {
        val newest = calls.lastOrNull { it.endedAt == null }
        return calls.map {
            if (it.endedAt != null || (older && it === newest)) it
            else it.copy(endedAt = maxOf(at, it.pickedUpAt ?: it.startedAt), unsure = it.unsure || !sure)
        }
    }

    /** The finished calls, newest first, as the call log would have them. A call still going on isn't in it yet. */
    fun events(calls: List<OwnCall>, now: Long): List<CallEvent> =
        calls.asReversed().mapNotNull { if (it.endedAt == null && !lost(it, now)) null else event(if (it.endedAt == null) closed(it) else it) }

    private fun event(call: OwnCall): CallEvent {
        val end = call.endedAt ?: call.startedAt
        return CallEvent(
            id = call.id, raw = call.raw, at = call.startedAt, loggedAt = end,
            type = when {
                call.outgoing -> CallType.OUTGOING
                call.pickedUpAt != null -> CallType.ANSWERED
                call.unsure -> CallType.OTHER
                else -> CallType.MISSED
            },
            duration = call.pickedUpAt?.let { ((end - it) / 1000).coerceAtLeast(0) } ?: 0,
            // For a dialled call the phone's state says the same whether anyone picks up or not.
            lengthKnown = !call.outgoing,
        )
    }

    private fun lost(call: OwnCall, now: Long) = now - call.startedAt > LOST_MS
    private fun closed(call: OwnCall) = call.copy(endedAt = call.pickedUpAt ?: call.startedAt, unsure = true)
}
