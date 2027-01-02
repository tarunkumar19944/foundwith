package app.foundwith.core

/**
 * One event, one notification (Y, 22 Dec 2026). A contact who joins usually has your number too, so one
 * join used to make up to three: "Ravi joined WhoHas", "1 more person has your number", and who that was;
 * on 9 Dec it was "At joined WhoHas" and "At · 1 more person has this number". What a join explains is now
 * said in the join's own notification. Everything it doesn't explain still gets its own.
 *
 * A join and its counts can reach the phone seconds apart, in two refreshes. So for [WINDOW_MS], while the
 * join's notification is still in the panel, what it explains is added to it, without another pop-up.
 */
object JoinNotes {
    const val WINDOW_MS = 10 * 60_000L

    data class Join(
        val ref: String,
        /** The name on this phone, for "At's number". */
        val name: String?,
        /** Their id among the people who have your number; null when they don't have it (or it isn't known yet). */
        val holderId: String? = null,
        /** When its notification first showed; null when this refresh is the one that tells it. */
        val shownAt: Long? = null,
        /** They joined with your link, and are told as that. */
        val link: Boolean = false,
    )

    /**
     * What one join's notification says. [yours]: how many have your number now, when that went up with it;
     * [theirs]: how many have theirs, when that did.
     */
    data class Told(val join: Join, val hasYours: Boolean, val yours: Int?, val theirs: Int?)

    data class Plan(val joins: List<Told>, val rest: List<ChangeItem>)

    /**
     * The joins to tell: everyone who joined since the last refresh, and those whose notification is still in
     * the panel ([shownAt]). Someone who joined with your link is told as that ("Ravi joined with your link"),
     * once: the link is noted as they sign in, and when they allow contacts a little later they would be
     * "joined WhoHas" as well. [name]: your name for a number, null when it isn't in your contacts; only
     * contacts are told as joined. [holderId]: their id among the people who have your number.
     */
    fun joins(old: ChangeLog, updated: ChangeLog, name: (String) -> String?, holderId: (String) -> String?,
              shownAt: (ref: String, link: Boolean) -> Long?): List<Join> {
        fun of(refs: Set<String>, before: Set<String>, link: Boolean) = refs.mapNotNull { ref ->
            val called = name(ref)
            if (called == null && !link) return@mapNotNull null
            val at = if (ref in before) shownAt(ref, link) ?: return@mapNotNull null else null
            Join(ref, called, holderId(ref), at, link)
        }
        return of(updated.linked.keys, old.linked.keys, link = true) +
            of(updated.joined.keys - updated.linked.keys, old.joined.keys, link = false)
    }

    /**
     * [joins]: the joins to tell now, and those whose notification still shows. [items]: what changed in this
     * refresh; empty when "Changes to your numbers" is off, and then no counts are said ([counts]).
     * Returns the join notifications to post or update, and the changes that still need their own.
     */
    fun plan(joins: List<Join>, items: List<ChangeItem>, log: ChangeLog, mineRef: String?, counts: Boolean = true): Plan {
        @Suppress("NAME_SHADOWING")
        val joins = joins.filter { it.shownAt == null || log.checkedAt - it.shownAt <= WINDOW_MS }
        val byRef = joins.associateBy { it.ref }
        val byHolder = joins.filter { it.holderId != null }.associateBy { it.holderId!! }
        val news = joins.filter { it.shownAt == null }.mapTo(LinkedHashSet()) { it.ref }
        val rest = ArrayList<ChangeItem>()
        for (item in items) when (item) {
            is ChangeItem.CountUp -> if (item.ref in byRef) news += item.ref else rest += item
            is ChangeItem.NowKnown, is ChangeItem.Saved -> rest += item
            is ChangeItem.MineUp -> {
                val theirs = item.ids.mapNotNull { byHolder[it] }
                theirs.mapTo(news) { it.ref }
                // Anyone else who has your number since then is still told: two more, one of them joined, is one more.
                val left = item.delta - theirs.size
                if (left > 0) rest += item.copy(delta = left, ids = item.ids - theirs.mapNotNull { it.holderId }.toSet())
            }
        }
        return Plan(joins.filter { it.ref in news }.map { join ->
            val since = (join.shownAt ?: log.checkedAt) - WINDOW_MS
            fun wentUp(ref: String?) = if (counts) log.changes[ref]?.takeIf { it.at >= since }?.now else null
            Told(join, hasYours = join.holderId != null, yours = if (join.holderId != null) wentUp(mineRef) else null, theirs = wentUp(join.ref))
        }, rest)
    }

    /**
     * Under "At joined WhoHas": "4 people have this number now", "Has your number · 23 people have it now",
     * "Has your number"; null when there is nothing to add.
     */
    fun text(told: Told): String? = listOfNotNull(
        if (!told.hasYours) null else "Has your number" + (told.yours?.let { " · ${HolderText.haveIt(it)} now" } ?: ""),
        told.theirs?.let { if (told.hasYours) theirsLine(told, it) else "${HolderText.haveThis(it)} now" },
    ).joinToString(" · ").ifEmpty { null }

    /** After the text of "Ravi joined with your link", which has your count already: "4 people have Ravi's number now." */
    fun linkText(told: Told, total: Int): String =
        LinkJoins.noteText(told.hasYours, total) + (told.theirs?.let { " ${theirsLine(told, it)}." } ?: "")

    private fun theirsLine(told: Told, count: Int): String {
        val whose = told.join.name?.let { "$it's number" } ?: "their number"
        return "${HolderText.count(count)} ${if (count == 1) "has" else "have"} $whose now"
    }
}
