package app.foundwith.call

import android.content.Context
import android.media.AudioManager
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.foundwith.Features
import app.foundwith.core.OwnCalls
import app.foundwith.graph
import app.foundwith.work.QuickSync
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * WhoHas's own list of calls, in the version without the call log permission (24 Dec 2026). As the phone's
 * caller ID app it hears each call's number from [WhoHasScreeningService] as the call starts, and from the
 * phone's state ([CallEndedReceiver]) when it is picked up and ends. The list then does what the call log does
 * in the other version: the Calls tab, the note after a call, and updates on those numbers.
 */
object CallRecorder {
    private const val TAG = "FoundWithCalls"

    /** Never before the person agreed on the caller ID card, nor in the version that reads the call log. */
    private fun on(context: Context): Boolean {
        val graph = context.graph
        return !Features.callLog && graph.auth.isSignedIn && graph.store.syncEnabledHint && graph.book.seesCalls()
    }

    /** A call starts, in or out. */
    fun started(context: Context, raw: String?, outgoing: Boolean) {
        val app = context.applicationContext
        if (!on(app)) return
        val at = System.currentTimeMillis()
        app.graph.scope.launch {
            app.graph.store.changeOwnCalls { OwnCalls.started(it, raw, outgoing, at) }
            Log.i(TAG, "call started, ${if (outgoing) "out" else "in"}")
            if (!app.graph.book.hasPhonePermission()) CallEndWorker.start(app)
        }
    }

    /** [older]: this word came late, and is about a call before the one that is ringing now. */
    suspend fun pickedUp(context: Context, at: Long, older: Boolean) {
        if (on(context)) context.graph.store.changeOwnCalls { OwnCalls.pickedUp(it, at, older) }
    }

    /** [sure]: false when nobody told WhoHas how the call went, only that no call is on. */
    suspend fun ended(context: Context, at: Long, older: Boolean = false, sure: Boolean = true) {
        if (on(context)) context.graph.store.changeOwnCalls { OwnCalls.ended(it, at, older, sure) }
    }

    /** The finished call shows in WhoHas when it is open, and its number goes to the server for updates on it. */
    suspend fun show(context: Context) {
        val graph = context.graph
        if (!on(context)) return
        if (graph.inFront) graph.model.reloadPhone(force = true)
        if (QuickSync.sendChanges(context)) graph.model.refresh()
    }
}

/**
 * Without the Phone permission Android doesn't say when a call ends. So WhoHas looks a little later, and again,
 * until no call is on. The note comes a bit late then, and says "Call from" and not whether it was missed.
 */
class CallEndWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        if (busy(applicationContext) && runAttemptCount < 240) Result.retry()
        else {
            CallRecorder.ended(applicationContext, System.currentTimeMillis(), sure = false)
            AfterCall.checkUntilDone(applicationContext)
            CallRecorder.show(applicationContext)
            Result.success()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("FoundWithCalls", "looking for the end of a call failed", e)
        Result.success()
    }

    /** Ringing or talking, as the sound tells: this needs no permission. */
    private fun busy(context: Context): Boolean =
        context.getSystemService(AudioManager::class.java)?.mode.let { it != null && it != AudioManager.MODE_NORMAL }

    companion object {
        private const val NAME = "found-with-own-call-end"

        fun start(context: Context) {
            val request = OneTimeWorkRequestBuilder<CallEndWorker>()
                .setInitialDelay(Duration.ofSeconds(40))
                .setBackoffCriteria(BackoffPolicy.LINEAR, Duration.ofSeconds(30))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }
}
