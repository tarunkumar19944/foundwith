package app.foundwith.core

/** One thing that changed since the last refresh, for a "changes" notification. */
sealed class ChangeItem {
    /** Your own number. [ids]: the people you know among the new ones (holder ids, as in [NowKnown]). */
    data class MineUp(val delta: Int, val total: Int = 0, val ids: List<String> = emptyList()) : ChangeItem()
    data class CountUp(val ref: String, val delta: Int, val total: Int) : ChangeItem()
    data class NowKnown(val ref: String, val ids: List<String>) : ChangeItem()
    /** You saved a contact whom others have too. */
    data class Saved(val ref: String, val total: Int) : ChangeItem()
}

data class ChangeNote(val title: String, val text: String, val count: Int)

/**
 * "A notification for every change" (Y, 23 Nov 2026): after a background refresh, each number
 * that changed since the last one gets its own notification ([each]). Friends who join have their
 * own notification, which also says what the join changed ([JoinNotes]). Numbers already told about after
 * a call are skipped through [skip]. ([build], the merged note of 22 Nov, is kept for its tests and wording.)
 */
object ChangeNotes {
    fun items(old: ChangeLog?, updated: ChangeLog, mineRef: String?, skip: Set<String> = emptySet()): List<ChangeItem> {
        if (old == null) return emptyList()
        val out = ArrayList<ChangeItem>()
        for ((ref, change) in updated.changes) {
            if (ref in skip && ref != mineRef) continue
            val seen = old.changes[ref]?.now
            if (seen != null && change.now <= seen) continue                     // nothing new since last time
            val delta = change.now - (seen ?: change.before)
            if (delta <= 0) continue
            out += if (ref == mineRef) ChangeItem.MineUp(delta, change.now) else ChangeItem.CountUp(ref, delta, change.now)
        }
        for ((ref, gain) in updated.gains) {
            if (ref in skip) continue
            val seen = old.gains[ref]?.ids.orEmpty().toSet()
            val fresh = gain.ids.filter { it !in seen }
            if (fresh.isEmpty()) continue
            if (ref == mineRef) {
                // Who it is belongs in "1 more person has your number" (22 Dec 2026). It used to be a second
                // notification, without a name for your number: "A number · Now known to Ravi". When your
                // count didn't go up they had it all along, and only you saved them now: no news.
                val i = out.indexOfFirst { it is ChangeItem.MineUp }
                if (i >= 0) out[i] = (out[i] as ChangeItem.MineUp).copy(ids = fresh)
                continue
            }
            out += ChangeItem.NowKnown(ref, fresh)
        }
        // A new contact says how many have the number, so a count that went up with it isn't told apart.
        val saved = updated.saved.filter { (ref, at) -> ref !in skip && ref != mineRef && old.saved[ref] != at }.keys
        out.removeAll { it is ChangeItem.CountUp && it.ref in saved }
        for (ref in saved) out += ChangeItem.Saved(ref, updated.baseline[ref] ?: 0)
        return out
    }

    /** One change, for its own notification: [ref] is null for your own number, and for [many] new contacts in one. */
    data class One(val ref: String?, val title: String, val text: String, val many: Boolean = false)

    /** More new contacts than this at once (an address book was copied in) are one notification. */
    const val SAVED_EACH = 3

    /**
     * One notification per change: "Raju Plumber · 2 more people have this number · now 14",
     * "+91 90080 11223 · Now known to Kiran Sir", "1 more person has your number · Ravi Kumar · Now 23".
     * Two changes to the same number become one (its count, and who now knows it). A new contact (2 Jan 2027):
     * "New contact: Raju Plumber · 5 people have this number · You know Priya" ([savedLine]).
     */
    fun each(items: List<ChangeItem>, label: (String) -> String, holders: (List<String>) -> List<String>,
             savedLine: (ChangeItem.Saved) -> String = { HolderText.haveThis(it.total) }): List<One> {
        val out = LinkedHashMap<String?, One>()
        val saved = items.filterIsInstance<ChangeItem.Saved>()
        val together = saved.takeIf { it.size > SAVED_EACH }.orEmpty()
        for (item in items) {
            when (item) {
                is ChangeItem.Saved ->
                    if (together.isEmpty()) out[item.ref] = One(item.ref, "New contact: ${label(item.ref)}", savedLine(item))
                is ChangeItem.MineUp -> out[null] = One(null, HolderText.mineUp(item.delta), listOfNotNull(
                    HolderText.among(holders(item.ids), item.delta),
                    if (item.total > 0) "Now ${HolderText.grouped(item.total)}" else null).joinToString(" · "))
                is ChangeItem.CountUp -> {
                    val text = HolderText.change(item.total, item.delta)
                    val had = out[item.ref]
                    out[item.ref] = One(item.ref, label(item.ref), if (had == null) text else "$text · ${had.text}")
                }
                is ChangeItem.NowKnown -> {
                    val names = holders(item.ids)
                    val text = if (names.isEmpty()) "Now known to someone you know"
                        else "Now known to ${names.take(2).joinToString(" and ")}" + if (names.size > 2) " and ${names.size - 2} more" else ""
                    val had = out[item.ref]
                    out[item.ref] = One(item.ref, label(item.ref), if (had == null) text else "$text · ${had.text}")
                }
            }
        }
        val many = if (together.isEmpty()) null else One(null, "Others have ${HolderText.grouped(together.size)} of your new contacts",
            together.take(2).joinToString(", ") { label(it.ref) } + " and ${HolderText.grouped(together.size - 2)} more", many = true)
        return out.values + listOfNotNull(many)
    }

    /**
     * [label]: the saved name of a number, or its shown number. [saved]: whether it is in the contacts.
     * [holders]: names for holder ids (people the viewer knows).
     */
    fun build(items: List<ChangeItem>, label: (String) -> String, saved: (String) -> Boolean, holders: (List<String>) -> List<String>): ChangeNote? {
        if (items.isEmpty()) return null
        val lines = items.map { item ->
            when (item) {
                is ChangeItem.MineUp -> HolderText.mineUp(item.delta)
                is ChangeItem.Saved -> "New contact: ${label(item.ref)}"
                is ChangeItem.CountUp -> label(item.ref).let { name ->
                    if (saved(item.ref)) HolderText.changeFor(name, item.total, item.delta) else "$name: ${HolderText.change(item.total, item.delta)}"
                }
                is ChangeItem.NowKnown -> {
                    val names = holders(item.ids)
                    if (names.isEmpty()) "${label(item.ref)} is now known to someone you know"
                    else "${label(item.ref)} is now known to ${names.take(2).joinToString(" and ")}" + if (names.size > 2) " and ${names.size - 2} more" else ""
                }
            }
        }
        if (items.size == 1) return ChangeNote(lines[0], "", 1)
        return ChangeNote("${items.size} changes on WhoHas", lines.take(2).joinToString(". ") + if (items.size > 2) ". And ${items.size - 2} more." else ".", items.size)
    }
}
