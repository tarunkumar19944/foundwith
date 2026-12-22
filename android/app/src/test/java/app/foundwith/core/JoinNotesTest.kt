package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One event, one notification (Y, 22 Dec 2026). A phone with a notification panel, played refresh by refresh
 * with the app's own rules: what is in the panel at the end, and how often something popped up.
 */
class JoinNotesTest {
    private val minute = 60_000L

    /** Y's phone: [me] is his own number; the others are contacts. */
    private inner class Phone(var totals: Map<String, Int>, val names: Map<String, String> = mapOf("at" to "At", "ravi" to "Ravi Kumar", "asha" to "Asha", "raju" to "Raju Plumber")) {
        var now = 1_800_000_000_000L
        var members = setOf<String>()
        var linked = setOf<String>()
        /** Who has your number, of the people you know: ref -> holder id. */
        var haveMine = mapOf<String, String>()
        var tellJoins = true
        var tellChanges = true
        /** The panel: what kind of notification for which number -> title, text, when it first showed. */
        val panel = LinkedHashMap<Pair<String, String>, Triple<String, String?, Long>>()
        var popUps = 0
        private var log: ChangeLog? = null

        init { refresh(0) }

        private fun post(kind: String, key: String, title: String, text: String?, shownAt: Long? = null) {
            if (shownAt == null) popUps++ else assertTrue("updated, but not in the panel", panel.containsKey(kind to key))
            panel[kind to key] = Triple(title, text, shownAt ?: now)
        }

        /** As AppModel.notifyNews. */
        fun refresh(later: Long = 5_000L) {
            now += later
            val old = log
            val updated = Changes.update(old ?: ChangeLog(), totals, now, first = old == null, members = members,
                known = mapOf("me" to haveMine.values.toSet()), linkJoined = linked, tracked = names.keys)
            log = updated
            if (old == null) return
            val items = if (tellChanges) ChangeNotes.items(old, updated, "me") else emptyList()
            val joins = if (!tellJoins) emptyList() else JoinNotes.joins(old, updated, { names[it] }, { haveMine[it] },
                { ref, link -> panel[(if (link) "link" else "join") to ref]?.third })
            val plan = JoinNotes.plan(joins, items, updated, "me", counts = tellChanges)
            for (told in plan.joins) {
                val ref = told.join.ref
                if (told.join.link) post("link", ref, LinkJoins.title(listOf(told.join.name)), JoinNotes.linkText(told, totals["me"] ?: 0), told.join.shownAt)
                else post("join", ref, "${told.join.name} joined WhoHas", JoinNotes.text(told), told.join.shownAt)
                if (told.theirs != null) panel.remove("change" to ref)
            }
            val byId = haveMine.entries.associate { it.value to names.getValue(it.key) }
            for (note in ChangeNotes.each(plan.rest, { names[it] ?: "A number" }, { ids -> ids.mapNotNull { byId[it] } })) {
                post("change", note.ref ?: "me", note.title, note.text)
            }
        }

        fun swipeAway(kind: String, key: String) = panel.remove(kind to key)
        val shown get() = panel.values.map { it.first to it.second }
    }

    @Test
    fun ysPhoneOn9DecemberNowGetsOneNotification() {
        // "At joined WhoHas", and 5 seconds later "At · 1 more person has this number · now 4".
        val phone = Phone(mapOf("me" to 22, "at" to 3))
        phone.members = setOf("at"); phone.refresh()
        assertEquals(listOf("At joined WhoHas" to null), phone.shown)
        val first = phone.panel.values.single().third
        phone.totals = mapOf("me" to 22, "at" to 4); phone.refresh()
        assertEquals(listOf("At joined WhoHas" to "4 people have this number now"), phone.shown)
        assertEquals("popped up once", 1, phone.popUps)
        assertEquals("keeps the time it came", first, phone.panel.values.single().third)
    }

    @Test
    fun theSameWhenBothComeAtOnceOrTheCountComesFirst() {
        val atOnce = Phone(mapOf("me" to 22, "at" to 3))
        atOnce.members = setOf("at"); atOnce.totals = mapOf("me" to 22, "at" to 4); atOnce.refresh()
        assertEquals(listOf("At joined WhoHas" to "4 people have this number now"), atOnce.shown)
        assertEquals(1, atOnce.popUps)

        val countFirst = Phone(mapOf("me" to 22, "at" to 3))
        countFirst.totals = mapOf("me" to 22, "at" to 4); countFirst.refresh()
        assertEquals(listOf("At" to "1 more person has this number · now 4"), countFirst.shown)
        countFirst.members = setOf("at"); countFirst.refresh()
        assertEquals(listOf("At joined WhoHas" to "4 people have this number now"), countFirst.shown)   // the count's note went
    }

    @Test
    fun aFriendWhoHasYourNumberIsOneNotificationNotThree() {
        // Was: "Ravi Kumar joined WhoHas · Has your number", "1 more person has your number · Now 23" and
        // "A number · Now known to Ravi Kumar".
        val phone = Phone(mapOf("me" to 22, "ravi" to 5))
        phone.members = setOf("ravi"); phone.haveMine = mapOf("ravi" to "h1"); phone.totals = mapOf("me" to 23, "ravi" to 5)
        phone.refresh()
        assertEquals(listOf("Ravi Kumar joined WhoHas" to "Has your number · 23 people have it now"), phone.shown)
        assertEquals(1, phone.popUps)
        // His number's own count, a moment later: added to the same one, saying whose number.
        phone.totals = mapOf("me" to 23, "ravi" to 6); phone.refresh()
        assertEquals(listOf("Ravi Kumar joined WhoHas" to "Has your number · 23 people have it now · 6 people have Ravi Kumar's number now"), phone.shown)
        assertEquals(1, phone.popUps)
    }

    @Test
    fun whatAJoinDoesNotExplainIsStillTold() {
        val phone = Phone(mapOf("me" to 22, "ravi" to 5, "raju" to 13))
        // Ravi joins with your number; someone you don't know has it since then too; Raju's count went up.
        phone.members = setOf("ravi"); phone.haveMine = mapOf("ravi" to "h1"); phone.totals = mapOf("me" to 24, "ravi" to 5, "raju" to 14)
        phone.refresh()
        assertEquals(setOf("Ravi Kumar joined WhoHas" to "Has your number · 24 people have it now",
            "1 more person has your number" to "Now 24", "Raju Plumber" to "1 more person has this number · now 14"), phone.shown.toSet())
        assertEquals(3, phone.popUps)
    }

    @Test
    fun twoFriendsAtOnceAreTwoNotifications() {
        val phone = Phone(mapOf("me" to 0, "ravi" to 0, "asha" to 0))
        phone.members = setOf("ravi", "asha"); phone.haveMine = mapOf("ravi" to "h1"); phone.totals = mapOf("me" to 1, "ravi" to 0, "asha" to 1)
        phone.refresh()
        assertEquals(setOf("Ravi Kumar joined WhoHas" to "Has your number · 1 person has it now",
            "Asha joined WhoHas" to "1 person has this number now"), phone.shown.toSet())
    }

    @Test
    fun someoneWithYourLinkIsToldOnceAsThat() {
        val phone = Phone(mapOf("me" to 8, "ravi" to 2))
        phone.linked = setOf("ravi"); phone.refresh()                       // signed in with your link
        assertEquals(listOf("Ravi Kumar joined with your link" to "8 people have your number. 2 more and you’re Popular."), phone.shown)
        // He allows contacts a little later. Was: "Ravi Kumar joined WhoHas" and two more.
        phone.members = setOf("ravi"); phone.haveMine = mapOf("ravi" to "h1"); phone.totals = mapOf("me" to 9, "ravi" to 3)
        phone.refresh(40_000)
        assertEquals(listOf("Ravi Kumar joined with your link" to
            "Has your number. 9 people have it now: 1 more and you’re Popular. 3 people have Ravi Kumar's number now."), phone.shown)
        assertEquals(1, phone.popUps)

        // Allowing hours later is news again: your count went up, and by whom. Never "joined WhoHas".
        val later = Phone(mapOf("me" to 8, "ravi" to 2))
        later.linked = setOf("ravi"); later.refresh()
        later.members = setOf("ravi"); later.haveMine = mapOf("ravi" to "h1"); later.totals = mapOf("me" to 9, "ravi" to 2)
        later.refresh(120 * minute)
        assertEquals(setOf("Ravi Kumar joined with your link", "1 more person has your number"), later.shown.map { it.first }.toSet())
        assertEquals("Ravi Kumar · Now 9", later.panel["change" to "me"]?.second)
        assertEquals(2, later.popUps)
    }

    @Test
    fun aStrangerWithYourLink() {
        val phone = Phone(mapOf("me" to 8))
        phone.linked = setOf("x9"); phone.refresh()
        assertEquals(listOf("Someone joined with your link" to "8 people have your number. 2 more and you’re Popular."), phone.shown)
        phone.members = setOf("x9"); phone.refresh()                        // not a contact: nothing more
        assertEquals(1, phone.popUps)
    }

    @Test
    fun laterOrSwipedAwayAChangeGetsItsOwnNotification() {
        val phone = Phone(mapOf("me" to 22, "at" to 3))
        phone.members = setOf("at"); phone.refresh()
        phone.totals = mapOf("me" to 22, "at" to 4); phone.refresh(11 * minute)
        assertEquals(listOf("At joined WhoHas" to null, "At" to "1 more person has this number · now 4"), phone.shown)
        assertEquals(2, phone.popUps)

        val swiped = Phone(mapOf("me" to 22, "at" to 3))
        swiped.members = setOf("at"); swiped.refresh()
        swiped.swipeAway("join", "at")
        swiped.totals = mapOf("me" to 22, "at" to 4); swiped.refresh()
        assertEquals(listOf("At" to "1 more person has this number · now 4"), swiped.shown)
    }

    @Test
    fun theWindowDoesNotSlideAsTheNoteIsUpdated() {
        val phone = Phone(mapOf("me" to 22, "at" to 3))
        phone.members = setOf("at"); phone.refresh()
        phone.totals = mapOf("me" to 22, "at" to 4); phone.refresh(8 * minute)
        assertEquals(1, phone.panel.size)
        phone.totals = mapOf("me" to 22, "at" to 5); phone.refresh(8 * minute)     // 16 minutes after the join
        assertEquals("1 more person has this number · now 5", phone.panel["change" to "at"]?.second)
    }

    @Test
    fun someoneAlreadyOnWhoHasWhoGetsYourNumberIsNamedInYourOwnNote() {
        val phone = Phone(mapOf("me" to 22, "ravi" to 5))
        phone.members = setOf("ravi"); phone.refresh()
        phone.panel.clear(); phone.popUps = 0
        phone.haveMine = mapOf("ravi" to "h1"); phone.totals = mapOf("me" to 23, "ravi" to 5); phone.refresh(60 * minute)
        assertEquals(listOf("1 more person has your number" to "Ravi Kumar · Now 23"), phone.shown)   // was also "A number · Now known to …"
        assertEquals(1, phone.popUps)
    }

    @Test
    fun savingSomeoneWhoHadYourNumberAllAlongIsNoNews() {
        val phone = Phone(mapOf("me" to 22, "ravi" to 5))
        phone.haveMine = mapOf("ravi" to "h1"); phone.refresh()              // you saved him: now you know who he is
        assertTrue(phone.shown.toString(), phone.panel.isEmpty())
    }

    @Test
    fun withASwitchOffNothingIsLostAndNothingIsAdded() {
        // "Friends who join" off: the counts still come on their own.
        val noJoins = Phone(mapOf("me" to 22, "at" to 3))
        noJoins.tellJoins = false
        noJoins.members = setOf("at"); noJoins.haveMine = mapOf("at" to "h1"); noJoins.totals = mapOf("me" to 23, "at" to 4); noJoins.refresh()
        assertEquals(setOf("1 more person has your number" to "At · Now 23", "At" to "1 more person has this number · now 4"), noJoins.shown.toSet())
        // "Changes to your numbers" off: the join says no counts, and isn't touched again.
        val noChanges = Phone(mapOf("me" to 22, "at" to 3))
        noChanges.tellChanges = false
        noChanges.members = setOf("at"); noChanges.haveMine = mapOf("at" to "h1"); noChanges.totals = mapOf("me" to 23, "at" to 4); noChanges.refresh()
        assertEquals(listOf("At joined WhoHas" to "Has your number"), noChanges.shown)
        noChanges.totals = mapOf("me" to 24, "at" to 5); noChanges.refresh()
        assertEquals(listOf("At joined WhoHas" to "Has your number"), noChanges.shown)
        assertEquals(1, noChanges.popUps)
    }

    @Test
    fun nothingToAddIsNothing() {
        assertNull(JoinNotes.text(JoinNotes.Told(JoinNotes.Join("a", "At"), hasYours = false, yours = null, theirs = null)))
    }
}
