package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The list of calls WhoHas keeps itself, in the version without the call log permission. */
class OwnCallsTest {
    private val t = 1_798_000_000_000L
    private val ravi = "+919845012345"
    private val shop = "+918012345678"

    private fun one(calls: List<OwnCall>, now: Long = t + 600_000) = OwnCalls.events(calls, now).single()

    @Test fun aMissedCall() {
        var calls = OwnCalls.started(emptyList(), ravi, outgoing = false, now = t)
        assertTrue("still ringing: not in the list yet", OwnCalls.events(calls, t + 5_000).isEmpty())
        calls = OwnCalls.ended(calls, t + 20_000)
        val call = one(calls)
        assertEquals(CallType.MISSED, call.type)
        assertEquals(t, call.at)
        assertEquals(t + 20_000, call.endedAt)
        assertEquals(ravi, call.e164)
        assertEquals(0L, call.duration)
    }

    @Test fun anAnsweredCallHasItsLength() {
        var calls = OwnCalls.started(emptyList(), ravi, false, t)
        calls = OwnCalls.pickedUp(calls, t + 8_000)
        assertTrue("talking: not in the list yet", OwnCalls.events(calls, t + 60_000).isEmpty())
        calls = OwnCalls.ended(calls, t + 8_000 + 125_000)
        val call = one(calls)
        assertEquals(CallType.ANSWERED, call.type)
        assertEquals(125L, call.duration)
    }

    @Test fun aDialledCallNeverSaysNotAnswered() {
        var calls = OwnCalls.started(emptyList(), shop, true, t)
        calls = OwnCalls.pickedUp(calls, t + 100)                       // Android says "picked up" as soon as you dial
        calls = OwnCalls.ended(calls, t + 40_000)
        val call = one(calls)
        assertEquals(CallType.OUTGOING, call.type)
        assertEquals(0L, call.duration)
        assertFalse(call.lengthKnown)
        assertFalse("WhoHas can't tell, so it doesn't say so", call.notAnswered)
        assertTrue("the call log can tell", CallEvent(1, shop, CallType.OUTGOING, t).notAnswered)
    }

    @Test fun oneCallToldTwiceIsOneCall() {
        val once = OwnCalls.started(emptyList(), ravi, false, t)
        assertEquals(once, OwnCalls.started(once, ravi, false, t + 900))
        val again = OwnCalls.started(OwnCalls.ended(once, t + 1_000), ravi, false, t + 2_000)
        assertEquals("called again right after hanging up: a second call", 2, again.size)
        assertTrue(again[1].id > again[0].id)
    }

    @Test fun lateWordOfTheCallBeforeDoesntTouchTheNewOne() {
        var calls = OwnCalls.started(emptyList(), ravi, false, t)
        // The shop calls before Android's "ended" for Ravi's call is delivered: the phone is ringing again.
        calls = OwnCalls.started(calls, shop, false, t + 30_000)
        calls = OwnCalls.ended(calls, t + 30_500, older = true)
        assertEquals(CallType.MISSED, one(calls, t + 31_000).type)
        assertEquals(ravi, one(calls, t + 31_000).e164)
        calls = OwnCalls.pickedUp(calls, t + 35_000)
        calls = OwnCalls.ended(calls, t + 65_000)
        assertEquals(listOf(CallType.ANSWERED, CallType.MISSED), OwnCalls.events(calls, t + 70_000).map { it.type })
        assertEquals(30L, OwnCalls.events(calls, t + 70_000).first().duration)
    }

    @Test fun lateWordOfPickingUpIsForTheCallBefore() {
        var calls = OwnCalls.started(emptyList(), ravi, false, t)
        calls = OwnCalls.started(calls, shop, false, t + 30_000)
        calls = OwnCalls.pickedUp(calls, t + 30_200, older = true)
        assertNull(calls.last().pickedUpAt)
        assertEquals(t + 30_200, calls.first().pickedUpAt)
    }

    @Test fun aSecondCallDuringACallIsJustACall() {
        var calls = OwnCalls.started(emptyList(), ravi, false, t)
        calls = OwnCalls.pickedUp(calls, t + 5_000)
        calls = OwnCalls.started(calls, shop, false, t + 60_000)        // waiting while you talk
        calls = OwnCalls.pickedUp(calls, t + 70_000)                    // the phone's state says the same either way
        calls = OwnCalls.ended(calls, t + 90_000)
        val (second, first) = OwnCalls.events(calls, t + 100_000)
        assertEquals(CallType.OTHER, second.type)
        assertEquals(CallType.ANSWERED, first.type)
        assertEquals(85L, first.duration)
    }

    @Test fun withoutThePhonePermissionItIsJustACall() {
        val calls = OwnCalls.ended(OwnCalls.started(emptyList(), ravi, false, t), t + 60_000, sure = false)
        assertEquals("never called missed when WhoHas can't know", CallType.OTHER, one(calls).type)
        val dialled = OwnCalls.ended(OwnCalls.started(emptyList(), ravi, true, t), t + 60_000, sure = false)
        assertEquals(CallType.OUTGOING, one(dialled).type)
    }

    @Test fun aCallWhoseEndWasNeverSeenStillShows() {
        val calls = OwnCalls.started(emptyList(), ravi, false, t)       // then the phone was switched off
        val next = OwnCalls.started(calls, shop, false, t + 9 * 3_600_000L)
        assertFalse("the new call isn't taken for one during the old one", next.last().unsure)
        assertEquals(CallType.OTHER, one(next, t + 9 * 3_600_000L + 1).type)
        assertEquals("also with no other call since", CallType.OTHER, one(calls, t + 5 * 3_600_000L).type)
    }

    @Test fun aHiddenNumberStaysHidden() {
        val call = one(OwnCalls.ended(OwnCalls.started(emptyList(), "", false, t), t + 9_000))
        assertTrue(call.isHidden)
        assertNull(call.e164)
    }

    @Test fun theListStaysSmall() {
        var calls = emptyList<OwnCall>()
        for (i in 0 until OwnCalls.KEEP + 40) {
            calls = OwnCalls.ended(OwnCalls.started(calls, ravi, false, t + i * 60_000L), t + i * 60_000L + 9_000)
        }
        assertEquals(OwnCalls.KEEP, calls.size)
        assertEquals("ids never repeat", calls.size, calls.map { it.id }.toSet().size)
        val later = OwnCalls.started(calls, shop, false, t + OwnCalls.KEEP_MS + 600 * 60_000L)
        assertEquals("calls older than three months go", 1, later.size)
    }

    @Test fun theCallsTabListsThemLikeAnyCall() {
        var calls = emptyList<OwnCall>()
        for (i in 0 until 3) calls = OwnCalls.ended(OwnCalls.started(calls, ravi, false, t + i * 60_000L), t + i * 60_000L + 9_000)
        val events = OwnCalls.events(calls, t + 600_000)
        assertEquals(3, events.size)
        assertEquals("one row, the latest", events.maxByOrNull { it.at }, CallRows.of(events).single())
    }
}
