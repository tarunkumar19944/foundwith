package app.foundwith.device

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.foundwith.data.DeviceBook
import app.foundwith.data.LocalStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Contacts are used only after Allow contacts was tapped on the card that says what is sent, also when Android allows
 * them already (28 Dec 2026): from the app that had this listing before WhoHas, or from an account that was deleted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ContactsYesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun store() = LocalStore(context)                       // each time as if WhoHas just started
    private fun mayRead() = DeviceBook(context, store()).hasContactsPermission()

    @Before
    fun androidAllowsContacts() = shadowOf(context as Application).grantPermissions(Manifest.permission.READ_CONTACTS)

    @Test
    fun androidsPermissionAloneIsNoYes() {
        assertTrue(DeviceBook(context, store()).allowed(Manifest.permission.READ_CONTACTS))
        assertFalse(mayRead())
        store().contactsAgreed = true
        assertTrue(mayRead())
        store().contactsAgreed = false                              // Not now
        assertFalse(mayRead())
    }

    @Test
    fun turningOnCallerIdIsNoYesToContacts() {
        store().syncEnabledHint = true                              // takes part, with calls only
        assertFalse(mayRead())
        store().syncEnabledHint = true                              // every refresh writes it again
        assertFalse(mayRead())
    }

    @Test
    fun withoutAndroidsPermissionTheYesIsNotEnough() {
        store().contactsAgreed = true
        shadowOf(context as Application).denyPermissions(Manifest.permission.READ_CONTACTS)
        assertFalse(mayRead())
    }

    /** WhoHas from before that day, taking part with contacts: nobody has to tap again. */
    @Test
    fun anOlderWhoHasGoesOnAsBefore() {
        context.getSharedPreferences("foundwith", Context.MODE_PRIVATE).edit().putBoolean("sync_enabled", true).commit()
        assertTrue(mayRead())
        store().syncEnabledHint = true
        assertTrue(mayRead())
    }

    @Test
    fun clearingTakesTheYes() = runBlocking {
        store().contactsAgreed = true
        store().syncEnabledHint = true
        store().clear()
        assertFalse(mayRead())
    }
}
