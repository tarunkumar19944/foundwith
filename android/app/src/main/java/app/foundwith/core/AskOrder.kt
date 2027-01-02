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
    /** Not in the contacts, but in the call log: in the full version someone you know too (Y, 2 Jan 2027). */
    val inCalls: Boolean = false,
)

/** The small grey hint under each name in the Ask list. */
enum class AskWhy(val hint: String) {
    FAVOURITE("In your contacts · favourite"),
    CONTACT("In your contacts"),
    /** Only in the full version, among people whose calls count ([DataNotice.CALLS_COUNT]). */
    CALL_LOG("In your call log"),
    /** Known when the server last answered, and deleted from the contacts since. */
    NOT_SAVED("Not in your contacts"),
}

/**
 * Who to ask first: favourites, then your other contacts A to Z. Never by how often you talk (23 Dec 2026),
 * and callers aren't among them at all (24 Dec 2026): Google Play doesn't allow the call log for sorting
 * contacts or for working out who knows whom. In the full version, which isn't there, people from the call log
 * come after the contacts, A to Z, those without a name last (Y, 2 Jan 2027).
 */
object AskOrder {
    fun order(people: List<KnownPerson>): List<Pair<KnownPerson, AskWhy>> {
        val byName = compareBy<KnownPerson> { Naming.looksLikeNumber(it.name) }   // no name: last
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        val seen = HashSet<String>()
        val unique = people.filter { seen.add(it.id) }.sortedWith(byName)
        val (contacts, notSaved) = unique.partition { it.inContacts }
        val (favourites, others) = contacts.partition { it.starred }
        val (callers, gone) = notSaved.partition { it.inCalls }
        return favourites.map { it to AskWhy.FAVOURITE } + others.map { it to AskWhy.CONTACT } +
            callers.map { it to AskWhy.CALL_LOG } + gone.map { it to AskWhy.NOT_SAVED }
    }
}
