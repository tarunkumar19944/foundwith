package app.foundwith.call

import android.content.Context
import android.telephony.TelephonyManager
import android.util.Log
import app.foundwith.core.AfterCallNote
import app.foundwith.core.AfterCallRules
import app.foundwith.core.Alert
import app.foundwith.core.CallStartRules
import app.foundwith.core.PhoneNow
import app.foundwith.core.PhoneNumbers
import app.foundwith.core.ToldCall
import app.foundwith.data.LookupResult
import app.foundwith.graph
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Who has the number, the moment a call starts (Y, 2 Jan 2027: "Not at end, just start"): for calls that
 * come in and calls you make. Only in the version that reads the call log, as Android says the number with its
 * signal ([CallEndedReceiver]) only to that one; there it takes the place of the caller ID card.
 *
 * One notification for a call. It stays when the call ends, and then nothing new comes: [AfterCall] only turns
 * it into "Missed call". A call that can't be told now (no internet, or a phone that doesn't say a dialled
 * number this early) is told right after it ends, as before.
 */
object CallStart {
    private const val TAG = "FoundWithCallStart"
    private const val LOOKUP_MS = 8_000L

    private val jobs: MutableSet<Job> = ConcurrentHashMap.newKeySet()
    private val saving = Mutex()

    /** The phone rings. Returns the work still going on, for the receiver to stay awake for; null when there is none. */
    fun ringing(context: Context, raw: String?, at: Long): Job? {
        val e164 = raw?.let { PhoneNumbers.normalise(it) }
        return next(context, e164, dialled = false, at) { it.ringing(e164, at) }
    }

    /** A call is on: one you picked up, or one you make. */
    fun offHook(context: Context, raw: String?, at: Long): Job? {
        val e164 = raw?.let { PhoneNumbers.normalise(it) }
        return next(context, e164, dialled = true, at) { it.offHook(e164, at) }
    }

    /** The phone is quiet again. Android's signals come in order, so this is about the call before, never the next one. */
    fun ended(context: Context) { context.graph.store.phoneNow = PhoneNow() }

    /** Waits for a look-up still on its way, so the check after a call never tells the same call again. */
    suspend fun settle() { withTimeoutOrNull(LOOKUP_MS + 1_000L) { jobs.toList().joinAll() } }

    private fun next(context: Context, e164: String?, dialled: Boolean, at: Long, signal: (PhoneNow) -> PhoneNow.Next): Job? {
        val app = context.applicationContext
        val graph = app.graph
        val store = graph.store
        // Only after the person agreed on the Allow card, even if the permission was granted some other way.
        if (!graph.auth.isSignedIn || !store.syncEnabledHint || !graph.book.seesCalls()) return null
        val (now, starts) = signal(store.phoneNow)
        store.phoneNow = now
        if (!starts || e164 == null || !CallStartRules.tells(e164)) return null
        if (!store.tellsCalls || !graph.notifier.canPost()) return null
        // The signal came so late that the call is over: the check after the call has it.
        if (phoneState(app, unknown = TelephonyManager.CALL_STATE_RINGING) == TelephonyManager.CALL_STATE_IDLE) {
            Log.i(TAG, "the call is over already")
            return null
        }
        val job = graph.scope.launch {
            try {
                tell(app, e164, dialled, at)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "couldn't tell about a call as it started", e)
            }
        }
        jobs += job
        job.invokeOnCompletion { jobs -= job }
        return job
    }

    private suspend fun tell(context: Context, e164: String, dialled: Boolean, at: Long) {
        val graph = context.graph
        val store = graph.store
        val contactName = runCatching { graph.book.contactFor(e164) }.getOrNull()?.shownName
        val ref = store.index().refByE164[e164]
        val baseline = store.changeLog()?.baseline.orEmpty()
        val blocked = store.blockedRefs
        val lastNotified = store.lastNotified(e164)
        var shown: AfterCallNote? = null                       // what stands in the panel now

        suspend fun show(result: LookupResult) {
            val info = AfterCall.callerInfo(context, contactName, ref, baseline, blocked, lastNotified, result)
            val saved = AfterCallRules.isSaved(info)
            val note = CallStartRules.note(e164, dialled, info, at)
            val wanted = note.alert != Alert.NONE && store.wants(CallStartRules.switchFor(dialled, saved, note))
            val before = shown
            // It popped up from what the phone had, and the server says otherwise: nobody has it now, or it was taken out.
            if (before != null && (!wanted || before.alert != note.alert)) graph.notifier.cancelCall(e164)
            if (wanted && note != before) graph.notifier.postCall(note, at, popAgain = before == null)
            shown = note.takeIf { wanted }
            saving.withLock {
                store.saveToldCall(ToldCall(e164, at, dialled, AfterCallRules.who(info, e164), saved, note.text, note.isNew, note.nobody))
            }
            Log.i(TAG, "told ${System.currentTimeMillis() - at} ms after it started: dialled=$dialled ${note.alert} (has ${info.total})")
        }

        // What the phone already has is there at once, with or without internet; the server's answer corrects it.
        val kept = ref?.let { r -> store.cachedCards()?.cards?.firstOrNull { it.ref == r } }?.takeIf { it.total > 0 }?.asLookup(e164)
        if (kept != null) show(kept)
        val fresh = try {
            withTimeout(LOOKUP_MS) { graph.api.lookup(e164, "call") }
        } catch (e: TimeoutCancellationException) {
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "look-up as a call started failed", e)
            null
        }
        if (fresh != null) {
            // The card opened from the notification shows this same answer, without looking again.
            graph.lookups[e164] = fresh
            runCatching { store.saveCallLookup(e164, fresh) }
            show(fresh)
        }
        val answer = fresh ?: kept ?: return                   // no answer yet: told after the call
        if (answer.total <= 0) return
        store.foundCaller(answer.known.firstNotNullOfOrNull { AfterCall.holderName(context, it) }, at)
        // The refresh after the call doesn't tell the same count once more.
        if (shown?.alert == Alert.SILENT) store.setLastNotified(e164, answer.total)
    }
}

/** The phone's state right now: a signal can come seconds late. Phone is allowed, or there would be no signal. */
internal fun phoneState(context: Context, unknown: Int = TelephonyManager.CALL_STATE_IDLE): Int = runCatching {
    @Suppress("DEPRECATION", "MissingPermission")
    context.getSystemService(TelephonyManager::class.java).callState
}.getOrDefault(unknown)
