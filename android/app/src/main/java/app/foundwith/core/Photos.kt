package app.foundwith.core

/**
 * The words on the photo that goes with Ask and Tell (Y, 23 Dec 2026), drawn by ui/PersonPhoto: a
 * big headline, the number, and one blue line under it with who knows it.
 */
data class PhotoWords(
    val headline: List<String>,
    /** The headline's first line is blue: a count of people. */
    val blueFirst: Boolean,
    val number: String,
    /** The blue line under the number. */
    val known: String,
    /** The letters in its blue circle; null draws a person there, or a few people ([crowd]). */
    val initials: String?,
    val crowd: Boolean = false,
    /** The band at the bottom with what WhoHas does: only for someone who isn't on it yet (Y, 23 Dec 2026). */
    val band: Boolean = false,
)

/**
 * The same rules as [Messages]: they speak to the person who gets the photo, every count is the
 * real one, and nobody else is ever named, only the reader ("you") and the sender.
 */
object Photos {
    /**
     * Ask, about any number that isn't in the sender's contacts. [askedName]: the name the person
     * asked chose on WhoHas, for the circle (never what the sender calls them). [askedSaved]: they
     * have the number in their contacts; only then "Known to you", since a caller who is just in
     * their call log is nobody they know. [total]: everyone but the sender who has it, them included.
     */
    fun ask(e164: String, ownerName: String?, askedName: String?, askedSaved: Boolean?, total: Int, lowerBound: Boolean = false): PhotoWords {
        val owner = ownerName?.trim()?.takeIf { it.isNotEmpty() }
        val rest = total - 1
        val more = if (rest > 0) HolderText.grouped(rest) + (if (lowerBound) "+" else "") + " more" else null
        return PhotoWords(
            headline = if (owner != null) listOf("Do you know", "$owner?") else listOf("Whose number", "is this?"),
            blueFirst = false,
            number = PhoneNumbers.display(e164),
            known = when {
                askedSaved == true -> if (more != null) "Known to you and $more" else "Known to you"
                else -> if (more != null) "You and $more have it" else "You have it too"
            },
            initials = letters(askedName),
        )
    }

    /**
     * Tell, to a contact who isn't on WhoHas. [others]: how many people on WhoHas have their number
     * apart from the sender (at least 1; with none there is nothing to show). The headline counts the
     * sender too: that is the number they see for themselves after joining.
     */
    fun join(e164: String, others: Int, lowerBound: Boolean = false, senderName: String? = null): PhotoWords {
        val sender = senderName?.trim()?.takeIf { it.isNotEmpty() }
        return PhotoWords(
            headline = listOf(HolderText.count(withSender(others, lowerBound), lowerBound), "have your", "number"),
            blueFirst = true,
            number = PhoneNumbers.display(e164),
            known = if (sender != null) "Known to $sender and ${HolderText.grouped(others)}${if (lowerBound) "+" else ""} more"
                else "Known to ${HolderText.count(withSender(others, lowerBound), lowerBound)}",
            initials = letters(sender),
            crowd = sender == null,
            band = true,
        )
    }

    /** The people who have a number, the sender among them; a capped count ("10,000+") stays as it is. */
    fun withSender(others: Int, lowerBound: Boolean): Int = if (lowerBound) others else others + 1

    private fun letters(name: String?): String? =
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { HolderText.initials(it) }?.takeIf { it != "#" }
}
