package app.foundwith.core

/**
 * What WhoHas says while the phone rings, as the card or the notification. [name]: who is calling; null when
 * there is only the number, which the card has at its top. [title]: who you know has the number. [line]: the
 * small line under it.
 */
data class RingWords(val name: ShownName?, val title: String, val line: String? = null) {
    /** A notification has no place for the small grey tag beside the name, so it's in brackets there. */
    val noteTitle: String get() = name?.let { it.text + (it.tag?.let { tag -> " ($tag)" } ?: "") } ?: title
}

/**
 * The caller's name on every call WhoHas may name (Y, 8 and 22 Dec 2026): your own contact's name, or the
 * name the caller typed into WhoHas, marked "their own name" because anyone can type anything there. Never
 * the names other people saved (Google Play's contacts policy; the server doesn't send them), and not the
 * one the phone company sends: Android keeps that to its own phone app.
 */
object Ringing {
    const val CHECKING = "Checking who you know has it…"
    const val CAREFUL = "Be careful if they ask for money or an OTP"
    const val NONE_OF_YOURS = "None of your people have this number"
    const val AFTER_THE_CALL = "WhoHas will tell you after the call"

    /** The name to show as soon as the phone rings, before the server has answered: only your own contact's. */
    fun contact(contactName: String?): ShownName? = Naming.of(contactName, null, null, null).takeUnless { it.isNumber }

    /**
     * [saved]: the number is in your contacts. [known]: the names of people you know who have it, in order.
     * [hidden]: the number was taken out of WhoHas, so WhoHas says nothing of its own about it.
     */
    fun words(
        contactName: String?,
        saved: Boolean,
        ownerName: String?,
        popularName: String?,
        known: List<String>,
        total: Int,
        lowerBound: Boolean = false,
        hidden: Boolean = false,
    ): RingWords {
        if (hidden) return RingWords(contact(contactName), "WhoHas can't show this number")
        val name = Naming.of(contactName, ownerName, popularName, null).takeUnless { it.isNumber }
        val people = "${HolderText.count(total, lowerBound)} on WhoHas"
        val level = Levels.of(total, lowerBound).label
        return when {
            known.isNotEmpty() -> RingWords(name, HolderText.knownTo(known, total, lowerBound), "$people · $level")
            total > 0 -> {
                val line = "$people ${if (total == 1 && !lowerBound) "has" else "have"} it · $level"
                // A name makes a stranger sound trustworthy, and they typed it themselves.
                RingWords(name, NONE_OF_YOURS, if (name != null && !saved) "$line\n$CAREFUL" else line)
            }
            saved -> RingWords(name, "No one else on WhoHas has this number")
            else -> RingWords(name, NONE_OF_YOURS, CAREFUL)
        }
    }
}
