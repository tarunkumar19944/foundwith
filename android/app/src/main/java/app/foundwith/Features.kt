package app.foundwith

import android.Manifest
import android.os.Build
import app.foundwith.core.CallsFrom

/**
 * What this version of the app can do. Three are built from the same code (android/README.md): "full" reads
 * Android's call log; "callerId" (24 Dec 2026) is the phone's caller ID app and keeps its own list of calls, so
 * it doesn't need the call log permission, which Google Play has to approve; "contactsOnly" has no calls.
 */
object Features {
    const val callLog: Boolean = BuildConfig.CALL_LOG

    /** The Calls tab and the notes about calls. An app can be the caller ID app since Android 10. */
    val calls: Boolean get() = BuildConfig.CALLS && (callLog || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)

    val callsFrom: CallsFrom get() = if (!calls) CallsFrom.NOWHERE else if (callLog) CallsFrom.CALL_LOG else CallsFrom.CALLER_ID

    /**
     * The phone's caller ID app: the card over the ringing screen. Only in the version without the call log
     * permission, which sees calls no other way (Y, 2 Jan 2027: "I don't want any caller id in this app").
     */
    const val callerId: Boolean = BuildConfig.CALLS && !BuildConfig.CALL_LOG

    /**
     * Calls are told about the moment they start ([app.foundwith.call.CallStart], Y, 2 Jan 2027), and every change
     * in the call log and the contacts is. Android says the number that early only to an app that may read the call log.
     */
    const val tellsAtStart: Boolean = BuildConfig.CALLS && BuildConfig.CALL_LOG

    /**
     * Calls can count for other people like contacts do, once the call log is allowed on the card that says so,
     * until it is turned off in Settings (Y, 2 Jan 2027). Never in the version for Google Play: it promises that they don't, and Google's rules
     * for the call log don't allow it. The server keeps the two apart (migration 0011).
     */
    const val callsCanCount: Boolean = BuildConfig.CALLS && BuildConfig.CALL_LOG

    /**
     * A number's page with the Circle (Y, 2 Jan 2027, ui/NumberPage). Only the full version has it until Y has
     * tried it on his phone; the version for Google Play keeps the page it was tested and sent with.
     */
    const val circle: Boolean = BuildConfig.CIRCLE

    /** Stands for being the phone's caller ID app where the other versions have a permission's name. */
    const val CALLER_ID_APP = "caller_id_app"

    /** What WhoHas asks for to see calls. */
    val callsAccess: String get() = if (callLog) Manifest.permission.READ_CALL_LOG else CALLER_ID_APP
}
