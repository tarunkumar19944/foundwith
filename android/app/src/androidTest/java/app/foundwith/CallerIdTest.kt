package app.foundwith

import android.app.NotificationManager
import android.content.ContentProviderOperation
import android.content.Context
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.provider.ContactsContract
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.foundwith.call.RingPopup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * Caller ID while the phone rings (Y, 29 Nov 2026, "test it thoroughly"). Runs on an emulator, where
 * the workflow (caller-id.yml) makes real incoming calls with `adb emu gsm call`. The two take turns
 * through files: this test writes `ring-<step>.ready` and waits; the workflow sees it, rings the
 * phone, and when this test writes `ring-<step>.seen`, ends (or answers) the call.
 *
 * Needs the app signed in (the journey's first two steps run before this), WhoHas as the caller ID
 * app, "Display over other apps" and Phone allowed (the workflow sets these with adb).
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class CallerIdTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val graph get() = context.applicationContext.graph

    @Test
    fun a_unknownNumberShowsWhoKnowsItWhileItRings() {
        ready()
        assertTrue("WhoHas isn't the caller ID app", RingPopup.isCallerId(context))
        val (title, line, ms) = cardWhileRinging("a")
        assertTrue("card said: $title", title.startsWith("Known to") || title.startsWith("None of your people") ||
            title.startsWith("No one else"))
        assertTrue("the answer took $ms ms", ms < 8_000)
        Log.i(TAG, "a: '$title' / '$line' in $ms ms")
        assertTrue("a name for a number nobody named: ${RingPopup.cardName()}", RingPopup.cardName() == null)
        seen("a")
        assertTrue("the card stayed after the call ended", waitUntil(30_000) { RingPopup.cardText() == null })
        shot("a-after")
    }

    @Test
    fun b_aContactIsToldToo() {
        addContact("FW Ring Contact", "+919000000010")
        ready()
        val (title, _, ms) = cardWhileRinging("b")
        assertTrue("card said: $title", !title.startsWith("Checking") && !title.startsWith("Couldn't"))
        assertTrue("the answer took $ms ms", ms < 8_000)
        assertEquals("FW Ring Contact", RingPopup.cardName())
        // Android's "ringing" message for the call before (step a) can come only now: on 22 Dec 2026 the card then
        // changed to that caller. It stays with the one who is ringing.
        RingPopup.ringing(context, "9000000078", alreadyRinging = true)
        Thread.sleep(2_000)
        assertEquals("FW Ring Contact", RingPopup.cardName())
        assertEquals(title, RingPopup.cardText()?.first)
        seen("b")
        assertTrue("the card stayed after the call ended", waitUntil(30_000) { RingPopup.cardText() == null })
    }

    @Test
    fun c_answeringTheCallTakesTheCardAway() {
        ready()
        cardWhileRinging("c")
        seen("c")   // the workflow answers this one
        assertTrue("the card stayed after the call was answered", waitUntil(20_000) { RingPopup.cardText() == null })
        shot("c-answered")
    }

    @Test
    fun d_withoutDisplayOverAppsItIsASilentNotification() {
        shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW deny")
        try {
            assertTrue("overlay still allowed", waitUntil(5_000) { !RingPopup.canOverlay(context) })
            ready()
            File(context.filesDir, "ring-d.ready").writeText("1")
            val manager = context.getSystemService(NotificationManager::class.java)
            val start = System.currentTimeMillis()
            fun ringing() = manager.activeNotifications.firstOrNull { it.tag == "ringing" }
            // Android 12 can keep telling the app "allowed" after appops changes it mid-run (a real
            // phone restarts the app when the setting changes); then the card shows, which is fine.
            assertTrue("nothing while it rang", waitUntil(60_000) {
                ringing()?.notification?.extras?.getString("android.title")?.let { !it.startsWith("Checking") } == true ||
                    RingPopup.cardText()?.first?.startsWith("Checking") == false
            })
            if (ringing() == null) {
                Log.i(TAG, "d: shown as the card: ${RingPopup.cardName()} / ${RingPopup.cardText()}")
                assertEquals("$CALLER their own name", RingPopup.cardName())
                seen("d")
                assertTrue("the card stayed after the call", waitUntil(30_000) { RingPopup.cardText() == null })
                return
            }
            val n = ringing()!!.notification
            Log.i(TAG, "d: '${n.extras.getString("android.title")}' in ${System.currentTimeMillis() - start} ms")
            assertTrue("the ringing note must be silent", n.channelId == app.foundwith.call.Notifier.CALLS_QUIET)
            assertEquals("$CALLER (their own name)", n.extras.getString("android.title"))
            shot("d-notification")
            Thread.sleep(1_500)
            shot("d-notification-2")                                     // with the phone's own call banner up
            seen("d")
            assertTrue("the note stayed after the call", waitUntil(30_000) { ringing() == null })
        } finally {
            shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
        }
    }

    @Test
    fun e_switchedOffInSettingsShowsNothing() {
        graph.store.ringCard = false
        try {
            ready()
            File(context.filesDir, "ring-e.ready").writeText("1")
            assertTrue("a card showed though it's off", !waitUntil(20_000) { RingPopup.cardText() != null })
            seen("e")
        } finally {
            graph.store.ringCard = true
        }
    }

    /** The caller is on WhoHas and typed a name there; they aren't in this phone's contacts (22 Dec 2026). */
    @Test
    fun f_someoneOnWhoHasIsNamedWhileItRings() {
        ready()
        val (title, line, ms) = cardWhileRinging("f")
        Log.i(TAG, "f: '${RingPopup.cardName()}' / '$title' / '$line' in $ms ms")
        assertEquals("$CALLER their own name", RingPopup.cardName())
        assertTrue("card said: $title", title.startsWith("Known to") || title.startsWith("None of your people"))
        assertTrue("the answer took $ms ms", ms < 8_000)
        // A name anyone can type, and nobody you know has the number: said with care.
        if (title.startsWith("None of your people")) assertTrue("no warning: $line", line!!.contains("Be careful"))
        seen("f")
        assertTrue("the card stayed after the call ended", waitUntil(30_000) { RingPopup.cardText() == null })
    }

    /** The phone asleep, no "Display over other apps": the note over the phone's own ringing screen (22 Dec 2026). */
    @Test
    fun g_onALockedPhoneTheNotificationShowsOverTheRingingScreen() {
        shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW deny")
        try {
            assertTrue("overlay still allowed", waitUntil(5_000) { !RingPopup.canOverlay(context) })
            ready()
            shell("input keyevent 223")
            Thread.sleep(2_000)
            File(context.filesDir, "ring-g.ready").writeText("1")
            val manager = context.getSystemService(NotificationManager::class.java)
            fun title() = manager.activeNotifications.firstOrNull { it.tag == "ringing" }?.notification?.extras?.getString("android.title")
            // (Android 12 can still show the card, as in step d.)
            assertTrue("no name while it rang: ${title()}", waitUntil(60_000) {
                title() == "$CALLER (their own name)" || RingPopup.cardName() == "$CALLER their own name"
            })
            for (n in 1..6) { shot("g-locked-$n"); Thread.sleep(500) }
            seen("g")
            assertTrue("the note stayed after the call", waitUntil(30_000) { title() == null && RingPopup.cardText() == null })
        } finally {
            shell("input keyevent 224"); shell("wm dismiss-keyguard")
            shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun ready() {
        assumeTrue("not signed in", graph.auth.isSignedIn)
        // The workflow makes WhoHas the caller ID app with adb; a person does it from the card, which this stands for.
        graph.store.callsAgreed = true
        // Each step starts with no card and no ringing note from the one before.
        RingPopup.gone(context)
        assertTrue("the phone is still ringing from the last step", waitUntil(30_000) { !RingPopup.stillRinging(context) })
        RingPopup.gone(context)
        waitUntil(5_000) { RingPopup.cardText() == null }
    }

    /** Tells the workflow to ring, then waits for the card and its answer: (title, line, ms from card to answer). */
    private fun cardWhileRinging(step: String): Triple<String, String?, Long> {
        File(context.filesDir, "ring-$step.ready").writeText("1")
        assertTrue("no card while it rang", waitUntil(90_000) { RingPopup.cardText() != null })
        val start = System.currentTimeMillis()
        shot("$step-ringing")
        assertTrue("the card never got its answer: ${RingPopup.cardText()}", waitUntil(15_000) {
            RingPopup.cardText()?.first?.startsWith("Checking") == false
        })
        val ms = System.currentTimeMillis() - start
        shot("$step-answer")
        val text = RingPopup.cardText()
        assertNotNull(text)
        return Triple(text!!.first, text.second, ms)
    }

    private fun seen(step: String) = File(context.filesDir, "ring-$step.seen").writeText("1")

    private fun waitUntil(ms: Long, check: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (runCatching(check).getOrDefault(false)) return true
            Thread.sleep(200)
        }
        return false
    }

    private fun shot(name: String) = runCatching {
        val bitmap: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return@runCatching
        val dir = File(context.filesDir, "ring-screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun shell(command: String): String = runCatching {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { String(it.readBytes()) }
    }.getOrDefault("")

    private fun addContact(name: String, number: String) {
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null).withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name).build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, number).build(),
        )
        runCatching { context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops) }
    }

    private companion object {
        const val TAG = "FoundWithCallerIdTest"
        /** Bala, +91 90000 00003: the name he has on WhoHas (.github/scripts/timing.py caller). */
        const val CALLER = "Bala Test"
    }
}
