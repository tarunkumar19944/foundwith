package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A call is told about as it starts, once (Y, 2 Jan 2027: "Not at end, just start"). */
class CallStartTest {
    private val t = 1_800_000_000_000L
    private val raju = "+919845031207"
    private val asha = "+919845031208"

    private class Phone(var now: PhoneNow = PhoneNow()) {
        val told = ArrayList<String>()
        fun rings(e164: String?, at: Long) = now.ringing(e164, at).also { now = it.now; if (it.starts) told += "from $e164" }
        fun offHook(e164: String?, at: Long) = now.offHook(e164, at).also { now = it.now; if (it.starts) told += "to $e164" }
        /** Android may stop WhoHas between two signals: what it knows is written down. */
        fun restarted() { now = PhoneNow.decode(now.encode()) }
        fun quiet() { now = PhoneNow() }
    }

    @Test fun aCallThatComesInIsToldOnceAsItRings() {
        val p = Phone()
        p.rings(null, t); p.rings(raju, t + 20); p.rings(raju, t + 900)        // each signal comes twice, and once per SIM
        p.restarted()
        p.offHook(null, t + 9_000); p.offHook(raju, t + 9_020)                 // picked up: not a call you made
        assertEquals(listOf("from $raju"), p.told)
        p.quiet()
        p.rings(null, t + 30_000); p.rings(raju, t + 30_020)                   // calls again at once: a new call
        assertEquals(listOf("from $raju", "from $raju"), p.told)
    }

    @Test fun aCallYouMakeIsToldOnceAsItStarts() {
        val p = Phone()
        p.offHook(null, t); p.offHook(asha, t + 20)
        p.restarted()
        p.offHook(asha, t + 400)
        assertEquals(listOf("to $asha"), p.told)
        // Someone else rings meanwhile and is turned away: told as that, and nothing is "dialled" after it.
        p.rings(null, t + 60_000); p.rings(raju, t + 60_020)
        p.offHook(null, t + 70_000); p.offHook(raju, t + 70_020); p.offHook(asha, t + 70_030)
        assertEquals(listOf("to $asha", "from $raju"), p.told)
    }

    @Test fun withoutTheNumberNothingIsToldYet() {
        val p = Phone()
        p.rings(null, t); p.offHook(raju, t + 5_000)                           // the number only as it was picked up: not dialled
        p.quiet()
        p.offHook(null, t + 60_000)
        assertTrue(p.told.isEmpty())
        // "The call ended" never came: a day later calls are told again.
        p.rings(raju, t + 70_000)
        p.offHook(asha, t + 24 * 3_600_000L)
        p.rings(raju, t + 25 * 3_600_000L)
        assertEquals(listOf("from $raju", "to $asha", "from $raju"), p.told)
    }

    @Test fun whatThePhoneKnowsIsKeptAndRubbishIsNot() {
        val now = PhoneNow(rangAt = t, rang = raju, rangFrom = t - 5)
        assertEquals(now, PhoneNow.decode(now.encode()))
        assertEquals(PhoneNow(), PhoneNow.decode(PhoneNow().encode()))
        for (bad in listOf(null, "", "1|2", "a|b|c|d|e")) assertEquals(0L, PhoneNow.decode(bad).rangAt)
    }

    @Test fun theNoteSaysWhoAndWhoHasIt() {
        val known = CallerInfo(contactName = null, total = 12, knownNames = listOf("Priya", "Meena"), ownerName = "Bala")
        val from = CallStartRules.note(raju, dialled = false, known, t)
        assertEquals("Call from +91 98450 31207", from.title)
        assertEquals("Their own name: Bala · Known to Priya, Meena and 10 more", from.text)
        assertEquals(Alert.SILENT, from.alert)
        assertTrue(from.isNew)
        // The same people as last time: it pops up all the same, and isn't marked New.
        val again = CallStartRules.note(raju, dialled = false, known.copy(lastNotified = 12), t)
        assertEquals(from.copy(isNew = false), again)

        val mum = CallerInfo(contactName = "Mum", total = 3, previousTotal = 3)
        assertEquals(AfterCallNote(Alert.SILENT, "Call to Mum", "3 people on WhoHas have this number", raju), CallStartRules.note(raju, dialled = true, mum, t))
        assertEquals("2 more people have Mum's number · now 5", CallStartRules.note(raju, dialled = true, mum.copy(total = 5), t).text)
    }

    @Test fun nobodyHasItIsQuietAndATakenOutNumberSaysNothing() {
        val nobody = CallStartRules.note(raju, dialled = true, CallerInfo(contactName = null, total = 0), t)
        assertEquals(AfterCallNote(Alert.QUIET, "Call to +91 98450 31207", "No one on WhoHas has this number yet", raju, nobody = true), nobody)
        assertEquals(Alert.NONE, CallStartRules.note(raju, dialled = false, CallerInfo(contactName = null, total = 4, blocked = true), t).alert)
    }

    @Test fun eachCallBelongsToOneSwitch() {
        val pops = AfterCallNote(Alert.SILENT, "", "", raju)
        assertEquals(CallSwitch.UNKNOWN, CallStartRules.switchFor(dialled = false, saved = false, pops))
        assertEquals(CallSwitch.OTHER, CallStartRules.switchFor(dialled = false, saved = true, pops))
        assertEquals(CallSwitch.OTHER, CallStartRules.switchFor(dialled = true, saved = false, pops))
        assertEquals(CallSwitch.NOBODY, CallStartRules.switchFor(dialled = false, saved = false, pops.copy(alert = Alert.QUIET)))
    }

    @Test fun nothingPopsUpOverAnEmergencyCall() {
        for (n in listOf("+91112", "+91100", "+91108", "+911098")) assertFalse(n, CallStartRules.tells(n))
        for (n in listOf(raju, "+9156161", "+971501234567")) assertTrue(n, CallStartRules.tells(n))
    }

    @Test fun theCallLogFindsWhatWasTold() {
        fun log(id: Long, at: Long, type: CallType = CallType.MISSED, raw: String = "98450 31207") = CallEvent(id, raw, type, at)
        fun told(at: Long, dialled: Boolean = false, e164: String = raju) = ToldCall(e164, at, dialled, "Raju", false, "text")
        val all = listOf(told(t + 800), told(t + 40_700), told(t + 90_000, dialled = true), told(t + 200, e164 = asha))
        assertEquals(t + 800, ToldCalls.of(log(1, t), all)!!.at)
        assertEquals(t + 40_700, ToldCalls.of(log(2, t + 40_000), all)!!.at)
        assertEquals(t + 90_000, ToldCalls.of(log(3, t + 89_500, CallType.OUTGOING), all)!!.at)
        assertNull("a call from before", ToldCalls.of(log(4, t - 10 * 60_000), all))
        assertNull("a hidden number", ToldCalls.of(log(5, t, raw = ""), all))
        assertNull("not told: no internet", ToldCalls.of(log(6, t + 300_000), all))
    }

    @Test fun whatWasToldIsCorrectedAndKeptADay() {
        val first = ToldCall(raju, t, false, "Raju", true, "3 people on WhoHas have this number")
        val fresh = first.copy(text = "4 people on WhoHas have this number")
        assertEquals(listOf(fresh), ToldCalls.add(ToldCalls.add(emptyList(), first), fresh))
        assertEquals(1, ToldCalls.add(listOf(first), first.copy(at = t + 2 * 24 * 3_600_000L)).size)
        var many = emptyList<ToldCall>()
        for (i in 1..80) many = ToldCalls.add(many, first.copy(at = t + i))
        assertEquals(ToldCalls.KEEP, many.size)
    }

    @Test fun missedCallsAreCountedForUnknownNumbersOnly() {
        assertEquals("Missed call: Mum", AfterCallRules.missedTitle(saved = true, "Mum", 3))
        assertEquals("3 missed calls: +91 98450 31207", AfterCallRules.missedTitle(saved = false, "+91 98450 31207", 3))
        assertEquals("Missed call: +91 98450 31207", AfterCallRules.missedTitle(saved = false, "+91 98450 31207", 1))
    }
}
