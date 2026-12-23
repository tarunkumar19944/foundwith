package app.foundwith.device

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.foundwith.core.CallType
import app.foundwith.core.OwnCalls
import app.foundwith.data.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** WhoHas's own list of calls on the phone: it is still there after the phone stopped WhoHas, and goes with the account. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OwnCallsStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val shop = "+919845011111"
    private val t = 1_798_000_000_000L

    @Test
    fun aCallGoesOnAfterThePhoneStoppedWhoHas() = runBlocking {
        LocalStore(context).changeOwnCalls { OwnCalls.started(it, shop, false, t) }
        LocalStore(context).changeOwnCalls { OwnCalls.pickedUp(it, t + 6_000) }      // each time WhoHas as if just started
        LocalStore(context).changeOwnCalls { OwnCalls.ended(it, t + 48_000) }
        LocalStore(context).changeOwnCalls { OwnCalls.started(it, null, false, t + 60_000) }   // a hidden number
        LocalStore(context).changeOwnCalls { OwnCalls.ended(it, t + 70_000) }

        val calls = OwnCalls.events(LocalStore(context).ownCalls(), t + 80_000)
        assertEquals(listOf(null, shop), calls.map { it.raw })
        assertEquals(listOf(CallType.MISSED, CallType.ANSWERED), calls.map { it.type })
        assertEquals(42, calls[1].duration)
    }

    /** The start and the end of a call are written from different places at the same moment: neither gets lost. */
    @Test
    fun manyChangesAtOnceAllStay() = runBlocking {
        val store = LocalStore(context)
        val jobs = (0 until 60).map { n -> launch(Dispatchers.IO) { store.changeOwnCalls { OwnCalls.started(it, "+9198450%05d".format(n), true, t + n * 10_000L) } } }
        jobs.forEach { it.join() }
        assertEquals(60, LocalStore(context).ownCalls().size)
        assertEquals(60, LocalStore(context).ownCalls().map { it.id }.toSet().size)
    }

    @Test
    fun signingOutOrDeletingTakesTheListAndTheYes() = runBlocking {
        val store = LocalStore(context)
        assertFalse("no call is looked at before the card's button", store.callsAgreed)
        store.callsAgreed = true
        store.changeOwnCalls { OwnCalls.started(it, shop, false, t) }
        assertTrue(LocalStore(context).callsAgreed)
        store.clear()
        assertTrue(store.ownCalls().isEmpty())
        assertTrue(LocalStore(context).ownCalls().isEmpty())
        assertFalse(LocalStore(context).callsAgreed)
    }
}
