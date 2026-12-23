package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AskOrderTest {
    @Test
    fun favouritesThenContactsThenPeopleOnlyInTheCallLog() {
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
        assertEquals(listOf(AskWhy.FAVOURITE, AskWhy.CONTACT, AskWhy.CONTACT, AskWhy.CONTACT, AskWhy.FROM_CALLS, AskWhy.FROM_CALLS, AskWhy.FROM_CALLS),
            ordered.map { it.second })
        assertEquals(listOf("In your contacts · favourite", "In your contacts", "In your call log"), AskWhy.entries.map { it.hint })
    }
}
