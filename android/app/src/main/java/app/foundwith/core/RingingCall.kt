package app.foundwith.core

/**
 * Which call the ringing card is for. WhoHas hears of a call twice: from caller ID, the moment it starts, and
 * from Android's "ringing" message, which can come many seconds late, even while the next call is ringing.
 * On 22 Dec 2026 a slow emulator got the message for the call before 4 seconds into the next one, and the card
 * changed to the caller before. Now that the card has a name on it, that would name the wrong person.
 */
class RingingCall {
    /** A [NEW] call gets a card. The [SAME] call told twice keeps its card. [LATE] is word of an earlier call: ignored. */
    enum class Signal { NEW, SAME, LATE }

    private var number: String? = null
    private var since = 0L
    private val hadCard = LinkedHashMap<String, Long>()

    /** The phone has really rung for this call: from now on, "not ringing" means answered or ended. */
    var hasRung = false
        @Synchronized get
        private set

    /** [fromAndroid]: Android's "ringing" message, which may be late; else caller ID, which never is. */
    @Synchronized
    fun signal(e164: String, now: Long, fromAndroid: Boolean): Signal {
        val current = number
        if (current == e164 && now - since < SAME_CALL_MS) {
            if (fromAndroid) hasRung = true
            return Signal.SAME
        }
        val earlier = hadCard[e164]
        if (fromAndroid && current != null && current != e164 && earlier != null && now - earlier < LATE_MS) return Signal.LATE
        number = e164
        since = now
        hasRung = fromAndroid
        hadCard.remove(e164)
        hadCard[e164] = now
        while (hadCard.size > 20) hadCard.remove(hadCard.keys.first())
        return Signal.NEW
    }

    /** Android says the phone is ringing right now. */
    @Synchronized
    fun rung() { if (number != null) hasRung = true }

    /** Answered or ended. */
    @Synchronized
    fun ended() { number = null; hasRung = false }

    @Synchronized
    fun isFor(e164: String): Boolean = number == e164

    /** Caller ID comes just before the phone rings: for these first seconds "not ringing" doesn't mean it ended. */
    @Synchronized
    fun justStarted(now: Long): Boolean = number != null && !hasRung && now - since < 5_000

    private companion object {
        const val SAME_CALL_MS = 60_000L
        const val LATE_MS = 2 * 60_000L
    }
}
