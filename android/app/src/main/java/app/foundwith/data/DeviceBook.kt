package app.foundwith.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.foundwith.Features
import app.foundwith.call.RingPopup
import app.foundwith.core.CallEvent
import app.foundwith.core.CallType
import app.foundwith.core.OwnCalls
import app.foundwith.core.PhoneContact
import app.foundwith.core.PhoneNumbers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A number saved on the phone, exactly as typed, with the contact's name. [label] is the phone's
 * own word for the number ("Mobile", "Work") and [multiple] is true when the contact has more
 * than one number, so the Contacts tab can show "Ravi Kumar (Work)".
 */
data class SavedNumber(
    val raw: String,
    val name: String?,
    val label: String? = null,
    val starred: Boolean = false,
    val contactId: Long = 0,
    val multiple: Boolean = false,
) {
    val e164: String? get() = PhoneNumbers.normalise(raw)
    val shownName: String? get() = name?.let { if (multiple && label != null) "$it ($label)" else it }
}

/** Reads the phone's contacts and calls: Android's call log, or WhoHas's own list ([Features]). */
class DeviceBook(private val context: Context, private val store: LocalStore) {

    /**
     * WhoHas may read contacts: the person tapped Allow contacts on the card that says what is sent
     * ([LocalStore.contactsAgreed]), and Android allows it. Until both, contacts aren't even looked at.
     */
    fun hasContactsPermission(): Boolean = store.contactsAgreed && granted(Manifest.permission.READ_CONTACTS)

    /** Whether Android allows [permission] now, also when it was turned on in Android's own settings. */
    fun allowed(permission: String): Boolean = if (permission == Features.callsAccess) seesCalls() else granted(permission)

    /**
     * WhoHas may see calls: the call log permission, or, in the version without it, being the phone's caller
     * ID app after the person tapped the card that says what is sent. Always false in the contactsOnly build.
     */
    fun seesCalls(): Boolean = Features.calls &&
        (if (Features.callLog) granted(Manifest.permission.READ_CALL_LOG) else store.callsAgreed && RingPopup.isCallerId(context))

    /**
     * Whether this person's calls count for other people like contacts do, in the full version. On as soon as the call
     * log is allowed, without a question of its own (Y, 2 Jan 2027: "Don't ask user for yes, it's default yes"): the
     * card before Android's question says it ([app.foundwith.core.DataNotice.CALLS_COUNT]). Off once it is turned off in
     * Settings. Null where there is nothing to say: no call log, or another version, whose calls never count.
     */
    fun callsCount(): Boolean? = if (Features.callsCanCount && seesCalls()) !store.callsOff else null

    /** Phone: Android tells WhoHas at once when a call is picked up and ends ([app.foundwith.call.CallEndedReceiver]). */
    fun hasPhonePermission(): Boolean = Features.calls && granted(Manifest.permission.READ_PHONE_STATE)

    fun hasNotificationPermission(): Boolean =
        (Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /**
     * Every number in contacts. Phones often hold the same contact two or three times (SIM, Google,
     * WhatsApp): the same number under the same name appears once.
     */
    suspend fun contacts(): List<SavedNumber> = withContext(Dispatchers.IO) {
        if (!hasContactsPermission()) return@withContext emptyList()
        val rows = ArrayList<SavedNumber>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL,
            ContactsContract.CommonDataKinds.Phone.STARRED,
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
        )
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null, null,
            )?.use { cursor ->
                val numberCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val nameCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val typeCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.LABEL)
                val starredCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.STARRED)
                val idCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                while (cursor.moveToNext()) {
                    val raw = cursor.getString(numberCol)?.trim()
                    if (raw.isNullOrEmpty()) continue
                    val label = runCatching {
                        ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                            context.resources, cursor.getInt(typeCol), cursor.getString(labelCol)).toString()
                    }.getOrNull()
                    rows += SavedNumber(raw, cursor.getString(nameCol)?.trim(), label,
                        cursor.getInt(starredCol) == 1, cursor.getLong(idCol))
                }
            }
        }
        val unique = rows.distinctBy { (it.e164 ?: it.raw) to it.name.orEmpty().lowercase() }
        val numbersPerContact = unique.groupingBy { it.contactId }.eachCount()
        unique.map { it.copy(multiple = (numbersPerContact[it.contactId] ?: 1) > 1) }
    }

    /**
     * The contact saved for one number, without reading the whole address book (after a call,
     * where every moment counts). Android's own number lookup, kept only when the saved number is
     * this exact number. Null when it isn't saved, or contacts aren't allowed.
     */
    suspend fun contactFor(e164: String): SavedNumber? = withContext(Dispatchers.IO) {
        if (!hasContactsPermission()) return@withContext null
        val uri = android.net.Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, android.net.Uri.encode(e164))
        val projection = arrayOf(ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.DISPLAY_NAME,
            ContactsContract.PhoneLookup.NUMBER, ContactsContract.PhoneLookup.TYPE, ContactsContract.PhoneLookup.LABEL,
            ContactsContract.PhoneLookup.STARRED)
        val found = ArrayList<SavedNumber>()
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val raw = cursor.getString(2)?.trim() ?: continue
                if (PhoneNumbers.normalise(raw) != e164) continue
                val label = runCatching {
                    ContactsContract.CommonDataKinds.Phone.getTypeLabel(context.resources, cursor.getInt(3), cursor.getString(4)).toString()
                }.getOrNull()
                found += SavedNumber(raw, cursor.getString(1)?.trim(), label, cursor.getInt(5) == 1, cursor.getLong(0))
            }
        }
        val first = found.firstOrNull() ?: return@withContext null
        // "Ravi (Work)" when Ravi has more than one number, as everywhere else.
        val numbers = runCatching {
            context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone._ID),
                "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?", arrayOf(first.contactId.toString()), null)
                ?.use { it.count } ?: 1
        }.getOrDefault(1)
        first.copy(multiple = numbers > 1)
    }

    /** Contacts with whether each is a favourite, for Invite friends. */
    suspend fun contactsForInvite(): List<PhoneContact> = contacts().map { PhoneContact(it.raw, it.name, it.starred) }

    /**
     * Recent calls, newest first (Android keeps a few hundred). [sinceMs] limits how far back.
     * Hidden numbers come back with an empty number.
     */
    suspend fun calls(sinceMs: Long = 0L, limit: Int = 500): List<CallEvent> = when {
        !seesCalls() -> emptyList()
        Features.callLog -> fromCallLog(sinceMs, limit)
        else -> OwnCalls.events(store.ownCalls(), System.currentTimeMillis()).filter { it.at >= sinceMs }.take(limit)
    }

    private suspend fun fromCallLog(sinceMs: Long, limit: Int): List<CallEvent> = withContext(Dispatchers.IO) {
        val out = ArrayList<CallEvent>()
        // When the row was written (Android 11+) tells when the call ended, for the speed numbers.
        val logged = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val projection = arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.TYPE,
            CallLog.Calls.DATE, CallLog.Calls.CACHED_NAME, CallLog.Calls.DURATION) +
            (if (logged) arrayOf(CallLog.Calls.LAST_MODIFIED) else emptyArray())
        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, projection, "${CallLog.Calls.DATE} >= ?", arrayOf(sinceMs.toString()),
                "${CallLog.Calls.DATE} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
                val numberCol = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
                val typeCol = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
                val dateCol = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
                val nameCol = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
                val durationCol = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)
                val loggedCol = if (logged) cursor.getColumnIndex(CallLog.Calls.LAST_MODIFIED) else -1
                while (cursor.moveToNext() && out.size < limit) {
                    val type = when (cursor.getInt(typeCol)) {
                        CallLog.Calls.INCOMING_TYPE -> CallType.ANSWERED
                        CallLog.Calls.MISSED_TYPE -> CallType.MISSED
                        CallLog.Calls.REJECTED_TYPE -> CallType.REJECTED
                        CallLog.Calls.OUTGOING_TYPE -> CallType.OUTGOING
                        CallLog.Calls.BLOCKED_TYPE -> CallType.BLOCKED
                        CallLog.Calls.VOICEMAIL_TYPE -> CallType.VOICEMAIL
                        CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> CallType.ELSEWHERE
                        else -> CallType.OTHER
                    }
                    out += CallEvent(cursor.getLong(idCol), cursor.getString(numberCol)?.trim(), type,
                        cursor.getLong(dateCol), cursor.getString(nameCol), cursor.getLong(durationCol),
                        loggedAt = if (loggedCol >= 0) cursor.getLong(loggedCol).takeIf { it > 0 } else null)
                }
            }
        }
        out
    }

    /** Distinct numbers of the calls, as the phone has them, for sync. */
    suspend fun callLogNumbers(): Set<String> =
        calls().mapNotNullTo(HashSet()) { it.raw?.takeIf { raw -> raw.isNotBlank() } }

    /** The name on the phone's own "Me" card, when there is one: to fill in "Add your name". */
    suspend fun ownerName(): String? = withContext(Dispatchers.IO) {
        if (!hasContactsPermission()) return@withContext null
        runCatching {
            context.contentResolver.query(android.provider.ContactsContract.Profile.CONTENT_URI,
                arrayOf(android.provider.ContactsContract.Profile.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.trim()?.takeIf { it.isNotEmpty() && it.any(Char::isLetter) } else null
            }
        }.getOrNull()
    }
}
