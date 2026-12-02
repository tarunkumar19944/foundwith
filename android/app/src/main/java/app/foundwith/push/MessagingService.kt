package app.foundwith.push

import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import android.os.SystemClock
import android.util.Log
import app.foundwith.call.AfterCall
import app.foundwith.work.QuickSync
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import app.foundwith.graph
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Push messages from the WhoHas server. None carries a name or a number:
 *  - "wake": check the call log for calls not yet checked (some phones stop apps in the background).
 *  - "cards", "joined", "invite": fetch the cards again, so Updates is fresh when the app opens.
 *  There is no daily summary any more; an old server's "evening" push is just a refresh.
 */
class MessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        graph.store.pushToken = token
        if (graph.auth.isSignedIn) RefreshWorker.enqueue(this)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (!graph.auth.isSignedIn) return
        val started = SystemClock.elapsedRealtime()
        val why = message.data["why"]
        // How long Google's push service took to deliver it, for checking speed (2 Dec 2026).
        val delivery = if (message.sentTime > 0L) System.currentTimeMillis() - message.sentTime else -1L
        Log.i(TAG, "push $why: delivered after $delivery ms, priority ${message.priority}/${message.originalPriority}")
        when (why) {
            "wake" -> AfterCall.runNow(this)
            else -> {
                // Fetch here and now, while the push keeps the phone awake (2 Dec 2026). A background
                // job could be held for minutes, or for hours when Android thinks the app is rarely
                // used. The job is only the fallback, for when this doesn't finish in time.
                val fresh = runBlocking {
                    withTimeoutOrNull(REFRESH_MS) { runCatching { graph.model.refresh() }.isSuccess }
                } == true
                if (!fresh) RefreshWorker.enqueue(this)
                Log.i(TAG, "push $why: refreshed in ${SystemClock.elapsedRealtime() - started} ms${if (fresh) "" else " (left to a job)"}")
            }
        }
        // With the rest of the awake time, send this phone's own new contacts and calls too.
        val left = AWAKE_MS - (SystemClock.elapsedRealtime() - started)
        if (left > 1_500L) runBlocking { withTimeoutOrNull(left) { QuickSync.sendChanges(this@MessagingService) } }
    }

    private companion object {
        /** Android gives a push about 10 s; most of it for fetching the cards. */
        const val REFRESH_MS = 7_000L
        const val AWAKE_MS = 9_500L
        const val TAG = "FoundWithPush"
    }
}

/** Fetches profile and cards in the background (and sends a new push token if there is one). */
class RefreshWorker(context: android.content.Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        if (!graph.auth.isSignedIn) return Result.success()
        graph.model.refresh()
        return Result.success()
    }

    companion object {
        fun enqueue(context: android.content.Context) {
            val request = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("found-with-refresh", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
