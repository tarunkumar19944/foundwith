package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotosTest {
    private val number = "+917760934418"

    @Test
    fun askShowsTheNumberAndThatYouKnowIt() {
        val photo = Photos.ask(number, null, "Kiran Sharma", askedSaved = true, total = 5)
        assertEquals(listOf("Whose number", "is this?"), photo.headline)
        assertFalse(photo.blueFirst)
        assertEquals("+91 77609 34418", photo.number)
        assertEquals("Known to you and 4 more", photo.known)
        assertEquals("KS", photo.initials)
        assertFalse("they are on WhoHas: no word about what it does", photo.band)
        assertEquals("Known to you", Photos.ask(number, null, null, askedSaved = true, total = 1).known)
        assertEquals("Known to you and 9,999+ more", Photos.ask(number, null, null, true, total = 10_000, lowerBound = true).known)
    }

    /** A caller who rang both of you is in both call logs: the person asked doesn't know them. */
    @Test
    fun knownToYouOnlyWhenTheySavedIt() {
        assertEquals("You and 4 more have it", Photos.ask(number, null, null, askedSaved = false, total = 5).known)
        assertEquals("You and 1 more have it", Photos.ask(number, null, null, askedSaved = false, total = 2).known)
        assertEquals("You have it too", Photos.ask(number, null, null, askedSaved = false, total = 1).known)
        // An older server, or a card kept from before: not known, so not claimed.
        assertEquals("You and 4 more have it", Photos.ask(number, null, null, askedSaved = null, total = 5).known)
        assertEquals("You and 9,999+ more have it", Photos.ask(number, null, null, false, total = 10_000, lowerBound = true).known)
    }

    @Test
    fun askAsksByNameWhenTheOwnerGaveOne() {
        assertEquals(listOf("Do you know", "Raju Sharma?"), Photos.ask(number, " Raju Sharma ", null, true, 3).headline)
        assertEquals(listOf("Whose number", "is this?"), Photos.ask(number, " ", null, true, 3).headline)
    }

    @Test
    fun theCircleHasLettersOrAPerson() {
        assertNull(Photos.ask(number, null, null, true, 5).initials)
        assertNull(Photos.ask(number, null, "  ", true, 5).initials)
        assertNull("nothing to spell", Photos.ask(number, null, "123", true, 5).initials)
        assertFalse(Photos.ask(number, null, null, true, 5).crowd)
        assertEquals("P", Photos.ask(number, null, "Priya", true, 5).initials)
    }

    @Test
    fun joinCountsTheSenderAndNamesOnlyThem() {
        val photo = Photos.join(number, others = 64, senderName = "Tarun")
        assertEquals(listOf("65 people", "have your", "number"), photo.headline)
        assertTrue(photo.blueFirst)
        assertEquals("+91 77609 34418", photo.number)
        assertEquals("Known to Tarun and 64 more", photo.known)
        assertEquals("T", photo.initials)
        assertFalse(photo.crowd)
        assertTrue("they aren't on WhoHas yet", photo.band)
        assertEquals("Known to Tarun and 1 more", Photos.join(number, 1, senderName = "Tarun").known)
        assertEquals("2 people", Photos.join(number, 1, senderName = "Tarun").headline.first())
        assertEquals("1,20,001 people", Photos.join(number, 1_20_000).headline.first())
    }

    @Test
    fun joinWithACappedCountOrWithoutAName() {
        val capped = Photos.join(number, 10_000, lowerBound = true, senderName = "Dr. Anand")
        assertEquals("10,000+ people", capped.headline.first())
        assertEquals("Known to Dr. Anand and 10,000+ more", capped.known)
        val nameless = Photos.join(number, 64)
        assertEquals("Known to 65 people", nameless.known)
        assertNull(nameless.initials)
        assertTrue(nameless.crowd)
        assertEquals("Known to 2 people", Photos.join(number, 1, senderName = " ").known)
    }
}
