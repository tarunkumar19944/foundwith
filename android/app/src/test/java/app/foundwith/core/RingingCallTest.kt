package app.foundwith.core

import app.foundwith.core.RingingCall.Signal.LATE
import app.foundwith.core.RingingCall.Signal.NEW
import app.foundwith.core.RingingCall.Signal.SAME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card is for the call that rings now, whatever Android says late (22 Dec 2026). */
class RingingCallTest {
    private val call = RingingCall()
    private val t = 1_800_000_000_000L
    private val a = "+919000000078"
    private val b = "+919000000010"

    @Test
    fun wordOfTheCallBeforeDoesNotChangeTheNextCallsCard() {
        // As logged on the Android 14 emulator: a rings and ends; b rings; 4 seconds later Android's message for a.
        assertEquals(NEW, call.signal(a, t, fromAndroid = false))
        call.ended()
        assertEquals(NEW, call.signal(b, t + 14_800, fromAndroid = false))
        assertEquals(LATE, call.signal(a, t + 18_900, fromAndroid = true))
        assertTrue("the card stays b's", call.isFor(b) && !call.isFor(a))
        assertEquals(SAME, call.signal(b, t + 39_000, fromAndroid = true))
        assertTrue(call.isFor(b))
    }

    @Test
    fun oneCallToldTwiceIsOneCard() {
        assertEquals(NEW, call.signal(a, t, fromAndroid = false))
        assertFalse(call.hasRung)
        assertTrue("caller ID comes before the ring", call.justStarted(t + 1_000))
        assertEquals(SAME, call.signal(a, t + 900, fromAndroid = true))
        assertTrue(call.hasRung)
        assertFalse(call.justStarted(t + 1_000))
    }

    @Test
    fun aSecondCallWhileTheFirstRingsGetsTheCard() {
        assertEquals(NEW, call.signal(a, t, fromAndroid = false))
        assertEquals(NEW, call.signal(b, t + 5_000, fromAndroid = false))
        assertTrue(call.isFor(b))
        // Also where WhoHas only has Android's message (it isn't the caller ID app).
        val phoneOnly = RingingCall()
        assertEquals(NEW, phoneOnly.signal(a, t, fromAndroid = true))
        assertEquals(NEW, phoneOnly.signal(b, t + 5_000, fromAndroid = true))
        assertTrue(phoneOnly.isFor(b))
    }

    @Test
    fun theSamePersonCallingAgainGetsACardAgain() {
        assertEquals(NEW, call.signal(a, t, fromAndroid = false))
        call.ended()
        assertEquals(NEW, call.signal(a, t + 10_000, fromAndroid = false))
        call.ended()
        // Only Android's message, nothing else ringing: it is this call.
        assertEquals(NEW, call.signal(a, t + 20_000, fromAndroid = true))
        // Calling again while someone else rings: caller ID says so at once, and is believed.
        assertEquals(NEW, call.signal(b, t + 30_000, fromAndroid = false))
        assertEquals(NEW, call.signal(a, t + 33_000, fromAndroid = false))
        assertTrue(call.isFor(a))
    }

    @Test
    fun endedMeansNoCard() {
        call.signal(a, t, fromAndroid = true)
        call.ended()
        assertFalse(call.isFor(a))
        call.rung()                                   // the phone's state, with no call of ours
        assertFalse(call.hasRung)
        assertFalse(call.justStarted(t))
    }
}
