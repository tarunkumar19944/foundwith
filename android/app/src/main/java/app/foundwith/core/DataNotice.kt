package app.foundwith.core

/**
 * What WhoHas sends and who sees it, on the card right before Android's question for it: Google Play's
 * "prominent disclosure" (User Data policy). It has to say what is sent, why, that it also happens in
 * the background, and what other people see. Words approved by Y, 23 Dec 2026, after Google rejected the
 * app; the one line that was here since 30 Nov said too little. Keep it true to the server's rules.
 */
object DataNotice {
    const val CONTACTS_SENT = "WhoHas sends the phone numbers in your contacts to its server to match them, " +
        "also when the app is closed. Saved names stay on your phone."
    const val CONTACTS_SEEN = "If someone who knows you looks up a number you have, they see your name."

    /**
     * CONTACTS_SEEN on a new account's first screen when WhoHas may read this phone's call log already (another number
     * was signed in before): the call log's own card doesn't come then, and calls count too (full version, 2 Jan 2027).
     */
    const val BOTH_SEEN = "If someone who knows you, or had a call with you, looks up a number you have or had a call with, they see your name."

    const val CALLS_SENT = "WhoHas sends the numbers of your calls to its server to show who called, " +
        "also when the app is closed. It never hears your calls."
    const val CALLS_SEEN = "Only you see this. Your calls never count for other people."

    /**
     * In CALLS_SEEN's place in the full version, which isn't on Google Play (Y, 2 Jan 2027): there, calls count
     * for other people like contacts do, as soon as the call log is allowed on this card. Nothing else asks.
     * And someone in your call log is then someone you know, and the other way round: both are named.
     */
    const val CALLS_COUNT = "Your calls count too: someone who knows you, or had a call with you, " +
        "sees your name on numbers you have or had a call with. Others see only how many."
    const val CALLS_COUNT_WHO = "Only between people whose calls count too. You can turn this off any time in Settings."

    /** The same for the version that is the caller ID app instead of reading the call log (24 Dec 2026). */
    const val CALLER_SENT = "WhoHas sends the number of each call to its server to show who has it, " +
        "also when the app is closed. It never hears your calls."
}
