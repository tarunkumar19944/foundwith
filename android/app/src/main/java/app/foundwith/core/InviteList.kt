package app.foundwith.core

/** A contact as read from the phone: the number as typed, the name, and whether it's a favourite. */
data class PhoneContact(val raw: String, val name: String?, val starred: Boolean = false)

/** Someone worth inviting: a mobile number not yet on WhoHas. */
data class InviteCandidate(val e164: String, val name: String, val starred: Boolean)

/**
 * Who to invite: favourites first, then A to Z (23 Dec 2026). Never by calls: Google Play doesn't allow
 * the call log for invites or for sorting contacts. The messages themselves are in [Messages].
 */
object InviteList {
    private val CODE = Regex("""(?:^|[&?])invite=([A-HJ-NP-Za-hj-np-z2-9]{8})(?:&|$)""")

    /**
     * The invite code in a Google Play install referrer such as `invite=ABCD2345`, or null for
     * installs that didn't come from an invite link.
     */
    fun codeFrom(referrer: String?): String? =
        referrer?.let { CODE.find(it)?.groupValues?.get(1)?.uppercase() }

    /**
     * Numbers in [onWhoHas] (E.164: people on WhoHas) are left out, and so is anything that isn't an
     * Indian mobile, since invites go by WhatsApp or SMS. A number saved twice appears once, under
     * its first name.
     */
    fun rank(contacts: List<PhoneContact>, onWhoHas: Set<String>): List<InviteCandidate> {
        val byNumber = LinkedHashMap<String, InviteCandidate>()
        for (contact in contacts) {
            val e164 = PhoneNumbers.normalise(contact.raw) ?: continue
            if (!PhoneNumbers.isIndianMobile(e164) || e164 in onWhoHas) continue
            val name = contact.name?.trim().orEmpty().ifEmpty { PhoneNumbers.display(e164) }
            val seen = byNumber[e164]
            byNumber[e164] = seen?.copy(starred = seen.starred || contact.starred) ?: InviteCandidate(e164, name, contact.starred)
        }
        return byNumber.values.sortedWith(
            compareByDescending<InviteCandidate> { it.starred }
                .thenBy { Naming.looksLikeNumber(it.name) }                       // saved without a name: last
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    /** The first word of a contact's name, for a friendly greeting; null for names that are just numbers. */
    fun firstName(name: String): String? {
        val word = name.trim().split(' ', '\t').firstOrNull().orEmpty()
        return word.takeIf { it.isNotEmpty() && it.any(Char::isLetter) }
    }
}

/** A row on Invite friends: someone in your contacts who isn't on WhoHas, with their real count. */
data class TellCandidate(val e164: String, val name: String, val others: Int, val lowerBound: Boolean)

/** Someone you told moves to the end of Invite friends for this long. */
const val TOLD_DAYS = 30
