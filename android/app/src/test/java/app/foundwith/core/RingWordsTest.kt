package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the card says while the phone rings, now with the caller's name (22 Dec 2026). */
class RingWordsTest {
    private fun words(contact: String? = null, saved: Boolean = contact != null, own: String? = null, popular: String? = null,
                      known: List<String> = emptyList(), total: Int = 0, lowerBound: Boolean = false, hidden: Boolean = false) =
        Ringing.words(contact, saved, own, popular, known, total, lowerBound, hidden)

    @Test
    fun yourOwnContactIsNamedAsYouSavedThem() {
        val w = words(contact = "Dr. Anand (Work)", own = "Anand K", known = listOf("Priya"), total = 4)
        assertEquals(ShownName("Dr. Anand (Work)", NameSource.CONTACT), w.name)
        assertNull(w.name!!.tag)
        assertEquals("Known to Priya and 3 more", w.title)
        assertEquals("4 people on WhoHas · Not popular", w.line)
        assertEquals("Dr. Anand (Work)", w.noteTitle)
        assertEquals("No one else on WhoHas has this number", words(contact = "Amma").title)
    }

    @Test
    fun aStrangerWhoGaveWhoHasANameIsNamedAndMarked() {
        val w = words(own = "Ravi Kumar", known = listOf("Priya", "Meena"), total = 2)
        assertEquals("Ravi Kumar", w.name!!.text)
        assertEquals("their own name", w.name!!.tag)
        assertEquals("Known to Priya and Meena", w.title)
        assertEquals("Ravi Kumar (their own name)", w.noteTitle)
        assertFalse(w.line!!.contains(Ringing.CAREFUL))                      // people you know have it
    }

    @Test
    fun aTypedNameNobodyYouKnowBacksUpComesWithTheWarning() {
        // Anyone can call themselves a bank.
        val some = words(own = "HDFC Bank", total = 3)
        assertEquals(Ringing.NONE_OF_YOURS, some.title)
        assertEquals("3 people on WhoHas have it · Not popular\n${Ringing.CAREFUL}", some.line)
        val none = words(own = "HDFC Bank")
        assertEquals("HDFC Bank", none.name!!.text)
        assertEquals(Ringing.CAREFUL, none.line)
    }

    @Test
    fun withoutANameItIsAsBefore() {
        val w = words(known = listOf("Priya"), total = 1)
        assertNull(w.name)
        assertEquals("Known to Priya", w.title)
        assertEquals("1 person on WhoHas · Not popular", w.line)
        assertEquals("Known to Priya", w.noteTitle)
        assertEquals("1 person on WhoHas has it · Not popular", words(total = 1).line)
        assertEquals("10,000+ people on WhoHas have it · Highly popular", words(total = 10_000, lowerBound = true).line)
        assertEquals(RingWords(null, Ringing.NONE_OF_YOURS, Ringing.CAREFUL), words())
    }

    @Test
    fun aNumberTakenOutShowsOnlyYourOwnNameForIt() {
        assertEquals(RingWords(null, "WhoHas can't show this number"), words(own = "Ravi Kumar", total = 5, hidden = true))
        assertEquals("Ravi", words(contact = "Ravi", own = "Ravi Kumar", hidden = true).name!!.text)
    }

    @Test
    fun aContactSavedWithoutANameIsNotNamedByItsNumber() {
        assertNull(Ringing.contact("+91 77609 34418"))
        assertNull(Ringing.contact(null))
        val w = words(contact = "+91 77609 34418", own = "Ravi Kumar")
        assertEquals("their own name", w.name!!.tag)
        assertTrue(w.line == null)                                           // it's your contact: no warning
    }
}
