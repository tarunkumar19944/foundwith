package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AskOrderTest {
    @Test
    fun favouritesThenContactsThenAnyoneNotSavedAnyMore() {
        val people = listOf(
            KnownPerson("1", "Zoya", null, inContacts = true),
            KnownPerson("2", "Naveen", null, inContacts = false),
            KnownPerson("3", "Priya (Office)", null, inContacts = true),
            KnownPerson("4", "Meena", null, inContacts = true, starred = true),
            KnownPerson("5", "anil", null, inContacts = true),
            KnownPerson("6", "Bala", null, inContacts = false),
            KnownPerson("7", "+91 98450 77777", null, inContacts = false),
            KnownPerson("3", "Priya (Office)", null, inContacts = true),   // twice: shown once
        )
        val ordered = AskOrder.order(people)
        assertEquals(listOf("Meena", "anil", "Priya (Office)", "Zoya", "Bala", "Naveen", "+91 98450 77777"), ordered.map { it.first.name })
        assertEquals(listOf(AskWhy.FAVOURITE, AskWhy.CONTACT, AskWhy.CONTACT, AskWhy.CONTACT, AskWhy.NOT_SAVED, AskWhy.NOT_SAVED, AskWhy.NOT_SAVED),
            ordered.map { it.second })
        assertEquals(listOf("In your contacts · favourite", "In your contacts", "In your call log", "Not in your contacts"), AskWhy.entries.map { it.hint })
    }

    /** The full version (Y, 2 Jan 2027: "It's not showing with call log person"). */
    @Test
    fun peopleFromTheCallLogComeAfterTheContacts() {
        val people = listOf(
            KnownPerson("1", "+91 91878 15819", "+919187815819", inContacts = false, inCalls = true),
            KnownPerson("2", "Bala", null, inContacts = false),                                       // deleted from the contacts, no call either
            KnownPerson("3", "Anand", null, inContacts = false, inCalls = true),
            KnownPerson("4", "Zoya", null, inContacts = true),
        )
        val ordered = AskOrder.order(people)
        assertEquals(listOf("Zoya", "Anand", "+91 91878 15819", "Bala"), ordered.map { it.first.name })
        assertEquals(listOf(AskWhy.CONTACT, AskWhy.CALL_LOG, AskWhy.CALL_LOG, AskWhy.NOT_SAVED), ordered.map { it.second })
        assertEquals("Known to Zoya, Anand and 2 more", HolderText.knownTo(ordered.map { it.first.name }.take(3), 4))
        assertEquals("Known to +91 91878 15819", HolderText.knownTo(listOf("+91 91878 15819"), 1))
    }
}
