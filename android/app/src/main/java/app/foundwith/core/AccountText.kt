package app.foundwith.core

/**
 * The words for deleting an account (docs/WHOHAS_COPY.md, Play's account deletion rule). Each version
 * names only what it sends: call log numbers, the numbers of your calls, or only contacts.
 */
object AccountText {
    fun deleteList(calls: CallsFrom): List<String> = listOf(
        "Your number and name",
        when (calls) {
            CallsFrom.CALL_LOG -> "Your contacts and call log numbers"
            CallsFrom.CALLER_ID -> "Your contacts and the numbers of your calls"
            CallsFrom.NOWHERE -> "Your contact numbers"
        },
        "Your blocked list and settings",
    )

    fun deleteFoot(calls: CallsFrom): String =
        "Other people’s counts go down by one. Your phone’s own " +
            (if (calls == CallsFrom.NOWHERE) "contacts are" else "contacts and call log are") + " not touched. You can’t undo this."

    /** The whole dialog text: what goes, as a list, then what doesn't change. */
    fun deleteDialog(calls: CallsFrom): String =
        "This removes, from WhoHas:\n" + deleteList(calls).joinToString("\n") { "• $it" } + "\n\n" + deleteFoot(calls)

    fun deleted(calls: CallsFrom): String = when (calls) {
        CallsFrom.CALL_LOG -> "Your number, name, contacts and call log numbers are gone from WhoHas."
        CallsFrom.CALLER_ID -> "Your number, name, contacts and the numbers of your calls are gone from WhoHas."
        CallsFrom.NOWHERE -> "Your number, name and contact numbers are gone from WhoHas."
    }
}
