package app.foundwith.core

/**
 * The data notice on the Allow card, shown before Android asks for contacts and call log: Google
 * Play's "prominent disclosure" (User Data policy). It says what is sent, why, and what others see.
 */
object DataNotice {
    fun text(callLog: Boolean): String =
        // Reassurance first, then what is sent and what others see (Y, 30 Nov 2026: the old first line was
        // the scariest sentence at the most fearful moment). Still Google Play's prominent disclosure.
        if (callLog) {
            "Only phone numbers are sent, from your contacts and call log, to match them. " +
                "The names you saved stay on your phone. People who have your number see your name."
        } else {
            "Only phone numbers are sent, to match them. The names you saved stay on your phone. " +
                "People who have your number see your name."
        }
}
