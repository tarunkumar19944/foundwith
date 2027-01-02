package app.foundwith.device

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.foundwith.Features
import app.foundwith.data.DeviceBook
import app.foundwith.data.LocalStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * In the full version calls count for other people from the moment the call log is allowed, with no question of its
 * own (Y, 2 Jan 2027: "Don't ask user for yes, it's default yes"), until that is turned off in Settings. In the
 * versions for Google Play nothing is ever said to the server about it, and then no call counts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CallsCountTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun store() = LocalStore(context)                       // each time as if WhoHas just started
    private fun count(): Boolean? = DeviceBook(context, store()).callsCount()
    private fun only(full: Boolean): Boolean? = if (Features.callsCanCount) full else null
    private fun allowCallLog() = shadowOf(context as Application).grantPermissions(Manifest.permission.READ_CALL_LOG)

    @Test
    fun onFromTheMomentTheCallLogIsAllowed() {
        assertEquals(null, count())
        allowCallLog()
        assertEquals(only(full = true), count())
        shadowOf(context as Application).denyPermissions(Manifest.permission.READ_CALL_LOG)
        assertEquals(null, count())
    }

    @Test
    fun turnedOffInSettingsItStaysOff() {
        allowCallLog()
        store().callsOff = true
        assertEquals(only(full = false), count())
        store().callsOff = false
        assertEquals(only(full = true), count())
    }

    /** 1.0.264 asked on a card for a few minutes; only Y had it, and "Not now" there is no longer an answer. */
    @Test
    fun theCardThatAskedIsForgotten() {
        allowCallLog()
        context.getSharedPreferences("foundwith", Context.MODE_PRIVATE).edit().putBoolean("calls_count", false).commit()
        assertEquals(only(full = true), count())
    }
}
