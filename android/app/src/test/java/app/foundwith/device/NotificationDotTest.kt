package app.foundwith.device

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.foundwith.call.Notifier
import app.foundwith.core.AfterCallNote
import app.foundwith.core.Alert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The dot on the app icon (Y, 4 Dec 2026): it says there's something new in Updates. Android shows it
 * while a notification from a channel with the dot on is in the panel, so only update channels have it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotificationDotTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val notifier = Notifier(context)

    @Before
    fun allowNotifications() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun posted() = shadowOf(manager).allNotifications

    @Test
    fun onlyUpdatesMakeTheDot() {
        notifier.createChannels()
        for (id in listOf("number_changes", "friends_joined", "level")) assertTrue(id, manager.getNotificationChannel(id).canShowBadge())
        for (id in listOf("unknown_callers", "other_calls", "call_notes")) assertFalse(id, manager.getNotificationChannel(id).canShowBadge())
    }

    @Test
    fun theOldCallChannelsGoAndWhatThePersonChoseStays() {
        // A phone from before 4 Dec 2026: "Other calls" turned off, "Calls from unknown numbers" made
        // quieter and silent, the call notes left as they were.
        manager.createNotificationChannel(NotificationChannel("callers", "Calls from unknown numbers", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
        })
        manager.createNotificationChannel(NotificationChannel("calls_other", "Other calls (no sound)", NotificationManager.IMPORTANCE_NONE))
        manager.createNotificationChannel(NotificationChannel("after_call", "After every call (quiet)", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null); enableVibration(false)
        })
        notifier.createChannels()

        for (old in listOf("callers", "calls_other", "after_call")) assertNull(old, manager.getNotificationChannel(old))
        manager.getNotificationChannel("unknown_callers").let {
            assertEquals(NotificationManager.IMPORTANCE_LOW, it.importance); assertNull(it.sound); assertFalse(it.canShowBadge())
        }
        assertEquals(NotificationManager.IMPORTANCE_NONE, manager.getNotificationChannel("other_calls").importance)   // off stays off
        manager.getNotificationChannel("call_notes").let {
            assertEquals(NotificationManager.IMPORTANCE_DEFAULT, it.importance); assertNull(it.sound); assertFalse(it.shouldVibrate())
        }
        // Opening the app again changes nothing.
        notifier.createChannels()
        assertEquals(NotificationManager.IMPORTANCE_NONE, manager.getNotificationChannel("other_calls").importance)
    }

    @Test
    fun withFriendsWhoJoinOffInAndroidNothingIsLeftToThatNotification() {
        // Off in Android's own settings: what a join changed must then come as its own notifications (22 Dec 2026).
        manager.createNotificationChannel(NotificationChannel("friends_joined", "Friends who join", NotificationManager.IMPORTANCE_NONE))
        notifier.createChannels()
        assertFalse(notifier.canTellJoins())
        shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(notifier.canTellJoins())
    }

    @Test
    fun aNewPhoneGetsTheChannelsAsDesigned() {
        notifier.createChannels()
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel("unknown_callers").importance)
        assertTrue(manager.getNotificationChannel("unknown_callers").sound != null)            // the one with sound
        assertTrue(notifier.canTellJoins())
        manager.getNotificationChannel("other_calls").let { assertEquals(NotificationManager.IMPORTANCE_HIGH, it.importance); assertNull(it.sound) }
    }

    @Test
    fun openingUpdatesTakesTheUpdateNotificationsAwayAndLeavesTheCallNotes() {
        notifier.createChannels()
        notifier.postChange("+919845011111", "Raju Plumber", "2 more people have this number · now 14")
        notifier.postChange(null, "1 more person has your number", "Now 23")
        notifier.postJoined("+919008011223", "Priya joined WhoHas", "Has your number")
        notifier.postLinkJoined("r1", null, "Someone joined with your link", "9 people have your number.")
        notifier.postLevel("You’re Popular now", "10 people have your number.")
        notifier.postCall(AfterCallNote(Alert.QUIET, "Call from Vijaya Lakshmi", "Known to Tarun Kumar", "+919845022222"))
        notifier.postCall(AfterCallNote(Alert.SOUND, "Missed call: +91 77609 34418", "Known to Priya and Meena", "+917760934418"))
        assertEquals(7, posted().size)
        // Five make the dot (a number on Samsung and Xiaomi: 5); the two call notes don't.
        assertEquals(5, posted().count { manager.getNotificationChannel(it.channelId).canShowBadge() })

        notifier.cancelUpdates()
        val left = posted()
        assertEquals(setOf("call_notes", "unknown_callers"), left.map { it.channelId }.toSet())
        assertEquals(0, left.count { manager.getNotificationChannel(it.channelId).canShowBadge() })   // no dot
    }

    @Test
    fun openingWhoHasTakesTheCallNotesAwayAndLeavesTheUpdates() {
        // Xiaomi counts every notification on the icon (4 Dec 2026), so the call notes go on opening.
        notifier.createChannels()
        notifier.postChange("+919845011111", "Raju Plumber", "2 more people have this number · now 14")
        notifier.postCall(AfterCallNote(Alert.QUIET, "Call from Vijaya Lakshmi", "Known to Tarun Kumar", "+919845022222"))
        notifier.postCall(AfterCallNote(Alert.SOUND, "Missed call: +91 77609 34418", "Known to Priya and Meena", "+917760934418"))
        notifier.postRinging("+917760934418", "Known to Priya and Meena", "3 people on WhoHas")
        assertEquals(4, posted().size)

        notifier.cancelCallNotes()
        // The update stays for Updates; the note while it rings goes when the call ends.
        assertEquals(setOf("number_changes", "other_calls"), posted().map { it.channelId }.toSet())
        assertEquals(listOf("Raju Plumber", "Known to Priya and Meena"),
            posted().map { it.extras.getString("android.title") }.sortedBy { it != "Raju Plumber" })
    }
}
