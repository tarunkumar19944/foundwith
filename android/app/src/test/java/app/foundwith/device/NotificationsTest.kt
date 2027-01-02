package app.foundwith.device

import app.foundwith.ui.TruecallerRoute
import app.foundwith.ui.searchInTruecaller
import app.foundwith.data.LookupResult
import kotlinx.coroutines.runBlocking
import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.foundwith.call.Notifier
import app.foundwith.call.NumberActionActivity
import app.foundwith.core.AfterCallNote
import app.foundwith.core.Alert
import app.foundwith.core.ToldCall
import app.foundwith.data.LocalStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * WhoHas's notifications and their buttons, run on Android code (Robolectric). The plain
 * [Application] stands in for the app class, so nothing signs in or schedules work.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotificationsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val notifier = Notifier(context)

    @Before
    fun allowNotifications() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.createChannels()
    }

    private fun posted() = shadowOf(manager).allNotifications

    @Test
    fun sixChannelsAndNoDailySummary() {
        assertEquals(setOf("unknown_callers", "other_calls", "number_changes", "friends_joined", "call_notes", "level"), manager.notificationChannels.map { it.id }.toSet())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel("unknown_callers").importance)
        // Other calls, changes and joins pop up on the screen at once too, but make no sound (23 Nov 2026).
        for (id in listOf("other_calls", "number_changes", "friends_joined")) {
            val channel = manager.getNotificationChannel(id)
            assertEquals(id, NotificationManager.IMPORTANCE_HIGH, channel.importance)
            assertNull(id, channel.sound)
            assertFalse(id, channel.shouldVibrate())
        }
        // After every call: the icon at the top, but no pop-up, sound or vibration (24 Nov 2026).
        manager.getNotificationChannel("call_notes").let {
            assertEquals(NotificationManager.IMPORTANCE_DEFAULT, it.importance); assertNull(it.sound); assertFalse(it.shouldVibrate())
        }
        for (quiet in listOf("level")) {
            assertEquals(quiet, NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel(quiet).importance)
        }
    }

    @Test
    fun everyCallIsToldNewOnesPopUpTheRestQuietlyInOneNote() {
        // Y, 24 Nov 2026: a notification after every call; what's new pops up marked New.
        notifier.postCall(AfterCallNote(Alert.SILENT, "You called +91 97311 20456", "Now known to Priya", "+919731120456", isNew = true))
        notifier.postCall(AfterCallNote(Alert.QUIET, "You called Vijaya Lakshmi", "Known to Tarun Kumar", "+919845011111"))
        notifier.postCall(AfterCallNote(Alert.QUIET, "Call from +91 98765 43210", "No one on WhoHas has this number yet", "+919876543210", nobody = true))
        val all = posted()
        assertEquals(2, all.size)                                       // the second quiet note replaced the first
        val news = all.single { it.channelId == "other_calls" }
        assertEquals("New", news.extras.getCharSequence(android.app.Notification.EXTRA_SUB_TEXT))
        val quiet = all.single { it.channelId == "call_notes" }
        assertEquals("Call from +91 98765 43210", quiet.extras.getString("android.title"))
        assertEquals(listOf("Share in group", "Truecaller"), quiet.actions.map { it.title.toString() })
    }

    @Test
    fun whileItRingsWhoHasTellsQuietlyAndTheNoteGoesAfter() {
        // Caller ID without "Display over other apps" (29 Nov 2026): a silent pop-up while it rings.
        notifier.postRinging("+917760934418", "Known to Priya and Meena", "3 people on WhoHas · Not popular")
        val ringing = posted().single()
        assertEquals("other_calls", ringing.channelId)
        assertEquals("Known to Priya and Meena", ringing.extras.getString("android.title"))
        notifier.cancelRinging()
        assertEquals(0, posted().size)
    }

    @Test
    fun whileItRingsTheCallersNameComesFirst() {
        notifier.postRinging("+917760934418", "Ravi Kumar (their own name)", "Known to Priya and Meena", more = "3 people on WhoHas · Not popular")
        val ringing = posted().single()
        assertEquals("Ravi Kumar (their own name)", ringing.extras.getString("android.title"))
        assertEquals("Known to Priya and Meena", ringing.extras.getString("android.text"))
        assertEquals("Known to Priya and Meena\n3 people on WhoHas · Not popular", ringing.extras.getCharSequence("android.bigText").toString())
        // Android never pops up a notification marked silent (which sets this); its channel has no sound anyway.
        assertEquals("it wouldn't pop up", android.app.Notification.GROUP_ALERT_ALL, ringing.groupAlertBehavior)
        assertNull("beside the name, cutting it short", ringing.extras.getCharSequence(android.app.Notification.EXTRA_SUB_TEXT))
    }

    @Test
    fun aJoinIsUpdatedWhereItIsWithoutPoppingUpAgain() {
        val at = "+919845022222"
        assertNull(notifier.joinsShown().contact(at))
        notifier.postJoined(at, "At joined WhoHas", null)
        val first = notifier.joinsShown().contact(at)!!
        assertEquals(0, posted().single().flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE)     // this one pops up
        notifier.postChange(at, "At", "1 more person has this number · now 4")                            // (the count came first)
        notifier.postJoined(at, "At joined WhoHas", "4 people have this number now", shownAt = first)
        notifier.cancelChange(at)
        val n = posted().single()
        assertEquals("friends_joined", n.channelId)
        assertEquals("4 people have this number now", n.extras.getString("android.text"))
        assertEquals("keeps the time it came", first, n.`when`)
        assertTrue("no second pop-up", n.flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE != 0)

        notifier.postLinkJoined("r1", at, "Ravi Kumar joined with your link", "8 people have your number.")
        val link = notifier.joinsShown().link("r1")!!
        notifier.postLinkJoined("r1", at, "Ravi Kumar joined with your link", "Has your number. 9 people have it now.", shownAt = link)
        assertEquals(2, posted().size)
        // Its card opened, or swiped away: a later change isn't added to it any more.
        notifier.cancelNumber(at)
        assertNull(notifier.joinsShown().contact(at))
        assertEquals(link, notifier.joinsShown().link("r1"))
    }

    @Test
    fun aMissedCallHasCopyAndTruecallerButtons() {
        notifier.postCall(AfterCallNote(Alert.SOUND, "Missed call: +91 77609 34418", "Known to Priya and Meena", "+917760934418"))
        val n = posted().single()
        assertEquals("unknown_callers", n.channelId)
        assertEquals(listOf("Copy number", "Truecaller"), n.actions.map { it.title.toString() })
        assertEquals("Missed call: +91 77609 34418", n.extras.getString("android.title"))
    }

    @Test
    fun aCallToldAsItStartedIsNamedMissedInItsPlace() {
        // Y, 2 Jan 2027: "Not at end, just start". The note comes as the phone rings and stays.
        val at = System.currentTimeMillis() - 30_000
        val once = android.app.Notification.FLAG_ONLY_ALERT_ONCE
        val raju = ToldCall("+917760934418", at, false, "+91 77609 34418", false, "Known to Priya and Meena")
        notifier.postCall(AfterCallNote(Alert.SILENT, "Call from +91 77609 34418", raju.text, raju.e164), at, popAgain = true)
        assertEquals("a new call pops up", 0, posted().single().flags and once)
        notifier.postMissed(raju, "Missed call: +91 77609 34418")
        val n = posted().single()
        assertEquals("Missed call: +91 77609 34418", n.extras.getString("android.title"))
        assertEquals("Known to Priya and Meena", n.extras.getString("android.text"))
        assertEquals("keeps the time of the call", at, n.`when`)
        assertTrue("no second pop-up", n.flags and once != 0)
        // Opened or swiped away: it stays away. Another number's note isn't touched either.
        notifier.cancelCallNotes()
        notifier.postMissed(raju, "Missed call: +91 77609 34418")
        assertTrue(posted().isEmpty())
        val nobody = ToldCall("+919876543210", at, false, "+91 98765 43210", false, "No one on WhoHas has this number yet", nobody = true)
        notifier.postCall(AfterCallNote(Alert.QUIET, "Call from +91 98765 43210", nobody.text, nobody.e164, nobody = true), at)
        notifier.postMissed(nobody.copy(e164 = "+919876500000"), "Missed call: +91 98765 00000")
        assertEquals("Call from +91 98765 43210", posted().single().extras.getString("android.title"))
        notifier.postMissed(nobody, "Missed call: +91 98765 43210")
        assertEquals("Missed call: +91 98765 43210", posted().single().extras.getString("android.title"))
    }

    @Test
    fun aQuietCallGoesToTheSilentChannelAndASecondCallReplacesIt() {
        notifier.postCall(AfterCallNote(Alert.SILENT, "You called +91 97311 20456", "Known to Priya", "+919731120456"))
        notifier.postCall(AfterCallNote(Alert.SILENT, "Call from +91 97311 20456", "Known to Priya and Meena", "+919731120456"))
        val n = posted().single()
        assertEquals("other_calls", n.channelId)
        assertEquals("Call from +91 97311 20456", n.extras.getString("android.title"))
    }

    @Test
    fun nothingIsPostedForACallWorthNothing() {
        notifier.postCall(AfterCallNote.NONE)
        assertTrue(posted().isEmpty())
    }

    @Test
    fun everyChangeIsItsOwnNotificationAndASecondChangeToANumberReplacesIt() {
        notifier.postChange("+919845011111", "Raju Plumber", "2 more people have this number · now 14")
        notifier.postChange("+919008011223", "+91 90080 11223", "Now known to Kiran Sir")
        notifier.postChange("+919845011111", "Raju Plumber", "1 more person has this number · now 15")
        notifier.postChange(null, "1 more person has your number", "Now 23")
        val all = posted()
        assertEquals(3, all.size)
        assertTrue(all.all { it.channelId == "number_changes" })
        assertEquals(listOf("Raju Plumber", "+91 90080 11223", "1 more person has your number").sorted(),
            all.mapNotNull { it.extras.getString("android.title") }.sorted())
        assertTrue(all.any { it.extras.getString("android.text") == "1 more person has this number · now 15" })
        // Opening Raju's card takes his notification away.
        notifier.cancelNumber("+919845011111")
        assertEquals(2, posted().size)
    }

    @Test
    fun aLevelHasShareInGroup() {
        notifier.postLevel("You’re Popular now", "10 people have your number. 40 more and you’re Highly popular.")
        val n = posted().single()
        assertEquals("level", n.channelId)
        assertEquals(listOf("Share in group"), n.actions.map { it.title.toString() })
    }

    @Test
    fun aJoinWithYourLinkIsItsOwnPopUpWithShareInGroup() {
        notifier.postLinkJoined("r1", "+919845011111", "Ravi Kumar joined with your link", "Has your number. 9 people have it now: 1 more and you’re Popular.")
        notifier.postLinkJoined("r2", null, "Someone joined with your link", "9 people have your number. 1 more and you’re Popular.")
        notifier.postLevel("1 more person and you’re Popular", "9 people have your number. Share WhoHas in a group.")
        val all = posted()
        assertEquals(3, all.size)                                  // one each; none replaces another
        val ravi = all.single { it.extras.getString("android.title") == "Ravi Kumar joined with your link" }
        assertEquals("friends_joined", ravi.channelId)                 // pops up, like a friend joining (24 Nov 2026)
        assertEquals(listOf("Share in group"), ravi.actions.map { it.title.toString() })
    }

    @Test
    fun withoutPermissionNothingIsPosted() {
        shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(notifier.canPost())
        notifier.postChanges("2 changes on WhoHas", "x")
        assertTrue(posted().isEmpty())
    }

    @Test
    fun copyNumberPutsTheTenDigitsOnTheClipboard() {
        val intent = Intent(context, NumberActionActivity::class.java).setAction(Notifier.ACTION_COPY)
            .putExtra(Notifier.EXTRA_NUMBER, "+917760934418")
        val activity = Robolectric.buildActivity(NumberActionActivity::class.java, intent).setup().get()
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals("7760934418", clip.getItemAt(0).text.toString())
        assertTrue(activity.isFinishing)
    }

    @Test
    fun truecallerCopiesAndOpensTheWebSearchWhenTheAppIsNotInstalled() {
        val intent = Intent(context, NumberActionActivity::class.java).setAction(Notifier.ACTION_TRUECALLER)
            .putExtra(Notifier.EXTRA_NUMBER, "+917760934418")
        val activity = Robolectric.buildActivity(NumberActionActivity::class.java, intent).setup().get()
        val opened = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://www.truecaller.com/search/in/7760934418", opened.dataString)
        assertEquals("7760934418", context.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
    }

    @Test
    fun theStoreRemembersWhatWasToldForTheLast200NumbersOnly() {
        val store = LocalStore(context)
        assertNull(store.lastNotified("+917760934418"))
        for (i in 0 until 205) store.setLastNotified("+9177600%05d".format(i), i)
        assertNull(store.lastNotified("+917760000000"))          // the oldest five are forgotten
        assertNull(store.lastNotified("+917760000004"))
        assertEquals(5, store.lastNotified("+917760000005"))
        assertEquals(204, store.lastNotified("+917760000204"))
        store.setLastNotified("+917760000204", 210)               // telling again updates, not duplicates
        assertEquals(210, store.lastNotified("+917760000204"))
    }

    @Test
    fun notificationSwitchesAreOnUntilTurnedOff() {
        val store = LocalStore(context)
        assertTrue(store.notifyUnknownCalls && store.notifyOtherCalls && store.notifyChanges && store.notifyJoined && store.notifyLevel)
        store.notifyLevel = false
        assertFalse(LocalStore(context).notifyLevel)
        assertFalse(store.levelReachedRecently(System.currentTimeMillis()))
        store.levelReachedAt = System.currentTimeMillis() - 1000
        assertTrue(store.levelReachedRecently(System.currentTimeMillis()))
    }

    @Test
    fun aCallsLookupIsKeptForItsCardForOneDay() = runBlocking {
        val store = LocalStore(context)
        val now = 1_800_000_000_000L
        assertNull(store.callLookup("+917760934418", now))
        store.saveCallLookup("+917760934418", LookupResult(ref = "r", number = "+917760934418", total = 1), now)
        assertEquals(1, store.callLookup("+917760934418", now + 60_000)?.result?.total)    // what the notification said
        assertNull(store.callLookup("+917760934418", now + 25 * 3_600_000L))                // gone after a day
        for (i in 0 until 55) store.saveCallLookup("+9177600%05d".format(i), LookupResult(ref = "r$i", number = "x", total = i), now + i)
        assertNull(store.callLookup("+917760000004", now + 100))                            // only the last 50 are kept
        assertEquals(54, store.callLookup("+917760000054", now + 100)?.result?.total)
    }

    @Test
    fun updatesSeenStartsFromTheLastTimeTheAppWasLeft() {
        val store = LocalStore(context)
        store.lastOpenedAt = 500L
        assertEquals(500L, store.updatesSeenAt)   // before Updates was ever looked at
        store.updatesSeenAt = 900L
        assertEquals(900L, store.updatesSeenAt)
    }

    @Test
    fun truecallerOpensItsSearchWhenItAcceptsTheNumber() {
        val application = context as android.app.Application
        val pm = org.robolectric.Shadows.shadowOf(application.packageManager)
        // No Truecaller: its website search.
        assertEquals(TruecallerRoute.WEBSITE, context.searchInTruecaller("+919845077120"))
        assertEquals("https://www.truecaller.com/search/in/9845077120", org.robolectric.Shadows.shadowOf(application).nextStartedActivity.dataString)
        // Truecaller with a "search with Truecaller" text action: that, with the number.
        val search = android.content.ComponentName("com.truecaller", "com.truecaller.SearchText")
        pm.addActivityIfNotPresent(search)
        pm.addIntentFilterForActivity(search, android.content.IntentFilter(android.content.Intent.ACTION_PROCESS_TEXT).apply { addCategory(android.content.Intent.CATEGORY_DEFAULT); addDataType("text/plain") })
        assertEquals(TruecallerRoute.SEARCH, context.searchInTruecaller("+919845077120"))
        val started = org.robolectric.Shadows.shadowOf(application).nextStartedActivity
        assertEquals(android.content.Intent.ACTION_PROCESS_TEXT, started.action)
        assertEquals("com.truecaller", started.`package`)
        assertEquals("9845077120", started.getStringExtra(android.content.Intent.EXTRA_PROCESS_TEXT))
    }
}
