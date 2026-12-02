package app.foundwith.work

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.util.Log
import app.foundwith.BuildConfig
import app.foundwith.data.SyncOutcome
import app.foundwith.graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Sends this phone's new contacts and calls to the server straight away, without waiting for a
 * background job (Y, 2 Dec 2026: "receiving updates very late, it should be super fast"). Android
 * can hold background jobs for minutes, and for hours when it thinks an app is rarely used, so
 * this also runs:
 *  - while WhoHas is running, a moment after the contacts or call log change ([PhoneWatcher]);
 *  - when a push arrives (the push keeps the phone awake for a few seconds);
 *  - when WhoHas opens.
 * The background jobs in [Scheduling] stay, for when WhoHas isn't running.
 */
object QuickSync {
    /** Returns true when something was sent. */
    suspend fun sendChanges(context: Context): Boolean {
        val graph = context.graph
        if (!graph.auth.isSignedIn || !graph.store.syncEnabledHint) return false
        if (!graph.book.hasContactsPermission() && !graph.book.hasCallLogPermission()) return false
        // The first upload is the Allow step's job; this only sends what changed after it.
        if (graph.store.snapshot() == null) return false
        return try {
            val outcome = graph.sync.syncChanges()
            Log.i(TAG, "quick sync: ${outcome.kind} ${outcome.stats}")
            outcome.kind != SyncOutcome.Kind.NOTHING_CHANGED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "quick sync failed", e)
            false
        }
    }

    internal const val TAG = "FoundWithQuickSync"
}

/**
 * While WhoHas's process is running, a contact saved or a call made reaches the server about two
 * seconds later, and the cards are fetched again (2 Dec 2026). No extra permission: the contacts
 * and call log permissions cover watching them.
 */
object PhoneWatcher {
    /** Lets a burst of edits settle (saving one contact writes several rows). */
    private const val SETTLE_MS = 2_000L

    @Volatile private var contacts: ContentObserver? = null
    @Volatile private var calls: ContentObserver? = null

    fun start(context: Context) {
        val app = context.applicationContext
        val graph = app.graph
        if (!graph.auth.isSignedIn || !graph.store.syncEnabledHint) return
        val handler = Handler(Looper.getMainLooper())
        val send = Runnable {
            graph.scope.launch {
                runCatching {
                    if (QuickSync.sendChanges(app)) {
                        graph.model.reloadPhone()
                        graph.model.refresh()
                    }
                }.onFailure { Log.w(QuickSync.TAG, "watcher sync failed", it) }
            }
        }
        fun observer() = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(send)
                handler.postDelayed(send, SETTLE_MS)
            }
        }
        synchronized(this) {
            if (contacts == null && graph.book.hasContactsPermission()) {
                val o = observer()
                if (runCatching { app.contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, o) }.isSuccess) contacts = o
            }
            if (calls == null && BuildConfig.CALL_LOG && graph.book.hasCallLogPermission()) {
                val o = observer()
                if (runCatching { app.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, o) }.isSuccess) calls = o
            }
        }
    }

    fun stop(context: Context) {
        val resolver = context.applicationContext.contentResolver
        synchronized(this) {
            listOfNotNull(contacts, calls).forEach { runCatching { resolver.unregisterContentObserver(it) } }
            contacts = null
            calls = null
        }
    }
}
