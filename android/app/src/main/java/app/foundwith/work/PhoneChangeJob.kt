package app.foundwith.work

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.CallLog
import android.provider.ContactsContract
import android.util.Log
import app.foundwith.BuildConfig
import app.foundwith.graph
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Wakes WhoHas about 2 seconds after the contacts or call log change, also with WhoHas closed, and
 * sends what changed (3 Dec 2026). Android's own job rather than WorkManager's: as a run ends it is
 * set up again with the same id, and Android hands the new one any change made during the run, so
 * it runs again for it. WorkManager's watcher was set up again only after its run, as a new job, and
 * missed what changed meanwhile (device test h3: a contact's number, saved a second after its name,
 * never went out while WhoHas was closed).
 */
class PhoneChangeJob : JobService() {
    @Volatile private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        Log.i(TAG, "phone changed: ${params.triggeredContentAuthorities?.joinToString() ?: "-"}")
        running = app.graph.scope.launch {
            try {
                val run = PhoneSync(app)
                if (!run.sync(SyncWorker.MODE_CHANGES)) {
                    // Couldn't send (a busy server): a full sync when it allows.
                    Scheduling.syncNow(app, delaySeconds = run.retryAfterSeconds ?: 0L)
                }
            } finally {
                // Set up again before finishing, with the same id: Android passes on what changed
                // during this run and starts the next run for it. Not after signing out.
                if (app.graph.auth.isSignedIn && app.graph.store.syncEnabledHint) schedule(app, replace = true)
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }

    companion object {
        /** Far above WorkManager's own job ids, which count up from 0. */
        const val ID = 2_000_000_042
        private const val TAG = "FoundWithSync"

        /** [replace]: set up again even when one is waiting (a waiting one keeps what it has seen). */
        fun schedule(context: Context, replace: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            if (!replace && jobs.getPendingJob(ID) != null) return
            val info = JobInfo.Builder(ID, ComponentName(context, PhoneChangeJob::class.java))
                .addTriggerContentUri(JobInfo.TriggerContentUri(ContactsContract.AUTHORITY_URI,
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .apply {
                    if (BuildConfig.CALL_LOG) addTriggerContentUri(JobInfo.TriggerContentUri(CallLog.Calls.CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                }
                // Wait 2 s for edits to settle, but never longer than 10 s.
                .setTriggerContentUpdateDelay(2_000L)
                .setTriggerContentMaxDelay(10_000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build()
            runCatching { jobs.schedule(info) }.onFailure { Log.w(TAG, "couldn't watch the phone", it) }
        }

        fun cancel(context: Context) {
            runCatching { context.getSystemService(JobScheduler::class.java)?.cancel(ID) }
        }
    }
}
