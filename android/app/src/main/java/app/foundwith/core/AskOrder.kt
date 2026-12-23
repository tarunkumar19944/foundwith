package app.foundwith.core

/** Someone the viewer knows who has a number: a candidate to ask "do you know who this is?". */
data class KnownPerson(
    val id: String,
    val name: String,
    val e164: String?,
    val inContacts: Boolean,
    val starred: Boolean = false,
    /** The name they chose on WhoHas; null until they choose one. */
    val ownName: String? = null,
    /** They have the number in their contacts; null when the server didn't say. */
    val saved: Boolean? = null,
)

/** The small grey hint under each name in the Ask list. */
enum class AskWhy(val hint: String) {
    FAVOURITE("In your contacts · favourite"),
    CONTACT("In your contacts"),
    FROM_CALLS("In your call log"),
}

/**
 * Who to ask first: favourites, then your other contacts A to Z, then people who are only in your call
 * log, A to Z. Never by how often you talk (23 Dec 2026): Google Play doesn't allow the call log for
 * sorting contacts.
 */
object AskOrder {
    fun order(people: List<KnownPerson>): List<Pair<KnownPerson, AskWhy>> {
        val byName = compareBy<KnownPerson> { Naming.looksLikeNumber(it.name) }   // no name: last
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        val seen = HashSet<String>()
        val unique = people.filter { seen.add(it.id) }.sortedWith(byName)
        val (contacts, callsOnly) = unique.partition { it.inContacts }
        val (favourites, others) = contacts.partition { it.starred }
        return favourites.map { it to AskWhy.FAVOURITE } + others.map { it to AskWhy.CONTACT } +
            callsOnly.map { it to AskWhy.FROM_CALLS }
    }
}
