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

    const val CALLS_SENT = "WhoHas sends the numbers of your calls to its server to show who called, " +
        "also when the app is closed. It never hears your calls."
    const val CALLS_SEEN = "Only you see this. Your calls never count for other people."
}
