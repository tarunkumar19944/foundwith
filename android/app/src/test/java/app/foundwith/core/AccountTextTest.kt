package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AccountTextTest {
    @Test
    fun theDialogListsWhatGoes() {
        assertEquals("This removes, from WhoHas:\n• Your number and name\n• Your contacts and call log numbers\n• Your blocked list and settings\n\n" +
            "Other people’s counts go down by one. Your phone’s own contacts and call log are not touched. You can’t undo this.",
            AccountText.deleteDialog(CallsFrom.CALL_LOG))
    }

    @Test
    fun theContactsOnlyVersionNeverMentionsTheCallLog() {
        assertFalse(AccountText.deleteDialog(CallsFrom.NOWHERE).contains("call log"))
        assertFalse(AccountText.deleted(CallsFrom.NOWHERE).contains("call"))
    }

    /** It never reads the call log, so it says what it does send: the numbers of your calls. */
    @Test
    fun theCallerIdVersionSaysTheNumbersOfYourCalls() {
        assertEquals("Your contacts and the numbers of your calls", AccountText.deleteList(CallsFrom.CALLER_ID)[1])
        assertEquals("Your number, name, contacts and the numbers of your calls are gone from WhoHas.", AccountText.deleted(CallsFrom.CALLER_ID))
    }
}
