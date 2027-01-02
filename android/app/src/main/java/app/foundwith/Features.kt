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

    /** The Calls tab, the notes after calls and the card while it rings. An app can be the caller ID app since Android 10. */
    val calls: Boolean get() = BuildConfig.CALLS && (callLog || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)

    val callsFrom: CallsFrom get() = if (!calls) CallsFrom.NOWHERE else if (callLog) CallsFrom.CALL_LOG else CallsFrom.CALLER_ID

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
