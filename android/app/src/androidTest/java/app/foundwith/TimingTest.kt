package app.foundwith

import android.app.NotificationManager
import android.content.ContentProviderOperation
import android.content.Context
import android.provider.ContactsContract
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.foundwith.ui.cardFor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * How fast changes reach the phone, end to end (Y, 30 Nov 2026: "consistency and accurateness is
 * important"). Runs on an emulator after CallerIdTest; another test account (Bala, +91 90000 00003)
 * makes real changes on the live server from the workflow (.github/scripts/timing.py), and this
 * measures when the phone shows each one. The two take turns through files: `time-<step>.ready`
 * from here, `time-<step>.t0` (the server's change, in ms since 1970) from the workflow.
 *
 * Results go to the log as "timing <step>: ..." and to files/timing.txt.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class TimingTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph get() = context.applicationContext.graph
    private val shop = "+919000000095"
    private val bala = "+919000000003"

    @Test
    fun a_aNewHolderShowsOnThePhone() {
        assumeTrue("not signed in", graph.auth.isSignedIn)
        addContact("FW Timing Shop", shop)
        addContact("Bala Timing", bala)
        runBlocking { graph.sync.fullSync(); graph.model.refresh() }
        assertTrue("the shop isn't on Home", waitUntil(30_000) { graph.model.state.value.cardFor(shop) != null })
        val before = total(shop)
        val t0 = handOver("a")
        val shown = waitFor(t0, 300_000) { total(shop) == before + 1 }
        val noted = waitFor(t0, 60_000) { posted("number_changes") }
        record("a", "new holder: on the phone ${secs(shown)}, notification ${secs(noted)} (count $before -> ${total(shop)})")
        assertTrue("the new holder never reached the phone", shown != null)
    }

    @Test
    fun b_aRemovedHolderGoesFromThePhone() {
        assumeTrue("not signed in", graph.auth.isSignedIn)
        val before = total(shop)
        val t0 = handOver("b")
        val shown = waitFor(t0, 300_000) { total(shop) == before - 1 }
        record("b", "holder removed: on the phone ${secs(shown)} (count $before -> ${total(shop)})")
        assertTrue("the removal never reached the phone", shown != null)
    }

    @Test
    fun c_aContactJoiningIsToldAtOnce() {
        assumeTrue("not signed in", graph.auth.isSignedIn)
        clearNotifications()
        val t0 = handOver("c")
        val noted = waitFor(t0, 180_000) { posted("friends_joined") }
        val shown = waitFor(t0, 60_000) { graph.model.state.value.changes.joined.isNotEmpty() }
        record("c", "contact joined: notification ${secs(noted)}, in Updates ${secs(shown)}")
        assertTrue("the join was never told", noted != null)
    }

    // ------------------------------------------------------------------ helpers

    private fun total(e164: String): Int = graph.model.state.value.cardFor(e164)?.total ?: -1

    private fun posted(channel: String) = context.getSystemService(NotificationManager::class.java)
        .activeNotifications.any { it.notification.channelId == channel }

    private fun clearNotifications() = context.getSystemService(NotificationManager::class.java).cancelAll()

    /** Asks the workflow to make the change; returns when the server took it (ms since 1970). */
    private fun handOver(step: String): Long {
        clearNotifications()
        File(context.filesDir, "time-$step.t0").delete()
        File(context.filesDir, "time-$step.ready").writeText("1")
        val file = File(context.filesDir, "time-$step.t0")
        assertTrue("the workflow didn't make change $step", waitUntil(240_000) { file.exists() && file.readText().trim().isNotEmpty() })
        return file.readText().trim().toLong()
    }

    /** Ms from [t0] until [check] holds, or null if it didn't within [ms]. */
    private fun waitFor(t0: Long, ms: Long, check: () -> Boolean): Long? {
        val end = t0 + ms
        while (System.currentTimeMillis() < end) {
            if (runCatching(check).getOrDefault(false)) return System.currentTimeMillis() - t0
            Thread.sleep(250)
        }
        return null
    }

    private fun waitUntil(ms: Long, check: () -> Boolean): Boolean = waitFor(System.currentTimeMillis(), ms, check) != null

    private fun secs(ms: Long?) = ms?.let { "after %.1f s".format(it / 1000.0) } ?: "NEVER"

    private fun record(step: String, line: String) {
        Log.i("FoundWithTiming", "timing $step: $line")
        File(context.filesDir, "timing.txt").appendText("$step: $line\n")
    }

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
}
