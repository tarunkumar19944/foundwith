package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChangeNotesTest {
    private val old = ChangeLog(changes = mapOf("a" to CountChange("a", 3, 5, 1L)), gains = emptyMap())
    private fun build(items: List<ChangeItem>) = ChangeNotes.build(items, label = { "L$it" }, saved = { it == "a" }, holders = { it })

    @Test
    fun oneChangeSaysWhatItIsAndSeveralAreMerged() {
        val updated = ChangeLog(changes = mapOf("a" to CountChange("a", 3, 8, 2L), "me" to CountChange("me", 20, 22, 2L)))
        val items = ChangeNotes.items(old, updated, mineRef = "me")
        assertEquals(2, items.size)
        val note = build(items)!!
        assertEquals("2 changes on WhoHas", note.title)
        assertNull(build(emptyList()))
        assertEquals(1, build(listOf(ChangeItem.MineUp(2)))!!.count)
    }

    @Test
    fun nothingNewMeansNothing() {
        assertEquals(emptyList<ChangeItem>(), ChangeNotes.items(old, old, null))
        assertEquals(emptyList<ChangeItem>(), ChangeNotes.items(null, old, null))
    }

    @Test
    fun eachChangeIsItsOwnNotification() {
        val items = listOf(ChangeItem.MineUp(1, 23), ChangeItem.CountUp("a", 2, 14), ChangeItem.NowKnown("b", listOf("Kiran Sir")),
            ChangeItem.NowKnown("a", listOf("Meena")))
        val notes = ChangeNotes.each(items, label = { "L$it" }, holders = { it })
        assertEquals(3, notes.size)                                     // "a" twice: one notification
        assertEquals(ChangeNotes.One(null, "1 more person has your number", "Now 23"), notes[0])
        assertEquals("La", notes[1].title)
        assertEquals("Now known to Meena · 2 more people have this number · now 14", notes[1].text)
        assertEquals(ChangeNotes.One("b", "Lb", "Now known to Kiran Sir"), notes[2])
    }

    @Test
    fun yourOwnNumberIsOneNotificationThatSaysWhoItWas() {
        // It used to be two: "1 more person has your number", and "A number · Now known to Ravi" (22 Dec 2026).
        val before = ChangeLog(changes = emptyMap(), gains = emptyMap())
        val after = ChangeLog(changes = mapOf("me" to CountChange("me", 22, 25, 2L)), gains = mapOf("me" to KnownGain("me", listOf("Ravi Kumar"), 2L)))
        val items = ChangeNotes.items(before, after, mineRef = "me")
        assertEquals(listOf(ChangeItem.MineUp(3, 25, listOf("Ravi Kumar"))), items)
        assertEquals(listOf(ChangeNotes.One(null, "3 more people have your number", "Ravi Kumar and 2 more · Now 25")),
            ChangeNotes.each(items, label = { "A number" }, holders = { it }))
        // Someone you know only by number has no name to say.
        assertEquals("Now 25", ChangeNotes.each(items, label = { "" }, holders = { emptyList() }).single().text)
    }

    /** You save a contact whom others have too (Y, 2 Jan 2027). Many at once are one notification. */
    @Test
    fun newContactsAreTold() {
        fun saved(n: Int) = (1..n).map { ChangeItem.Saved("c$it", it + 1) }
        val one = ChangeNotes.each(saved(1), label = { "Raju Plumber" }, holders = { it }, savedLine = { HolderText.haveThis(it.total) + " · You know Priya" })
        assertEquals(listOf(ChangeNotes.One("c1", "New contact: Raju Plumber", "2 people have this number · You know Priya")), one)
        assertEquals(3, ChangeNotes.each(saved(3), label = { it }, holders = { it }).size)
        val many = ChangeNotes.each(saved(12) + ChangeItem.CountUp("x", 1, 4), label = { it.uppercase() }, holders = { it })
        assertEquals(listOf("X", "Others have 12 of your new contacts"), many.map { it.title })
        assertEquals(ChangeNotes.One(null, "Others have 12 of your new contacts", "C1, C2 and 10 more", many = true), many.last())
    }
}
