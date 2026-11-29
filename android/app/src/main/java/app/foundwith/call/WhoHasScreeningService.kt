package app.foundwith.call

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.annotation.RequiresApi

/**
 * WhoHas as the phone's caller ID app (Y, 29 Nov 2026). Android calls this the moment a call from a
 * number not in your contacts starts. WhoHas never blocks or silences anything: it lets every call
 * through at once and shows who you know has the number ([RingPopup]).
 */
@RequiresApi(Build.VERSION_CODES.Q)
class WhoHasScreeningService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        // Always let the call ring as normal, straight away.
        respondToCall(details, CallResponse.Builder().build())
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) return
        RingPopup.ringing(this, details.handle?.schemeSpecificPart)
    }
}
