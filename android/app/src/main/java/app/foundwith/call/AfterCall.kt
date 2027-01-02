package app.foundwith.call

import android.content.Context
import android.os.Build
import android.provider.CallLog
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.foundwith.BuildConfig
import app.foundwith.Features
import app.foundwith.core.AfterCallRules
import app.foundwith.core.Alert
import app.foundwith.core.Brands
import app.foundwith.core.CallCatchUp
import app.foundwith.core.CallEvent
import app.foundwith.core.CallStartRules
import app.foundwith.core.CallType
import app.foundwith.core.CallerInfo
import app.foundwith.core.HealthDay
import app.foundwith.core.Naming
import app.foundwith.core.ToldCalls
import app.foundwith.data.ApiException
import app.foundwith.data.Holder
import app.foundwith.data.LookupResult
import app.foundwith.data.OfflineException
import app.foundwith.graph
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * After a call: who knows the caller. WhoHas learns that a call ended from the phone's state
 * ([CallEndedReceiver]) and, where it may read the call log, from that too, in these ways
 * (whichever comes first handles the call, once):
 *  1. While WhoHas is running, it watches the call log itself and checks at once (23 Nov 2026).
 *  2. Otherwise Android wakes it when the call log changes (a content trigger, no extra permission).
 *  3. Every time the app opens.
 *  4. A wake-up from the server a few times a day, for phones that stop apps in the background.
 * A call is only notified about within the hour; later than that it just shows in Calls, and it
 * counts as "late" for the phone-settings fix and the brand health numbers.
 */
object AfterCall {
    private const val WATCH = "found-with-after-call-watch"
    private const val NOW = "found-with-after-call-now"
    private const val RETRY = "found-with-after-call-retry"
    private val lock = Mutex()

    /** Arms the call-log trigger. Each run re-arms it, so the chain never breaks. */
    fun watch(context: Context, rearm: Boolean = false) {
        if (!BuildConfig.CALL_LOG) return
        CallLogWatcher.start(context)
        val constraints = Constraints.Builder()
            .addContentUriTrigger(CallLog.Calls.CONTENT_URI, true)
            // As soon as Android allows (23 Nov 2026: was 2 s and up to 15 s): half a second for the
            // call log to settle, and never more than 2 seconds after the first change.
            .setTriggerContentUpdateDelay(Duration.ofMillis(500))
            .setTriggerContentMaxDelay(Duration.ofSeconds(2))
            .build()
        val request = OneTimeWorkRequestBuilder<AfterCallWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WATCH,
            if (rearm) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    /** Check now (app opened, or a wake-up from the server). */
    fun runNow(context: Context) {
        if (!Features.calls) return
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AfterCallWorker>().build())
    }

    /**
     * No internet just after a call, or a busy server: try again shortly, when online (still only
     * within the hour). One retry job at a time; it keeps retrying itself until the check succeeds.
     */
    private fun retryWhenOnline(context: Context) {
        val request = OneTimeWorkRequestBuilder<AfterCallRetryWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(Duration.ofSeconds(20))
            .setBackoffCriteria(BackoffPolicy.LINEAR, Duration.ofSeconds(30))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(RETRY, ExistingWorkPolicy.KEEP, request)
    }

    fun cancelAll(context: Context) {
        CallLogWatcher.stop(context)
        CallEndWorker.cancel(context)
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(WATCH)
        wm.cancelUniqueWork(NOW)
        wm.cancelUniqueWork(RETRY)
    }

    /**
     * Checks, then checks again if another call ended meanwhile (a missed call and the call back),
     * so that call doesn't wait for the next change. Returns false when some call needs a retry.
     */
    suspend fun checkUntilDone(context: Context): Boolean {
        repeat(3) {
            if (!check(context)) return false          // waiting for the network: the retry job has it
            if (!hasUnhandled(context)) return true
        }
        return true
    }

    suspend fun hasUnhandled(context: Context): Boolean {
        val graph = context.graph
        if (!graph.book.seesCalls()) return false
        val now = System.currentTimeMillis()
        val handled = graph.store.callState().first
        return graph.book.calls(sinceMs = now - CallCatchUp.NOTIFY_WITHIN_MS, limit = 20)
            .any { it.id !in handled && it.isEligible }
    }

    /** Handles every call not yet handled. Returns false when some call needs a network retry. */
    suspend fun check(context: Context): Boolean = lock.withLock {
        val graph = context.graph
        // Only after the person agreed on the Allow card (Play's disclosure rule), even if the call
        // log permission was granted some other way.
        if (!graph.auth.isSignedIn || !graph.store.syncEnabledHint || !graph.book.seesCalls()) return@withLock true
        // The sign-in token is refreshed (when it's old) while the call log is read, not after.
        graph.scope.launch { runCatching { graph.auth.idToken(forceRefresh = false) } }
        val now = System.currentTimeMillis()
        val (handledIds, lateAt, healthNow) = graph.store.callState()
        val handled = handledIds.toMutableSet()
        val late = lateAt.toMutableList()
        val zone = ZoneId.of("Asia/Kolkata")
        val today = LocalDate.now(zone).toString()
        var health = healthNow ?: HealthDay(today)
        if (health.day != today) {
            sendHealth(context, health)
            health = HealthDay(today)
        }

        // Calls that were told about as they started (the full version): nothing new about them now.
        if (Features.tellsAtStart) CallStart.settle()
        val told = if (Features.tellsAtStart) graph.store.toldCalls() else emptyList()

        val calls = graph.book.calls(sinceMs = now - CallCatchUp.LOOK_BACK_MS, limit = 300)
        if (STARTED !in handled) {
            // First run after allowing the call log: calls from before that are history, not news.
            // Calls after it are news even when this first run comes late, for example when the
            // first call after install is what wakes it. When the moment of allowing isn't known
            // (allowed in Android settings, or an older version), the install time stands in.
            val since = graph.store.callsWatchedSince.takeIf { it > 0 }
                ?: runCatching { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }.getOrNull()
                ?: now
            val history = calls.filter { it.at < since }.map { it.id }
            graph.store.saveCallState(history + STARTED, late, health)
            handled += history
            handled += STARTED
            if (history.size == calls.size) return@withLock true
        }
        val plan = CallCatchUp.plan(calls, handled, now)
        Log.i(TAG, "check: ${calls.size} calls, ${plan.toNotify.size} to check, ${plan.tooLate.size} late")
        val index = graph.store.index()
        val baseline = graph.store.changeLog()?.baseline.orEmpty()
        val blocked = graph.store.blockedRefs
        val hour = LocalTime.now(zone).hour
        var needsRetry = false

        val notifying = graph.store.tellsCalls
        for (call in plan.toNotify) {
            val e164 = call.e164
            if (e164 == null || !notifying) {          // hidden number, or calls switched off: nothing to look up
                handled += call.id
                continue
            }
            val atStart = ToldCalls.of(call, told)
            if (atStart != null) {
                handled += call.id
                health = health.seen(checkedInTime = true, secondsAfterEnd = 0)
                if (call.type == CallType.MISSED || call.type == CallType.REJECTED) graph.notifier.postMissed(atStart,
                    AfterCallRules.missedTitle(atStart.saved, atStart.who, CallCatchUp.repeats(call, calls)))
                Log.i(TAG, "call ${call.id} ${call.type}: told as it started")
                continue
            }
            // Only this number's contact, not the whole address book: it's quicker.
            val contactName = runCatching { graph.book.contactFor(e164) }.getOrNull()?.shownName
            val info = try {
                callerInfo(context, e164, contactName, index.refByE164[e164], baseline, blocked)
            } catch (e: OfflineException) {
                needsRetry = true
                continue
            } catch (e: ApiException) {
                Log.w(TAG, "after-call lookup failed: ${e.code}")
                // A busy server (too many requests, or a moment's outage) isn't a reason to drop
                // the call: try again shortly, still only within the hour.
                if (e.code == "rate_limited" || e.status >= 500) {
                    needsRetry = true
                    continue
                }
                null
            }
            handled += call.id
            // How fast: from the end of the call to now, when it is checked and told.
            health = health.seen(checkedInTime = true, secondsAfterEnd = ((System.currentTimeMillis() - call.endedAt) / 1000).coerceAtLeast(0))
            Log.i(TAG, "call ${call.id} checked ${System.currentTimeMillis() - call.endedAt} ms after it ended")
            if (info == null) continue
            val note = AfterCallRules.decide(call, info, hour, CallCatchUp.repeats(call, calls),
                everyCall = Features.tellsAtStart || graph.store.notifyEveryCall, popEvery = Features.tellsAtStart)
            Log.i(TAG, "call ${call.id} ${call.type}: ${note.alert} (has ${info.total}, name ${info.ownerName != null})")
            // Asking for permissions when they're needed (30 Nov 2026): a call WhoHas had an answer for
            // is the moment to offer notifications and, after three, caller ID.
            if (info.total > 0 && !call.isHidden) graph.store.foundCaller(info.knownNames.firstOrNull(), call.at)
            val wanted = when {
                note.alert == Alert.NONE -> false
                Features.tellsAtStart -> graph.store.wants(CallStartRules.switchFor(call.isDialled, AfterCallRules.isSaved(info), note))
                note.alert == Alert.SOUND -> graph.store.notifyUnknownCalls
                note.alert == Alert.SILENT -> graph.store.notifyOtherCalls
                else -> graph.store.notifyEveryCall
            }
            if (wanted) {
                graph.notifier.postCall(note, popAgain = Features.tellsAtStart)
                // A quiet note isn't news: the next change to this number still pops up.
                if (note.alert != Alert.QUIET) graph.store.setLastNotified(e164, info.total)
            }
        }
        // Older calls from the same number were folded into the newest one's notification.
        for (call in calls) if (call.id !in handled && now - call.at <= CallCatchUp.NOTIFY_WITHIN_MS &&
            plan.toNotify.any { it.e164 == call.e164 && it.id in handled }) handled += call.id
        // An app update stops WhoHas until it next runs: calls in that gap went late because of the
        // update, not because the phone stopped it, so they don't count towards "Your phone stopped
        // WhoHas" (24 Nov 2026). The first check after each update knows by the install time.
        val updatedAt = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        val firstAfterUpdate = updatedAt > 0 && graph.store.checkedUpdateAt != updatedAt
        for (call in plan.tooLate) {
            handled += call.id
            if (firstAfterUpdate && call.at >= updatedAt - CallCatchUp.NOTIFY_WITHIN_MS) continue
            health = health.seen(checkedInTime = false)
            late += now
        }
        if (firstAfterUpdate) graph.store.checkedUpdateAt = updatedAt
        graph.store.saveCallState(handled, late.filter { now - it <= CallCatchUp.LOOK_BACK_MS }, health)
        if (needsRetry) retryWhenOnline(context)
        !needsRetry
    }

    private suspend fun callerInfo(context: Context, e164: String, contactName: String?, ref: String?,
                                   baseline: Map<String, Int>, blocked: Set<String>): CallerInfo {
        val graph = context.graph
        val result = graph.api.lookup(e164, "call")
        // The card opened from the notification shows this same result, without looking again.
        graph.lookups[e164] = result
        runCatching { graph.store.saveCallLookup(e164, result) }
        return callerInfo(context, contactName, ref, baseline, blocked, graph.store.lastNotified(e164), result)
    }

    /** What a look-up says about a caller, with the names this phone has for the people in it. */
    internal suspend fun callerInfo(context: Context, contactName: String?, ref: String?, baseline: Map<String, Int>,
                                    blocked: Set<String>, lastNotified: Int?, result: LookupResult): CallerInfo = CallerInfo(
        contactName = contactName,
        total = result.total,
        lowerBound = result.totalIsLowerBound,
        knownNames = result.known.mapNotNull { holderName(context, it) }.sortedBy { Naming.looksLikeNumber(it) },
        ownerName = result.name,
        popularName = result.popularName,
        previousTotal = (ref ?: result.ref).let { baseline[it] },
        blocked = result.ref in blocked || result.hidden || result.takenOut,
        lastNotified = lastNotified,
    )

    /**
     * What you call someone who has the number; null without a name: "Known to +91 …" tells nobody anything. Except in the
     * full version, where people from the call log are people you know: there it's their number (Y, 2 Jan 2027).
     */
    internal suspend fun holderName(context: Context, holder: Holder): String? {
        val label = holder.contactRef?.let { context.graph.store.index().byRef[it] }
        return Naming.person(label?.name, holder.name, label?.e164)
            .takeUnless { Naming.looksLikeNumber(it) && context.graph.book.callsCount() != true }
    }

    private suspend fun sendHealth(context: Context, day: HealthDay) {
        if (day.callsSeen == 0) return
        runCatching {
            context.graph.api.sendHealth(day.day, Brands.reportName(Build.MANUFACTURER), Build.VERSION.SDK_INT,
                day.callsSeen, day.callsChecked, day.within10s, day.within60s)
        }
    }

    private const val TAG = "FoundWithAfterCall"
    /** Marks that the first run has happened (call log ids are never negative). */
    private const val STARTED = -1L
}

class AfterCallWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            AfterCall.checkUntilDone(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FoundWithAfterCall", "check failed", e)
        }
        AfterCall.watch(applicationContext, rearm = true)
        return Result.success()
    }
}

/** Retries the check until it gets through (see AfterCall.retryWhenOnline). */
class AfterCallRetryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        when {
            AfterCall.check(applicationContext) -> Result.success()
            runAttemptCount < 40 -> Result.retry()   // linear 30 s steps: well past the hour
            else -> Result.success()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("FoundWithAfterCall", "retry failed", e)
        if (runAttemptCount < 40) Result.retry() else Result.success()
    }
}
