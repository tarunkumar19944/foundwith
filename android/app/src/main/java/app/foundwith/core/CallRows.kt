package app.foundwith.core

/**
 * What the call log lists (Y, 2 Jan 2027: "No need of separate like this, second is good enough"): each number once,
 * by its latest call. All its calls are on its page. Private numbers, and numbers WhoHas can't check, keep a row for
 * every call: they have no page, and two private calls may be two people.
 * (From 29 Nov 2026 a row was a run of repeat calls of one kind on one day, so calling back made another row.)
 */
object CallRows {
    /** [calls] in any order; the rows come newest first. */
    fun of(calls: List<CallEvent>): List<CallEvent> {
        val seen = HashSet<String>()
        return calls.sortedByDescending { it.at }.filter { call ->
            val number = if (call.isHidden) null else call.e164
            number == null || seen.add(number)
        }
    }
}
