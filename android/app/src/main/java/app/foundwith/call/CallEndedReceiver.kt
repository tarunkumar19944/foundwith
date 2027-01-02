package app.foundwith.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log
import app.foundwith.Features
import app.foundwith.graph
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Ringing", "on a call" and "call ended" from Android itself (Y, 24 Nov 2026: notifications for missed and
 * dialled calls came minutes late on a Pixel). Android delivers the phone's state to this receiver at once
 * even when WhoHas is closed, unlike the call-log job, which Android may hold back for apps not used often.
 * Needs the Phone permission (READ_PHONE_STATE); without it this never runs and the call-log
 * watcher and job still do the work, only slower.
 *
 * In the version with the call log permission a call is told about as it starts (2 Jan 2027, [CallStart]).
 * When the phone goes back to idle, the call is written to the call log a moment later: this waits
 * for it (up to about 8 seconds), then checks, within the 10 seconds Android gives a receiver.
 *
 * In the version without the call log permission (24 Dec 2026) the same signal completes WhoHas's own list
 * of calls ([CallRecorder]), so there is nothing to wait for.
 */
class CallEndedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Features.calls || intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val at = System.currentTimeMillis()
        // Android sends each signal twice, once with the number: only to an app that may read the call log.
        @Suppress("DEPRECATION")
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.takeIf { it.isNotBlank() }
        when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                stayAwakeFor(if (Features.tellsAtStart) CallStart.ringing(context, number, at)
                    else number?.let { RingPopup.ringing(context, it, alreadyRinging = true) })
                return
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                if (Features.tellsAtStart) { stayAwakeFor(CallStart.offHook(context, number, at)); return }
                // Android can hand over "ended" for a call late, after the next one started ringing: then
                // the phone is ringing now, and that card stays (29 Nov 2026, the emulator test).
                if (!RingPopup.stillRinging(context)) RingPopup.gone(context)
                if (context.graph.book.seesCalls()) {
                    val late = phoneState(context) == TelephonyManager.CALL_STATE_RINGING
                    val pending = goAsync()
                    context.graph.scope.launch { try { CallRecorder.pickedUp(context, at, older = late) } finally { pending.finish() } }
                }
                return
            }
            TelephonyManager.EXTRA_STATE_IDLE -> if (Features.tellsAtStart) CallStart.ended(context)
                else if (!RingPopup.stillRinging(context)) RingPopup.gone(context)
            else -> return
        }
        val app = context.applicationContext
        val graph = app.graph
        if (!graph.auth.isSignedIn || !graph.store.syncEnabledHint || !graph.book.seesCalls()) return
        val late = phoneState(context) != TelephonyManager.CALL_STATE_IDLE
        val pending = goAsync()
        graph.scope.launch {
            try {
                if (Features.callLog) {
                    // Wait until the call that just ended is in the call log.
                    var waited = 0L
                    while (waited < WAIT_MS) {
                        delay(STEP_MS); waited += STEP_MS
                        // The new call shows up as one not yet handled.
                        if (runCatching { AfterCall.hasUnhandled(app) }.getOrDefault(false)) break
                    }
                } else CallRecorder.ended(app, at, older = late)
                AfterCall.checkUntilDone(app)
                Log.i(TAG, "call ended: checked ${System.currentTimeMillis() - at} ms after")
                // Not held up by the receiver's 10 seconds: the 15-minute sync sends the number if this doesn't.
                if (!Features.callLog) graph.scope.launch { runCatching { CallRecorder.show(app) } }
            } catch (e: Exception) {
                Log.w(TAG, "check after call ended failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    /** The phone keeps WhoHas awake until the look-up has its answer (a few seconds at most). */
    private fun stayAwakeFor(job: Job?) {
        if (job == null) return
        val pending = goAsync()
        job.invokeOnCompletion { pending.finish() }
    }

    private companion object {
        const val STEP_MS = 400L
        const val WAIT_MS = 8_000L
        const val TAG = "FoundWithAfterCall"
    }
}
