package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAndChangesTest {
    @Test
    fun searchKnowsNumbersFromNames() {
        assertEquals(SearchQuery.Empty, SearchInput.classify("  "))
        assertEquals(SearchQuery.Name("Ravi"), SearchInput.classify("Ravi"))
        assertEquals(SearchQuery.Mobile("+919845172046"), SearchInput.classify("98451 72046"))
        assertEquals(SearchQuery.Mobile("+919845172046"), SearchInput.classify("+91-98451-72046"))
        assertEquals(SearchQuery.Mobile("+919845172046"), SearchInput.classify("०९८४५१७२०४६"))
        assertEquals(SearchQuery.Incomplete, SearchInput.classify("98"))
        // Every kind of number (23 Nov 2026): a landline is searched at once; short and foreign
        // numbers wait for the Search button.
        assertEquals(SearchQuery.Mobile("+914426634410"), SearchInput.classify("044 2663 4410"))
        assertEquals(SearchQuery.Mobile("+9198451", auto = false), SearchInput.classify("98451"))
        assertEquals(SearchQuery.Mobile("+971501234567", auto = false), SearchInput.classify("+971 50 123 4567"))
        assertEquals(SearchQuery.Mobile("+91121", auto = false), SearchInput.classify("121"))
        assertTrue(SearchInput.matches("Ravi Kumar (Work)", "ra ku"))
        assertTrue(SearchInput.matches("Dr. Anand", "anand"))
        assertFalse(SearchInput.matches("Ravi Kumar", "kumarr"))
    }

    @Test
    fun changesAreCountedFromWhatThePersonLastSaw() {
        val day = 24 * 60 * 60 * 1000L
        var log = Changes.update(ChangeLog(), mapOf("kiran" to 9, "suresh" to 12), now = 0, first = true)
        assertEquals(emptyMap<String, CountChange>(), log.changes)
        log = Changes.update(log, mapOf("kiran" to 12, "suresh" to 12, "new" to 3), now = 1000)
        assertEquals(CountChange("kiran", 9, 12, 1000), log.changes["kiran"])
        assertNull(log.changes["new"])                                  // a new card isn't "more people"
        log = Changes.update(log, mapOf("kiran" to 13, "suresh" to 12, "new" to 3), now = 2000)
        assertEquals(CountChange("kiran", 9, 13, 2000), log.changes["kiran"])   // still counted from 9
        log = Changes.update(log, mapOf("kiran" to 11, "suresh" to 12, "new" to 3), now = 3000)
        assertEquals(CountChange("kiran", 9, 11, 2000), log.changes["kiran"])   // shrank, same time
        log = Changes.update(log, mapOf("kiran" to 9, "suresh" to 12, "new" to 3), now = 4000)
        assertNull(log.changes["kiran"])                                   // nothing left of it
        log = Changes.update(log, mapOf("suresh" to 16, "new" to 3), now = 5000)
        assertEquals(4, log.changes["suresh"]?.delta)
        assertEquals(setOf("suresh"), Changes.update(log, mapOf("suresh" to 16), now = 5000 + 6 * day).changes.keys)
        assertEquals(emptySet<String>(), Changes.update(log, mapOf("suresh" to 16), now = 5000 + 8 * day).changes.keys)
    }

    @Test
    fun updatesAreNewestFirstWithDotsForWhatsNew() {
        val rows = UpdatesFeed.rows(callKeys = listOf("call" to 500L, "old call" to 50L), changeKeys = listOf("kiran" to 300L, "call" to 100L),
            lastOpenedAt = 200, startOfToday = 250)
        assertEquals(listOf("call", "kiran", "old call"), rows.map { it.key })
        assertEquals(listOf(true, true, false), rows.map { it.isNew })
        assertEquals(listOf(true, true, false), rows.map { it.isToday })
    }

    @Test
    fun contactEntriesCarryTheirName() {
        val entry = ContactEntry.encode("98451 72046", " Mahesh Electricals ")
        assertEquals("98451 72046", ContactEntry.raw(entry))
        assertEquals("Mahesh Electricals", ContactEntry.name(entry))
        assertEquals("98451 72046", ContactEntry.encode("98451 72046", "98451 72046"))     // a number isn't a name
        assertNull(ContactEntry.name("98451 72046"))
        assertEquals("+919845172046", ContactEntry.normaliser(entry))
        // Renaming a contact is an add (with the new name) and no removal: the number is still there.
        val before = Snapshot(contacts = setOf(ContactEntry.encode("98451 72046", "Mahesh")))
        val after = Snapshot(contacts = setOf(ContactEntry.encode("98451 72046", "Mahesh Electricals")))
        val diff = SnapshotDiff.diff(before, after, ContactEntry.normaliser)
        assertEquals(listOf(ContactEntry.encode("98451 72046", "Mahesh Electricals")), diff.contactsAdded)
        assertEquals(emptyList<String>(), diff.contactsRemoved)
    }

    @Test
    fun fullSyncWeekly() {
        val week = 7 * 24 * 60 * 60 * 1000L
        assertTrue(SyncPolicy.fullDue(0, 100))
        assertFalse(SyncPolicy.fullDue(1000, 1000 + week - 1))
        assertTrue(SyncPolicy.fullDue(1000, 1000 + week))
    }

    @Test
    fun joinsAndNewlyKnownPeopleAreNoticedAfterTheFirstLook() {
        val t = mapOf("mine" to 5, "priya" to 3, "caller" to 2)
        var log = Changes.update(ChangeLog(), t, now = 0, first = true, members = setOf("meena"), known = mapOf("mine" to setOf("m1")))
        assertEquals(emptyMap<String, Long>(), log.joined)
        log = Changes.update(log, t, now = 100, members = setOf("meena", "priya"), known = mapOf("mine" to setOf("m1", "p1"), "caller" to setOf("k1")))
        assertEquals(setOf("priya"), log.joined.keys)
        assertEquals(listOf("p1"), log.gains["mine"]?.ids)
        assertEquals(null, log.gains["caller"])                     // first time tracked: only the baseline
        log = Changes.update(log, t, now = 200, members = setOf("meena", "priya"), known = mapOf("mine" to setOf("m1", "p1", "s1"), "caller" to setOf("k1", "k2")))
        assertEquals(listOf("p1", "s1"), log.gains["mine"]?.ids)
        assertEquals(listOf("k2"), log.gains["caller"]?.ids)
        // Old logs without members or known ids start tracking without reporting everyone as new.
        val old = Changes.update(ChangeLog(baseline = t), t, now = 300, members = setOf("meena", "priya"), known = mapOf("mine" to setOf("m1")))
        assertEquals(emptyMap<String, Long>(), old.joined)
        assertEquals(emptyMap<String, KnownGain>(), old.gains)
    }

    @Test
    fun theFirstPersonToHaveANumberYouHaveIsAChange() {
        // 30 Nov 2026, the timing test: a number nobody else had has no card, so its first holder
        // was taken as "a new card" and nobody was told. Numbers the phone already had are tracked.
        val t = 1_000_000L
        val start = Changes.update(ChangeLog(), mapOf("r1" to 3), t, first = true, tracked = setOf("r1", "shop"))
        val next = Changes.update(start, mapOf("r1" to 3, "shop" to 1), t + 60_000, tracked = setOf("r1", "shop", "new"))
        assertEquals(CountChange("shop", 0, 1, t + 60_000), next.changes["shop"])
        // A number just saved on the phone, with a card from the start, is new, not a change.
        val after = Changes.update(next, mapOf("r1" to 3, "shop" to 1, "fresh" to 4), t + 120_000, tracked = setOf("r1", "shop", "new", "fresh"))
        assertEquals(null, after.changes["fresh"])
        // A tracked number with nobody: its first holder later is a change too.
        val later = Changes.update(after, mapOf("r1" to 3, "shop" to 1, "fresh" to 4, "new" to 2), t + 180_000)
        assertEquals(CountChange("new", 0, 2, t + 180_000), later.changes["new"])
    }

    /** A notification for every change, in the call log and the contacts (Y, 2 Jan 2027). */
    @Test fun contactsYouSaveAndCallersWhoGetTheirFirstPersonAreNews() {
        val t = 1_000_000L
        val start = Changes.update(ChangeLog(), mapOf("mum" to 3), t, first = true, tracked = setOf("mum", "caller"), contacts = setOf("mum"))
        assertEquals(emptyMap<String, Long>(), start.saved)
        // "raju" has people, "asha" has nobody yet; "caller", only in the call log, gets the first one.
        val next = Changes.update(start, mapOf("mum" to 3, "raju" to 5, "caller" to 1), t + 60_000,
            tracked = setOf("mum", "raju", "asha", "caller"), contacts = setOf("mum", "raju", "asha"))
        assertEquals(mapOf("raju" to t + 60_000), next.saved)
        assertEquals(mapOf("caller" to CountChange("caller", 0, 1, t + 60_000)), next.changes)
        assertEquals(setOf(ChangeItem.CountUp("caller", 1, 1), ChangeItem.Saved("raju", 5)), ChangeNotes.items(start, next, "me").toSet())
        // Nothing new at the next look, and "asha" gets her first person later.
        val same = Changes.update(next, mapOf("mum" to 3, "raju" to 5, "caller" to 1), t + 120_000,
            tracked = setOf("mum", "raju", "asha", "caller"), contacts = setOf("mum", "raju", "asha"))
        assertEquals(emptyList<ChangeItem>(), ChangeNotes.items(next, same, "me"))
        val later = Changes.update(same, mapOf("mum" to 3, "raju" to 5, "caller" to 1, "asha" to 1), t + 180_000,
            tracked = setOf("mum", "raju", "asha", "caller"), contacts = setOf("mum", "raju", "asha"))
        assertEquals(listOf<ChangeItem>(ChangeItem.CountUp("asha", 1, 1)), ChangeNotes.items(same, later, "me"))
        // Deleted again, and after a week, it's gone.
        assertEquals(emptyMap<String, Long>(), Changes.update(next, mapOf("mum" to 3), t + 70_000, contacts = setOf("mum")).saved)
        assertEquals(emptyMap<String, Long>(), Changes.update(next, mapOf("mum" to 3, "raju" to 5), t + 8 * 24 * 3_600_000L, contacts = setOf("mum", "raju")).saved)
    }

    /** A caller whom others have, saved as a contact: one notification, also when the count went up with it. */
    @Test fun aCallerSavedAsAContactIsOneNotification() {
        val t = 1_000_000L
        val start = Changes.update(ChangeLog(), mapOf("raju" to 5, "mum" to 1), t, first = true, contacts = setOf("mum"))
        val next = Changes.update(start, mapOf("raju" to 6, "mum" to 1), t + 60_000, contacts = setOf("mum", "raju"))
        assertEquals(listOf<ChangeItem>(ChangeItem.Saved("raju", 6)), ChangeNotes.items(start, next, "me"))
        // Your own number, saved as "Me", isn't.
        val me = Changes.update(start, mapOf("raju" to 5, "mum" to 1, "me" to 9), t + 60_000, contacts = setOf("mum", "me"))
        assertEquals(emptyList<ChangeItem>(), ChangeNotes.items(start, me, "me"))
    }

    /** Contacts only just allowed, the version for Google Play, and a phone that updates to this: nobody saved anything now. */
    @Test fun contactsThatWereThereAllAlongAreNotNews() {
        val t = 1_000_000L
        val totals = mapOf("raju" to 5, "mum" to 1)
        for (before in listOf<Set<String>?>(null, emptySet()))
            assertEquals(emptyMap<String, Long>(), Changes.update(ChangeLog(baseline = totals, contacts = before), totals, t, contacts = setOf("raju", "mum")).saved)
        assertEquals(emptyMap<String, Long>(), Changes.update(ChangeLog(baseline = totals, contacts = setOf("mum")), totals, t).saved)
    }

    /** "Your calls count too" was answered (2 Jan 2027): every count can jump at once, and that is no news. */
    @Test fun whenCallsStartToCountTheJumpIsNotNews() {
        val t = 1_000_000L
        val before = ChangeLog(baseline = mapOf("raju" to 5, "mum" to 1, "shop" to 4),
            changes = mapOf("raju" to CountChange("raju", 3, 5, t), "shop" to CountChange("shop", 1, 4, t)),
            joined = mapOf("mum" to t), known = mapOf("me" to setOf("p1")), contacts = setOf("mum"), tracked = setOf("raju", "mum", "x"))
        val on = Changes.rebase(before, mapOf("raju" to 9, "mum" to 2, "shop" to 6, "x" to 3), t + 1_000, known = mapOf("me" to setOf("p1", "p2")))
        assertEquals(CountChange("raju", 7, 9, t), on.changes["raju"])                 // still "2 more people", now up to 9
        assertEquals(emptyList<ChangeItem>(), ChangeNotes.items(on, Changes.update(on, mapOf("raju" to 9, "mum" to 2, "shop" to 6, "x" to 3), t + 2_000, known = mapOf("me" to setOf("p1", "p2"))), "me"))
        assertEquals(before.joined, on.joined)
        // From there on, one more is one more.
        val next = Changes.update(on, mapOf("raju" to 10, "mum" to 2, "shop" to 6, "x" to 3), t + 3_000)
        assertEquals(listOf<ChangeItem>(ChangeItem.CountUp("raju", 1, 10)), ChangeNotes.items(on, next, "me"))
        // Turned off again: counts fall, and a change that only calls had made goes.
        val off = Changes.rebase(next, mapOf("raju" to 5, "shop" to 1), t + 4_000)
        assertEquals(CountChange("raju", 2, 5, t + 3_000), off.changes["raju"])
        assertEquals(setOf("raju"), off.changes.keys)
    }

    /** A join shows when they joined, not when the phone noticed (Y, 30 Nov 2026: Muneer at 8:45 am). */
    @Test fun joinKeepsTheirOwnTime() {
        val day = 24 * 60 * 60 * 1000L
        val now = 100 * day
        var log = Changes.update(ChangeLog(), emptyMap(), now = 0, first = true, members = setOf("meena"))
        log = Changes.update(log, emptyMap(), now = now, members = setOf("meena", "muneer", "old"),
            memberSince = mapOf("muneer" to now - 2 * 60 * 60 * 1000L, "old" to now - 30 * day))
        assertEquals(now - 2 * 60 * 60 * 1000L, log.joined["muneer"])
        // Joined a month ago and only just saved: not news.
        assertEquals(null, log.joined["old"])
    }

    /** First open of Updates on a new account: every row is New, as the red total said (30 Nov 2026). */
    @Test fun firstOpenMarksEveryRowNew() {
        val quiet = UpdateItem("+919000000001", null, null)
        val opened = UpdateItem("+919000000002", null, null)
        val news = UpdatesOrder.newSince(listOf(quiet, opened), UpdatesOrder.FIRST_OPEN, mapOf("+919000000002" to 5L))
        assertEquals(listOf(quiet), news)
        assertEquals(emptyList<UpdateItem>(), UpdatesOrder.newSince(listOf(quiet), 100L))
    }

    /** Someone who joined days ago and only now became your contact isn't "joined" news (Y, 1 Dec 2026). */
    @Test fun oldJoinNoticedLateIsNotNews() {
        val day = 24 * 60 * 60 * 1000L
        var log = Changes.update(ChangeLog(), emptyMap(), now = 10 * day, first = true, members = emptySet())
        log = Changes.update(log, emptyMap(), now = 13 * day, members = setOf("old", "fresh"),
            memberSince = mapOf("old" to 9 * day, "fresh" to 13 * day - 60_000L))   // old joined before the last check
        assertEquals(null, log.joined["old"])
        assertEquals(13 * day - 60_000L, log.joined["fresh"])
        assertEquals(13 * day, log.checkedAt)
    }
}
