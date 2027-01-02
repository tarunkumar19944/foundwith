package app.foundwith.call

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.foundwith.Features
import app.foundwith.MainActivity
import app.foundwith.R
import app.foundwith.core.AfterCallNote
import app.foundwith.core.Alert
import app.foundwith.core.PhoneNumbers
import app.foundwith.core.ToldCall

/**
 * WhoHas's notifications (22 Nov 2026). One Android channel per kind, so people can also quieten
 * any of them in Android's own settings. In the version that tells as a call starts (2 Jan 2027, [CallStart])
 * every call where somebody has the number uses the second, as the phone is ringing already:
 *  - "Calls from unknown numbers" (with sound): a missed call from a number not in your contacts, when someone has it.
 *  - "Other calls (no sound)": every other call WhoHas tells about, received or dialled. It pops up
 *    on the screen like the first kind (23 Nov 2026: so it's seen at once), but makes no sound.
 *  - "Changes to your numbers": a new person has your number, a count went up, someone you know
 *    now has a caller's number. One notification per number (23 Nov 2026), popping up, no sound.
 *  - "Friends who join": someone in your contacts joined WhoHas, and what that changed: one
 *    notification for a join, not one for each count (22 Dec 2026, [app.foundwith.core.JoinNotes]). Pops up, no sound.
 *  - "Your level": you reached Popular or Highly popular, or you are close. At most one nudge a week.
 * One notification per number: a second call from the same number updates it. There is no daily summary.
 *
 * The dot (or number) on the app icon means "something new in Updates" (Y, 4 Dec 2026): Android shows
 * it while a notification is in the panel, so only changes, joins and the level make it. The three
 * call channels have it off. Opening Updates takes the update notifications away, dot included; a
 * swiped notification takes its share of the dot with it. Opening WhoHas takes the call notes away
 * (Xiaomi counts them on the icon whatever the channel says).
 */
/** Facebook-style blue for the small icon and app name in notifications (same as the app). */
private const val ACCENT = 0xFF0862F5.toInt()

class Notifier(private val context: Context) {

    fun createChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(listOf(
            // Calls make no dot on the app icon (Y, 4 Dec 2026). A channel's dot can't be changed once
            // it's made, so the call channels have new ids; what the person chose for the old ones carries over.
            keepChoices(manager, "callers", NotificationChannel(CALLS_SOUND,
                if (Features.tellsAtStart) "Missed calls, told after the call" else "Calls from unknown numbers", NotificationManager.IMPORTANCE_HIGH).apply {
                description = if (Features.tellsAtStart) "A missed call from a number not in your contacts, when WhoHas could only check after it."
                    else "After a missed call from a number not in your contacts: who you know has it."
                setShowBadge(false)
            }),
            // High importance pops the notification up on the screen; no sound and no vibration.
            keepChoices(manager, "calls_other", NotificationChannel(CALLS_QUIET,
                if (Features.tellsAtStart) "Calls, as they start" else "Other calls (no sound)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = if (Features.tellsAtStart) "The moment a call starts: who has the number. Shows on the screen, no sound."
                    else "After other calls: shows on the screen, without sound."
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }),
            NotificationChannel(CHANGES, "Changes to your numbers", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Each time someone new has your number or a number you have" +
                    (if (Features.tellsAtStart) ", or you save a contact that others have too" else "") + ". Shows on the screen, no sound."
                setSound(null, null)
                enableVibration(false)
            },
            NotificationChannel(JOINED, "Friends who join", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "When someone in your contacts joins WhoHas. Shows on the screen, no sound."
                setSound(null, null)
                enableVibration(false)
            },
            // Default importance: the WhoHas icon shows in the status bar (Y, 24 Nov 2026: "without
            // that the user doesn't know there is a notification"), but no pop-up, sound or vibration.
            keepChoices(manager, "after_call", NotificationChannel(LAST_CALL,
                if (Features.tellsAtStart) "Calls, when nobody has the number" else "After every call (quiet)", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = (if (Features.tellsAtStart) "No one on WhoHas has the number" else "Calls with nothing new") +
                    ": the WhoHas icon at the top and a note in the panel. No pop-up, no sound."
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }),
            NotificationChannel(LEVEL, "Your level", NotificationManager.IMPORTANCE_LOW).apply {
                description = "When you reach a new level, or are close. No sound."
            },
        ))
        // Channels from earlier versions.
        for (old in listOf("callers", "calls_other", "after_call")) runCatching { manager.deleteNotificationChannel(old) }   // had the dot
        runCatching { manager.deleteNotificationChannel("last_call") }      // was silent: no status-bar icon
        runCatching { manager.deleteNotificationChannel("incoming_calls") }
        runCatching { manager.deleteNotificationChannel("evening") }
        // The quiet call channel before 23 Nov 2026 didn't pop up; a channel's importance can't be raised.
        runCatching { manager.deleteNotificationChannel("calls_quiet") }
        // Changes and joins before 23 Nov 2026 were quiet channels that didn't pop up.
        runCatching { manager.deleteNotificationChannel("changes") }
        runCatching { manager.deleteNotificationChannel("joined") }
    }

    /**
     * [fresh], with what the person chose for the channel it replaces ([oldId]) kept: off stays off,
     * and their sound, vibration and lock-screen choice stay as they set them.
     */
    private fun keepChoices(manager: NotificationManager, oldId: String, fresh: NotificationChannel): NotificationChannel {
        val old = runCatching { manager.getNotificationChannel(oldId) }.getOrNull() ?: return fresh
        fresh.importance = old.importance
        fresh.setSound(old.sound, old.audioAttributes)
        old.vibrationPattern?.let { fresh.vibrationPattern = it }       // (a pattern turns vibration on)
        fresh.enableVibration(old.shouldVibrate())
        fresh.lockscreenVisibility = old.lockscreenVisibility
        return fresh
    }

    /**
     * Updates was opened or is on the screen (Y, 4 Dec 2026): what's new has been seen, so the update
     * notifications go, and with them the dot on the app icon. Call notes stay.
     */
    fun cancelUpdates() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            for (shown in manager.activeNotifications) {
                if (shown.tag in UPDATE_TAGS) manager.cancel(shown.tag, shown.id)
            }
        }
    }

    /**
     * WhoHas was opened (Y, 4 Dec 2026): the call notes go, as the calls are in the Call log. Xiaomi
     * counts every notification on the app icon, so a note left behind kept a 1 there.
     */
    fun cancelCallNotes() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            for (shown in manager.activeNotifications) {
                if (shown.tag in CALL_NOTE_TAGS) manager.cancel(shown.tag, shown.id)
            }
        }
    }

    fun canPost(): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * Shows (or updates) the notification for one caller. Tapping it opens their card. [at]: when the call
     * was. [popAgain]: a new call pops up also when the note of the one before is still in the panel.
     */
    fun postCall(note: AfterCallNote, at: Long = System.currentTimeMillis(), popAgain: Boolean = false) {
        if (note.alert == Alert.NONE || !canPost()) return
        val open = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_NUMBER)
            .putExtra(EXTRA_NUMBER, note.number)
            .putExtra(EXTRA_KEY, app.foundwith.data.LocalStore(context).openKey)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, note.number.hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (note.alert == Alert.QUIET) { postLastCall(note, pending, at); return }
        val channel = if (note.alert == Alert.SOUND) CALLS_SOUND else CALLS_QUIET
        val notification = NotificationCompat.Builder(context, channel)
            // Something new or changed: "New" beside WhoHas at the top of the notification (24 Nov 2026).
            .setSubText(if (note.isNew) "New" else null)
            .setSmallIcon(R.drawable.ic_stat_found_with)
            .setColor(ACCENT)
            .setContentTitle(note.title)
            .setContentText(note.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(note.text))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            // Both kinds pop up on the screen; only the first has sound (its channel). Not setSilent:
            // Android never pops up a notification marked silent.
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(!popAgain)
            .setWhen(at)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setGroup(GROUP_CALLS)
            .addExtras(about(note.number))
            .addAction(0, "Copy number", action(ACTION_COPY, note.number))
            .addAction(0, "Truecaller", action(ACTION_TRUECALLER, note.number))
            .build()
        @Suppress("MissingPermission")
        runCatching { NotificationManagerCompat.from(context).notify(TAG_CALL, note.number.hashCode(), notification) }
    }

    /**
     * A call with nothing new (Y, 24 Nov 2026): one quiet "Last call" note in the notification panel,
     * no pop-up and no sound; the next call replaces it. Share in group when nobody has the number.
     */
    private fun postLastCall(note: AfterCallNote, open: PendingIntent, at: Long) {
        val builder = NotificationCompat.Builder(context, LAST_CALL)
            .setSmallIcon(R.drawable.ic_stat_found_with)
            .setColor(ACCENT)
            // Told as the call starts, it isn't the last call yet.
            .setSubText(if (Features.tellsAtStart) null else "Last call")
            .setWhen(at)
            .addExtras(about(note.number))
            .setContentTitle(note.title)
            .setContentText(note.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(note.text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(open)
        if (note.nobody) builder.addAction(0, "Share in group", action(ACTION_SHARE_GROUP, ""))
        else builder.addAction(0, "Copy number", action(ACTION_COPY, note.number))
        builder.addAction(0, "Truecaller", action(ACTION_TRUECALLER, note.number))
        @Suppress("MissingPermission")
        runCatching { NotificationManagerCompat.from(context).notify(TAG_LAST_CALL, 1, builder.build()) }
    }

    /**
     * A call that was told about as it started turned out missed (Y, 2 Jan 2027): the same notification says
     * so, in its place, without popping up again. Opened or swiped away, it has been seen and stays away.
     */
    fun postMissed(told: ToldCall, title: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val tag = if (told.nobody) TAG_LAST_CALL else TAG_CALL
        val there = runCatching { manager.activeNotifications }.getOrNull().orEmpty()
            .any { it.tag == tag && it.notification.extras.getString(EXTRA_NUMBER) == told.e164 }
        if (!there) return
        postCall(AfterCallNote(if (told.nobody) Alert.QUIET else Alert.SILENT, title, told.text, told.e164, told.isNew, told.nobody), told.at)
    }

    /** The note about a call from this number goes. */
    fun cancelCall(e164: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(TAG_CALL, e164.hashCode()) }
    }

    /** Which number a call note is about, to find it again. */
    private fun about(e164: String) = Bundle().apply { putString(EXTRA_NUMBER, e164) }

    /**
     * Caller ID without "Display over other apps" (29 Nov 2026): who is calling and who you know has the
     * number, as a pop-up notification while the phone rings. Its channel has no sound, so it never plays over
     * the ringtone. On a locked phone it shows over the ringing screen, above Answer and Decline; on one in
     * use, Android keeps its own call banner on top. [more]: a further line, seen when it is opened out.
     */
    fun postRinging(e164: String, title: String, line: String?, more: String? = null) {
        if (!canPost()) return
        val text = line ?: PhoneNumbers.display(e164)
        val notification = NotificationCompat.Builder(context, CALLS_QUIET)
            .setSmallIcon(R.drawable.ic_stat_found_with)
            .setColor(ACCENT)
            // The whole first line is for the name: no "Calling now" or time beside it, which cut it short.
            .setShowWhen(false)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(text, more).joinToString("\n")))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            // Without sound through its channel, not setSilent: Android never pops up a notification marked
            // silent, so until 22 Dec 2026 this one was only ever in the panel.
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(90_000)
            .build()
        @Suppress("MissingPermission")
        runCatching { NotificationManagerCompat.from(context).notify(TAG_RINGING, 1, notification) }
    }

    fun cancelRinging() {
        runCatching { NotificationManagerCompat.from(context).cancel(TAG_RINGING, 1) }
    }

    /** A button on a notification: opens WhoHas's invisible [NumberActionActivity] with the number. */
    private fun action(name: String, e164: String): PendingIntent {
        val intent = Intent(context, NumberActionActivity::class.java).setAction(name).putExtra(EXTRA_NUMBER, e164)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        return PendingIntent.getActivity(context, (name + e164).hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * One change to one number (23 Nov 2026): "Raju Plumber · 2 more people have this number · now 14".
     * Pops up without sound and opens that number's card (your own for [e164] = your number). A later
     * change to the same number replaces it. Android stacks four or more under WhoHas by itself.
     */
    fun postChange(e164: String?, title: String, text: String) {
        if (!canPost()) return
        val open = if (e164 == null) {
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_UPDATES)
        } else {
            Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_NUMBER)
                .putExtra(EXTRA_NUMBER, e164)
                .putExtra(EXTRA_KEY, app.foundwith.data.LocalStore(context).openKey)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val id = (e164 ?: "updates").hashCode()
        val pending = PendingIntent.getActivity(context, ("c" + id).hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(context, CHANGES)
            .setSubText("New")      // a change: marked New, as on calls (24 Nov 2026)
            .setSmallIcon(R.drawable.ic_stat_found_with)
            .setColor(ACCENT)
            .setContentTitle(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
        if (text.isNotEmpty()) builder.setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        @Suppress("MissingPermission")
        runCatching { NotificationManagerCompat.from(context).notify(TAG_CHANGES, id, builder.build()) }
    }

    /** A number's card was opened: its change and join notifications go (23 Nov 2026). */
    fun cancelNumber(e164: String) {
        runCatching {
            val manager = NotificationManagerCompat.from(context)
            manager.cancel(TAG_CHANGES, e164.hashCode())
            manager.cancel(TAG_JOINED, e164.hashCode())
        }
    }

    /** "2 changes on WhoHas": opens Updates. One notification that is replaced by the next (before 23 Nov 2026). */
    fun postChanges(title: String, text: String) {
        if (!canPost()) return
        val open = Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_UPDATES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, 1, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(context, CHANGES)
            .setSubText("New")      // a change: marked New, as on calls (24 Nov 2026)
            .setSmallIcon(R.drawable.ic_stat_found_with)
            .setColor(ACCENT)
            .setContentTitle(title)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .addAction(0, "Open Updates", pending)
        if (text.isNotEmpty()) builder.setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        @Suppress("MissingPermission")
        runCatching { NotificationManagerCompat.from(context).notify(TAG_CHANGES, 1, builder.build()) }
    }

    /** "You're Popular now" or "2 more people and you're Highly popular". Silent; opens Updates (its banner is there). */
    fun postLevel(title: String, text: String) {
        if (!canPost()) return
        val open = Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_UPDATES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, 2, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, LEVEL)
            .setSmallIcon(R.drawable.ic_stat_found_with)
            .setColor(ACCENT)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .addAction(0, "Share in group", action(ACTION_SHARE_GROUP, ""))
            .build()
        @Suppress("MissingPermission")
        runCatching { NotificationManagerCompat.from(context).notify(TAG_LEVEL, 2, notification) }
    }

    /**
     * "Ravi Kumar joined with your link" (23 Nov 2026), with Share in group; one per person. Opens their
     * card when the phone has their number, else Updates. [shownAt]: as in [postJoined].
     */
    fun postLinkJoined(ref: String, e164: String?, title: String, text: String, shownAt: Long? = null) {
        if (!canPost()) return
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (e164 != null) {
            open.setAction(ACTION_OPEN_NUMBER).putExtra(EXTRA_NUMBER, e164)
                .putExtra(EXTRA_KEY, app.foundwith.data.LocalStore(context).openKey)
        } else {
            open.setAction(ACTION_OPEN_UPDATES)
        }
        val pending = PendingIntent.getActivity(context, ("l" + ref).hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, JOINED)
            .setSubText("New")
            .setSmallIcon(R.drawable.ic_stat_found_with)
            .setColor(ACCENT)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)   // pops up, like a friend joining (24 Nov 2026)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .addAction(0, "Share in group", action(ACTION_SHARE_GROUP, ""))
            .updateOf(shownAt)
            .build()
        @Suppress("MissingPermission")
        runCatching { NotificationManagerCompat.from(context).notify(TAG_LINKED, ref.hashCode(), notification) }
    }

    /**
     * "Priya joined WhoHas · Has your number · 23 people have it now". Pops up without sound; tapping opens
     * their card. [shownAt]: when this join's notification first showed; it is then updated where it is,
     * keeping its time and without popping up again.
     */
    fun postJoined(e164: String, title: String, text: String?, shownAt: Long? = null) {
        if (!canPost()) return
        val open = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_NUMBER)
            .putExtra(EXTRA_NUMBER, e164)
            .putExtra(EXTRA_KEY, app.foundwith.data.LocalStore(context).openKey)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, ("j" + e164).hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(context, JOINED)
            .setSubText("New")      // a change: marked New, as on calls (24 Nov 2026)
            .setSmallIcon(R.drawable.ic_stat_found_with)
            .setColor(ACCENT)
            .setContentTitle(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .updateOf(shownAt)
        if (text != null) builder.setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        @Suppress("MissingPermission")
        runCatching { NotificationManagerCompat.from(context).notify(TAG_JOINED, e164.hashCode(), builder.build()) }
    }

    private fun NotificationCompat.Builder.updateOf(shownAt: Long?) = apply {
        if (shownAt != null) setWhen(shownAt).setOnlyAlertOnce(true)
    }

    /** "Friends who join" can show: notifications are on, and that kind isn't off in Android's own settings. */
    fun canTellJoins(): Boolean = canPost() && runCatching {
        context.getSystemService(NotificationManager::class.java).getNotificationChannel(JOINED)
    }.getOrNull()?.importance != NotificationManager.IMPORTANCE_NONE

    /** The join notifications in the panel now, and when each first showed. */
    fun joinsShown(): JoinsShown = JoinsShown(runCatching {
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.tag == TAG_JOINED || it.tag == TAG_LINKED }
            .associate { (it.tag to it.id) to it.notification.`when` }
    }.getOrDefault(emptyMap()))

    class JoinsShown internal constructor(private val at: Map<Pair<String, Int>, Long>) {
        fun contact(e164: String): Long? = at[TAG_JOINED to e164.hashCode()]
        fun link(ref: String): Long? = at[TAG_LINKED to ref.hashCode()]
    }

    /** The count of a number went up moments before its owner joined: the join's notification says it now. */
    fun cancelChange(e164: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(TAG_CHANGES, e164.hashCode()) }
    }

    fun cancelAll() = runCatching { NotificationManagerCompat.from(context).cancelAll() }

    companion object {
        // New ids on 4 Dec 2026, without the dot on the app icon (were callers, calls_other, after_call).
        const val CALLS_SOUND = "unknown_callers"
        const val CALLS_QUIET = "other_calls"
        const val LAST_CALL = "call_notes"
        private const val TAG_LAST_CALL = "last_call"
        private const val TAG_RINGING = "ringing"
        const val CHANGES = "number_changes"
        const val LEVEL = "level"
        const val JOINED = "friends_joined"
        private const val TAG_JOINED = "joined"
        const val ACTION_OPEN_NUMBER = "app.foundwith.OPEN_NUMBER"
        const val ACTION_OPEN_UPDATES = "app.foundwith.OPEN_UPDATES"
        const val ACTION_COPY = "app.foundwith.COPY_NUMBER"
        const val ACTION_TRUECALLER = "app.foundwith.TRUECALLER"
        const val ACTION_SHARE_GROUP = "app.foundwith.SHARE_GROUP"
        const val EXTRA_NUMBER = "number"
        const val EXTRA_KEY = "key"
        private const val TAG_CALL = "call"
        private const val TAG_CHANGES = "changes"
        private const val TAG_LEVEL = "level"
        private const val TAG_LINKED = "linked"
        private const val GROUP_CALLS = "calls"
        /** The notifications that make the dot on the app icon: things that show in Updates. */
        private val UPDATE_TAGS = setOf(TAG_CHANGES, TAG_JOINED, TAG_LINKED, TAG_LEVEL)
        /** Notes after a call (not the one while it rings, which goes when the call ends). */
        private val CALL_NOTE_TAGS = setOf(TAG_CALL, TAG_LAST_CALL)
    }
}
