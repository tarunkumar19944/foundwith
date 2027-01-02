package app.foundwith.core

/**
 * What the phone is doing, from Android's own signals, for the version that tells you about a call as it
 * starts (Y, 2 Jan 2027: "Not at end, just start"). Android says "ringing" when a call comes in, and "off the
 * hook" when one is picked up or dialled; each comes twice, first without the number. So "off the hook" is a
 * call you made only when nothing has rung since the phone was last quiet.
 */
data class PhoneNow(
    /** When the phone last rang; 0 once it is quiet again. */
    val rangAt: Long = 0L,
    /** The number that rang, and when Android first said it. */
    val rang: String? = null,
    val rangFrom: Long = 0L,
    val dialled: String? = null,
    val dialledAt: Long = 0L,
) {
    /** [starts]: a call that begins with this signal, to tell about. False: nothing new, or the number isn't known. */
    data class Next(val now: PhoneNow, val starts: Boolean)

    /** Android says the phone rings. [e164]: null when it didn't say the number (yet). */
    fun ringing(e164: String?, at: Long): Next {
        if (e164 == null) return Next(copy(rangAt = at), starts = false)
        if (e164 == rang && at - rangFrom in 0 until RUNG_TWICE_MS) return Next(copy(rangAt = at), starts = false)
        return Next(copy(rangAt = at, rang = e164, rangFrom = at), starts = true)
    }

    /** Android says a call is on: picked up, or dialled. */
    fun offHook(e164: String?, at: Long): Next {
        val pickedUp = rangAt > 0L && at - rangAt in 0 until LONGEST_CALL_MS
        val saidTwice = e164 == dialled && at - dialledAt in 0 until LONGEST_CALL_MS
        if (e164 == null || pickedUp || saidTwice) return Next(this, starts = false)
        return Next(PhoneNow(dialled = e164, dialledAt = at), starts = true)
    }

    fun encode(): String = listOf(rangAt, rang.orEmpty(), rangFrom, dialled.orEmpty(), dialledAt).joinToString("|")

    companion object {
        /** Two words for one ringing call come within seconds; the same number later is a new call. */
        const val RUNG_TWICE_MS = 60_000L
        /** If "the call ended" never came, the next calls are told as usual after this long. */
        const val LONGEST_CALL_MS = 4 * 60 * 60_000L

        fun decode(text: String?): PhoneNow {
            val parts = text?.split('|').orEmpty()
            if (parts.size != 5) return PhoneNow()
            return PhoneNow(parts[0].toLongOrNull() ?: 0L, parts[1].ifEmpty { null }, parts[2].toLongOrNull() ?: 0L,
                parts[3].ifEmpty { null }, parts[4].toLongOrNull() ?: 0L)
        }
    }
}

/**
 * A call that was told about as it started. Kept for a day: nothing new comes when it ends, and when it was
 * missed, the same notification says so.
 */
data class ToldCall(
    val e164: String,
    /** When Android said it started: a moment after the call log's own time. */
    val at: Long,
    val dialled: Boolean,
    /** Your contact's name, or the number. */
    val who: String,
    val saved: Boolean,
    /** The line under the title, which stays. */
    val text: String,
    val isNew: Boolean = false,
    /** Nobody has the number: it was told quietly. */
    val nobody: Boolean = false,
)

object ToldCalls {
    const val KEEP_MS = 24 * 60 * 60_000L
    const val KEEP = 50
    /** A busy phone can hand over "ringing" this long after the call began. */
    private const val LATE_MS = 2 * 60_000L

    /** [call] added, or put in the place of what was told about it a moment before. */
    fun add(told: List<ToldCall>, call: ToldCall): List<ToldCall> =
        (told.filter { call.at - it.at in 0..KEEP_MS && !(it.e164 == call.e164 && it.at == call.at) } + call).takeLast(KEEP)

    /** The note that was shown as [call] started, or null when it still has to be told. */
    fun of(call: CallEvent, told: List<ToldCall>): ToldCall? {
        val e164 = call.e164 ?: return null
        return told.filter { it.e164 == e164 && it.dialled == call.isDialled && it.at - call.at in -5_000L..LATE_MS }
            .minByOrNull { kotlin.math.abs(it.at - call.at) }
    }
}

/** The three switches for calls under Settings › Notifications, in the version that tells as a call starts. */
enum class CallSwitch { UNKNOWN, OTHER, NOBODY }

object CallStartRules {
    /**
     * Police, ambulance and the phone company's own numbers have 3 or 4 digits: nothing pops up over those
     * calls. They are told after the call.
     */
    fun tells(e164: String): Boolean = !(e164.startsWith("+91") && e164.length <= 3 + 4)

    /**
     * What to say as a call starts: "Call from Raju Plumber" or "Call to +91 98450 31207", and who has the
     * number. It stays true while you talk and after. When someone has the number it pops up, every time,
     * without sound, as the phone is ringing; when nobody has it, it comes quietly.
     */
    fun note(e164: String, dialled: Boolean, info: CallerInfo, at: Long): AfterCallNote {
        val call = CallEvent(0L, e164, if (dialled) CallType.OUTGOING else CallType.ANSWERED, at)
        val note = AfterCallRules.decide(call, info, hourOfDay = 12, everyCall = true, popEvery = true)
        if (note.alert == Alert.NONE || !dialled) return note
        return note.copy(title = "Call to ${AfterCallRules.who(info, e164)}")
    }

    /** Which switch decides about [note]. */
    fun switchFor(dialled: Boolean, saved: Boolean, note: AfterCallNote): CallSwitch = when {
        note.alert == Alert.QUIET -> CallSwitch.NOBODY
        !dialled && !saved -> CallSwitch.UNKNOWN
        else -> CallSwitch.OTHER
    }
}
