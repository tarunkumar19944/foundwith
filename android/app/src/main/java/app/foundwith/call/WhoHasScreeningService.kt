package app.foundwith.call

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.annotation.RequiresApi

/**
 * WhoHas as the phone's caller ID app (Y, 29 Nov 2026). Android calls this the moment a call starts: any
 * incoming one (from your contacts too, once contacts are allowed) and dialled ones. WhoHas never blocks or
 * silences anything: it lets every call through at once and shows who you know has the number ([RingPopup]).
 * Only in the version without the call log permission, where this is also how WhoHas knows of a call ([CallRecorder]).
 */
@RequiresApi(Build.VERSION_CODES.Q)
class WhoHasScreeningService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        // Always let the call ring as normal, straight away.
        respondToCall(details, CallResponse.Builder().build())
        val incoming = details.callDirection == Call.Details.DIRECTION_INCOMING
        val number = details.handle?.schemeSpecificPart
        CallRecorder.started(this, number, outgoing = !incoming)
        if (incoming) RingPopup.ringing(this, number)
    }
}
