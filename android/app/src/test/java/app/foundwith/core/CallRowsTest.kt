package app.foundwith.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CallRowsTest {
    private val t = 1_798_900_620_000L          // 2 Jan 2027, 8:07 pm IST
    private val minute = 60_000L
    private fun c(id: Long, number: String?, type: CallType, at: Long, duration: Long = 0) = CallEvent(id, number, type, at, duration = duration)
    private fun rows(calls: List<CallEvent>) = CallRows.of(calls).map { it.id }

    /** Y's call log that evening: five calls with one person in half an hour were five rows. */
    @Test
    fun eachNumberIsOneRowWithItsLatestCall() {
        val calls = listOf(
            c(9, "9845011111", CallType.OUTGOING, t, duration = 420),
            c(8, "9845011111", CallType.ANSWERED, t - 6 * minute, duration = 240),
            c(7, "9845011111", CallType.OUTGOING, t - 8 * minute),
            c(6, "9845011111", CallType.MISSED, t - 11 * minute),
            c(5, "6379340981", CallType.MISSED, t - 20 * minute),
            c(4, "9845011111", CallType.OUTGOING, t - 27 * minute),
            c(3, "+91 98450 11111", CallType.MISSED, t - 24 * 60 * minute),       // another day, and written differently
            c(2, "9492295309", CallType.BLOCKED, t - 25 * 60 * minute),
            c(1, "6379340981", CallType.ANSWERED, t - 26 * 60 * minute, duration = 15),
        )
        assertEquals(listOf(9L, 5L, 2L), rows(calls))
        assertEquals("in any order", listOf(9L, 5L, 2L), rows(calls.reversed()))
    }

    @Test
    fun callsWithoutAPageKeepTheirOwnRows() {
        val calls = listOf(
            c(5, null, CallType.MISSED, t),
            c(4, "-2", CallType.MISSED, t - minute),                              // also private: maybe someone else
            c(3, "*121#", CallType.OUTGOING, t - 2 * minute),
            c(2, "*121#", CallType.OUTGOING, t - 3 * minute),
        )
        assertEquals(listOf(5L, 4L, 3L, 2L), rows(calls))
    }

    /** Some dual-SIM phones write a call twice. */
    @Test
    fun theSameCallWrittenTwiceIsOneRow() =
        assertEquals(listOf(2L), rows(listOf(c(2, "9845011111", CallType.MISSED, t), c(1, "9845011111", CallType.MISSED, t - 1_000))))

    @Test
    fun noCallsNoRows() = assertEquals(emptyList<Long>(), rows(emptyList()))
}
