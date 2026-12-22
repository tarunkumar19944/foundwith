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
import org.junit.Assert.assertEquals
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
    fun a_aContactJoinsWithANumberYouHave() {
        assumeTrue("not signed in", graph.auth.isSignedIn)
        addContact("FW Timing Shop", shop)
        addContact("Bala Timing", bala)
        runBlocking { graph.sync.fullSync(); graph.model.refresh() }
        Thread.sleep(5_000)
        runBlocking { graph.model.refresh() }
        val before = total(shop)                      // a number nobody else has has no card: 0
        val t0 = handOver("a")
        val shown = waitFor(t0, 180_000) { total(shop) == before + 1 }
        val joined = waitFor(t0, 60_000) { posted("friends_joined") }
        val changed = waitFor(t0, 60_000) { posted("number_changes") }
        record("a", "Bala joined with the shop saved: count on the phone ${secs(shown)}, joined note ${secs(joined)}, " +
            "change note ${secs(changed)} (count $before -> ${total(shop)})")
        assertTrue("the new holder never reached the phone", shown != null)
        assertTrue("the join was never told", joined != null)
        assertTrue("the first holder (0 -> 1) wasn't told as a change", changed != null)

        // One join, one notification (Y, 22 Dec 2026). Bala has this phone's own number too, so his join used
        // to make three: the join, "1 more person has your number", and "A number · Now known to Bala Timing".
        // The shop's new holder is another number's news and keeps its own.
        Thread.sleep(3_000)
        val told = news()
        record("a", "in the panel: ${told.map { "${it.title} / ${it.text}" }}")
        assertEquals(setOf("Bala Timing joined WhoHas", "FW Timing Shop"), told.map { it.title }.toSet())
        val join = told.single { it.title.startsWith("Bala") }
        assertTrue(join.text, Regex("Has your number · \\d+ (person has|people have) it now").matches(join.text))

        // Moments later someone else has Bala's number (what Y's phone got on 9 Dec): added to the same
        // notification, where it is, without another pop-up.
        val t1 = handOver("a2", clear = false)
        val added = waitFor(t1, 90_000) { news().any { it.text.contains("Bala Timing's number now") } }
        val after = news()
        record("a2", "the count that followed is in the join's own notification ${secs(added)}: ${after.map { "${it.title} / ${it.text}" }}")
        assertTrue("the count that followed the join wasn't added to it", added != null)
        assertEquals(setOf("Bala Timing joined WhoHas", "FW Timing Shop"), after.map { it.title }.toSet())
        val updated = after.single { it.title.startsWith("Bala") }
        assertEquals("it should keep the time it came", join.at, updated.at)
        assertTrue("it would have popped up again", updated.onlyAlertOnce && !join.onlyAlertOnce)
    }

    @Test
    fun b_aRemovedHolderGoesFromThePhone() {
        assumeTrue("not signed in", graph.auth.isSignedIn)
        val before = total(shop)
        val t0 = handOver("b")
        val shown = waitFor(t0, 180_000) { total(shop) == before - 1 }
        record("b", "holder removed: on the phone ${secs(shown)} (count $before -> ${total(shop)})")
        assertTrue("the removal never reached the phone", shown != null)
        assertTrue("the removal took over 75 s", shown!! < 75_000)
    }

    @Test
    fun c_aChangeSoonAfterAnotherStillComesFast() {
        assumeTrue("not signed in", graph.auth.isSignedIn)
        val before = total(shop)
        val t0 = handOver("c")
        val shown = waitFor(t0, 180_000) { total(shop) == before + 1 }
        record("c", "added back right after: on the phone ${secs(shown)} (count $before -> ${total(shop)})")
        assertTrue("the change never reached the phone", shown != null)
        assertTrue("the change took over 100 s", shown!! < 100_000)
    }

    // ------------------------------------------------------------------ helpers

    private fun total(e164: String): Int = graph.model.state.value.cardFor(e164)?.total ?: 0

    private fun posted(channel: String) = context.getSystemService(NotificationManager::class.java)
        .activeNotifications.any { it.notification.channelId == channel }

    private data class News(val title: String, val text: String, val at: Long, val onlyAlertOnce: Boolean)

    /**
     * This event's joins and changes in the notification panel. Not other contacts' ("FW Test Plumber"): the
     * phone tests can run at the same moment and change their counts, which is news of its own (22 Dec 2026).
     */
    private fun news(): List<News> = allNews().filter { n ->
        listOf("Bala Timing", "FW Timing Shop", "A number").any { n.title.startsWith(it) } || n.title.endsWith("your number")
    }

    private fun allNews(): List<News> = context.getSystemService(NotificationManager::class.java).activeNotifications
        .filter { it.notification.channelId in setOf("friends_joined", "number_changes") &&
            (it.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0 }
        .map {
            val extras = it.notification.extras
            News(extras.getCharSequence("android.title").toString(), extras.getCharSequence("android.text")?.toString().orEmpty(),
                it.notification.`when`, (it.notification.flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        }

    private fun clearNotifications() = context.getSystemService(NotificationManager::class.java).cancelAll()

    /** Asks the workflow to make the change; returns when the server took it (ms since 1970). */
    private fun handOver(step: String, clear: Boolean = true): Long {
        if (clear) clearNotifications()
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
