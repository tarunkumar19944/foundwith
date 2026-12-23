package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTest {

    /** The server refuses any other reason (backend/foundwith/schemas.py, ReportIn). */
    @Test
    fun everyReasonIsOneTheServerTakes() {
        val taken = setOf("fake_name", "impersonation", "offensive", "harassment", "other")
        for (reason in ReportReason.values()) assertTrue(reason.code, reason.code in taken)
        assertEquals(ReportReason.values().size, ReportReason.values().map { it.code }.toSet().size)
    }

    @Test
    fun theWordsAreTheApprovedOnes() {
        assertEquals("Report Raju Sharma", ReportText.menu("Raju Sharma"))
        assertEquals("Why are you reporting Raju Sharma?", ReportText.title("Raju Sharma"))
        assertEquals("We check every report. Raju Sharma won’t be told.", ReportText.note("Raju Sharma"))
        assertEquals(listOf("Fake name", "Pretends to be someone else", "Offensive name", "Something else"),
            ReportReason.values().map { it.label })
    }
}
