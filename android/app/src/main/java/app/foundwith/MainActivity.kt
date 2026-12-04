package app.foundwith

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.os.SystemClock
import android.util.Log
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import app.foundwith.call.AfterCall
import app.foundwith.call.Notifier
import app.foundwith.ui.AppRoot
import app.foundwith.ui.FoundWithTheme
import app.foundwith.ui.UPDATES
import app.foundwith.work.QuickSync
import app.foundwith.work.Scheduling
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A number to open, from a tapped notification. */
    private val openNumber = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The opening screen stays until the saved counts, contacts and call log are read, so Home
        // opens as it is, never as a first-time screen for a moment. At most 3 seconds.
        val opened = SystemClock.uptimeMillis()
        installSplashScreen().setKeepOnScreenCondition {
            graph.auth.isSignedIn && !graph.model.state.value.loaded && SystemClock.uptimeMillis() - opened < MAX_OPENING_MS
        }
        // Dark icons on the light theme, light icons when the phone is in dark mode.
        enableEdgeToEdge(SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        handle(intent)
        lifecycleScope.launch { graph.model.load() }
        setContent {
            FoundWithTheme {
                AppRoot(graph, openNumber)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == Notifier.ACTION_OPEN_NUMBER || intent?.action == Notifier.ACTION_OPEN_UPDATES) {
            // For checking a notification's tap (3 Dec 2026); the key itself is never logged.
            Log.i("FoundWithOpen", "open ${intent.action?.substringAfterLast('.')}: key ${
                if (intent.getStringExtra(Notifier.EXTRA_KEY) == graph.store.openKey) "ok" else "wrong"}")
        }
        when (intent?.action) {
            // Only WhoHas's own notifications carry the key (this activity is exported as the launcher).
            Notifier.ACTION_OPEN_NUMBER -> if (intent.getStringExtra(Notifier.EXTRA_KEY) == graph.store.openKey) {
                openNumber.value = intent.getStringExtra(Notifier.EXTRA_NUMBER)
            }
            Notifier.ACTION_OPEN_UPDATES -> openNumber.value = UPDATES
        }
    }

    override fun onStart() {
        super.onStart()
        graph.inFront = true
        // Opened: the notes after calls go (the calls are in the Call log), so no leftover note keeps
        // the dot on the app icon; Xiaomi counts every notification (Y, 4 Dec 2026).
        graph.notifier.cancelCallNotes()
    }

    override fun onResume() {
        super.onResume()
        if (!graph.auth.isSignedIn) return
        // Repairs background work if Android or an update cleared it. Cheap and idempotent.
        if (graph.store.syncEnabledHint) Scheduling.scheduleAll(this)
        // Contacts and call log both turned off since last time: clear them from the server now.
        if (graph.store.syncEnabledHint && !graph.book.hasContactsPermission() && !graph.book.hasCallLogPermission()) {
            Scheduling.syncNow(this)
        }
        // Catch up on calls the phone didn't let WhoHas check, and on anything new.
        AfterCall.runNow(this)
        lifecycleScope.launch {
            graph.model.reloadPhone()
            graph.model.refresh()
            // Then send any contact saved or call made while WhoHas was closed (2 Dec 2026), and show
            // what that brought.
            if (QuickSync.sendChanges(this@MainActivity)) graph.model.refresh()
        }
    }

    override fun onStop() {
        super.onStop()
        graph.inFront = false
        if (graph.auth.isSignedIn) graph.model.leftApp()
    }
}

/** The opening screen never waits longer than this for the saved data. */
private const val MAX_OPENING_MS = 3_000L
