package app.foundwith

import android.content.Context
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import kotlinx.coroutines.runBlocking
import app.foundwith.ui.cardFor
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Today's seven features, played out on an emulator (Y, 30 Nov 2026: "Check all 7 features").
 * .github/scripts/features.sh runs one test at a time, in between signing in with PhoneJourneyTest
 * and making real changes on the live server with another test account (Bala, +91 90000 00003,
 * .github/scripts/features.py). The two take turns through files: `feat-<step>.ready` from here,
 * `feat-<step>.done` (with a number, ms since 1970, where one is needed) from the script.
 *
 * Numbers: +91 90000 00067 is a saved contact nobody has at first; +91 90000 00066 is only in the
 * call log; +91 90000 00075 is saved and Bala has it (only this test uses it). Each check is logged as "check <name>: ok|FAIL".
 */
@RunWith(AndroidJUnit4::class)
class FeaturesTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph get() = context.applicationContext.graph
    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val contact67 = "+919000000067"

    companion object {
        /**
         * Only with its driver script: on Test Lab's own runs every step would wait for it and fail
         * (2 Dec 2026). Checked before the class, so the app isn't even opened (Android 8 and 9
         * couldn't close it again after a skip).
         */
        @JvmStatic
        @BeforeClass
        fun onlyWithTheDriver() {
            assumeTrue("run by .github/scripts/features.sh",
                InstrumentationRegistry.getArguments().getString("fwFeatures") == "1")
        }
    }
    private val callLog66 = "+919000000066"
    private val bala = "+919000000003"

    /** 4: before allowing, only the Allow card; no "no one has your number". */
    @Test
    fun f4a_beforeAllow() {
        assertTrue("Home didn't open", onHome(60_000))
        waitFor("Allow contacts", 30_000)
        shot("f4a-before-allow")
        check("4 no 'no one has your number' before allowing", !exists("No one on WhoHas has your number"))
        check("4 no 'Your number' card before allowing", !exists("Your number"))
    }

    /** 4 and 6: after allowing, the bar says "Your number" with the level; Updates has a red total. */
    @Test
    fun f6_newAccountRedTotal() {
        assertTrue("Home didn't open", onHome(60_000))
        refreshUntil(60_000) { graph.model.state.value.cards != null }
        settle()
        shot("f6-home-after-allow")
        val total = graph.model.state.value.cards?.mine?.total ?: 0
        check("4 no 'no one has your number' line anywhere", !exists("No one on WhoHas has your number"))
        if (total == 0) {
            check("4 bar says 'Your number' at 0", exists("Your number"))
            check("4 'Not popular' shown at 0", exists("Not popular"))
        }
        val updates = badge("Updates")
        log("6 Updates red count on a new account: $updates")
        check("6 red total on Updates for a new account", (updates ?: 0) > 0)
        check("6 no red count on Contacts on first open", badge("Contacts") == null)
        tapTab("Updates")
        settle()
        shot("f6-updates-first-open")
        check("6 rows are under New on first open", exists("New"))
        tapTab("Call log")
        settle()
        shot("f6-after-leaving-updates")
        check("6 Updates count gone after opening it", badge("Updates") == null)
        check("6 Call log has no count after first open", badge("Call log") == null)
        check("6 Contacts has no count after first open", badge("Contacts") == null)
    }

    /** 1 and 2: a saved contact gets its first holder; a call-log number gets one too. */
    @Test
    fun f1_badgesClearAndNoCallLogFlood() {
        assertTrue("Home didn't open", onHome(60_000))
        tapTab("Call log")
        handOver("c")
        val seen = refreshUntil(150_000) { (graph.model.state.value.cardFor(contact67)?.total ?: 0) >= 1 }
        check("1 the contact's new holder reached the phone", seen)
        settle()
        shot("f1-contacts-count")
        val inContacts = badge("Contacts")
        log("1 Contacts red count after the change: $inContacts")
        check("1 Contacts shows a red count for the change", (inContacts ?: 0) >= 1)
        check("1 Updates shows a red count for the change", (badge("Updates") ?: 0) >= 1)
        tapTab("Contacts")
        settle()
        shot("f1-contacts-open")
        check("1 Contacts count gone while on Contacts", badge("Contacts") == null)
        tapTab("Call log")
        settle()
        shot("f1-back-on-call-log")
        check("1 Contacts count stays gone after leaving", badge("Contacts") == null)
        check("1 Updates count still there (not opened yet)", (badge("Updates") ?: 0) >= 1)

        // 2: the call-log number's holder isn't news.
        refreshUntil(60_000) { (graph.model.state.value.cardFor(callLog66)?.total ?: 0) >= 1 }
        val state = graph.model.state.value
        val ref66 = state.index.refByE164[callLog66]
        val ref67 = state.index.refByE164[contact67]
        log("2 refs: 66=$ref66 67=$ref67 changes=${state.changes.changes.values.map { "${state.index.byRef[it.ref]?.e164}:${it.before}->${it.now}" }}")
        check("2 the call-log number got its holder", (state.cardFor(callLog66)?.total ?: 0) >= 1)
        check("2 no '0 -> 1' change for the call-log-only number", ref66 == null || ref66 !in state.changes.changes.keys)
        check("2 the saved contact's first holder IS a change", ref67 != null && ref67 in state.changes.changes.keys)
        tapTab("Updates")
        settle()
        shot("f2-updates")
        tapTab("Call log")
    }

    /** 3: a contact who joined earlier shows when they joined, not when the phone noticed. */
    @Test
    fun f3_joinTime() {
        assertTrue("Home didn't open", onHome(60_000))
        // A look now, after Bala joined and before he is saved: his join is then from before the last look.
        Thread.sleep(150_000)
        runBlocking { graph.model.refresh() }
        val joinedAt = handOver("e")              // the script saved Bala in contacts; this is when he joined
        runBlocking { graph.model.reloadPhone(); graph.sync.fullSync() }
        val balaRef = { runBlocking { graph.store.index() }.refByE164[bala] }
        val seen = refreshUntil(45_000) { balaRef()?.let { it in graph.model.state.value.changes.joined.keys } == true }
        val at = balaRef()?.let { graph.model.state.value.changes.joined[it] }
        val now = System.currentTimeMillis()
        log("3 Bala joined at $joinedAt, phone shows $at, noticed at $now")
        settle()
        tapTab("Updates")
        settle()
        shot("f3-join-time")
        // Bala joined before this phone saved him: not "joined" news (Y, 1 Dec 2026). A join after the
        // phone's last look keeps its own time (unit test SearchAndChangesTest.oldJoinNoticedLateIsNotNews).
        check("3 someone who joined before you saved them isn't 'joined' news", !seen && at == null)
        tapTab("Call log")
    }

    /** 5: the account is deleted elsewhere: "You're signed out", then Sign in again. */
    @Test
    fun f5_signedOut() {
        assertTrue("Home didn't open", onHome(60_000))
        handOver("f")                            // the script deleted this account on the server
        runBlocking { graph.model.refresh() }
        val shown = try { compose.waitUntil(60_000) { exists("You're signed out") }; true } catch (e: ComposeTimeoutException) { false }
        shot("f5-signed-out")
        check("5 'You're signed out' shown after the account was deleted", shown)
        check("5 old data isn't shown as Live", !exists("Live ·"))
        if (shown) {
            tap("Sign in again")
            // The sign-in screen; Android's own phone number picker may open over it.
            val login = try {
                compose.waitUntil(30_000) { !graph.auth.isSignedIn || exists("Unknown number calling?") }; true
            } catch (e: ComposeTimeoutException) { false }
            shot("f5-after-sign-in-again")
            check("5 'Sign in again' leads to signing in", login)
        }
    }

    /** 6 again: the deleted account signed in again counts as new: red total once more. */
    @Test
    fun f6b_newAgainAfterDelete() {
        assertTrue("Home didn't open", onHome(60_000))
        refreshUntil(60_000) { graph.model.state.value.cards != null }
        settle()
        shot("f6b-home")
        val updates = badge("Updates")
        log("6 Updates red count after deleting and signing in again: $updates")
        check("6 red total again for the re-created account", (updates ?: 0) > 0)
        tapTab("Updates")
        settle()
        tapTab("Call log")
    }

    /** 7: sign out from Settings (the script then signs in again as the same account). */
    @Test
    fun f7a_signOut() {
        assertTrue("Home didn't open", onHome(60_000))
        compose.onAllNodes(hasContentDescription("Settings")).onFirst().performClick()
        compose.waitForIdle()
        // Sign out is in Settings > Your data, at the bottom: scroll to it first.
        tap("Your data")
        runCatching {
            compose.onNode(androidx.compose.ui.test.hasScrollAction())
                .performScrollToNode(hasText("Sign out"))
        }
        tap("Sign out")
        compose.waitForIdle()
        // The dialog's own Sign out button: the last one on screen.
        val buttons = compose.onAllNodes(hasText("Sign out") and hasClickAction()).fetchSemanticsNodes()
        compose.onAllNodes(hasText("Sign out") and hasClickAction())[buttons.size - 1].performSemanticsAction(SemanticsActions.OnClick)
        // Android's number picker can cover the sign-in screen, so ask the app itself (1 Dec 2026).
        val out = try { compose.waitUntil(30_000) { !graph.auth.isSignedIn || exists("Unknown number calling?") }; true } catch (e: ComposeTimeoutException) { false }
        shot("f7-signed-out")
        check("7 signed out from Settings", out)
    }

    /** 7: signing in again to an existing account: no red total; nothing old counts as new. */
    @Test
    fun f7b_returningNoRedTotal() {
        assertTrue("Home didn't open", onHome(60_000))
        refreshUntil(60_000) { graph.model.state.value.cards != null && graph.store.accountKind != null }
        runBlocking { graph.model.refresh() }
        settle()
        shot("f7-returning-home")
        val updates = badge("Updates")
        log("7 Updates red count after signing in again: $updates")
        check("7 no red total for a returning account", updates == null)
        check("7 no red count on Call log", badge("Call log") == null)
        check("7 no red count on Contacts", badge("Contacts") == null)
        tapTab("Updates")
        settle()
        shot("f7-returning-updates")
        check("7 nothing under New for a returning account", !exists("New"))
        tapTab("Call log")
    }

    // ------------------------------------------------------------------ helpers

    private fun check(name: String, ok: Boolean) {
        val line = "check $name: ${if (ok) "ok" else "FAIL"}"
        log(line)
        // Outside the app's own files: signing out clears those.
        File(context.getExternalFilesDir(null), "features.txt").appendText(line + "\n")
    }

    private fun log(line: String) = Log.i("FoundWithFeatures", line)

    /** The red count on a tab, from its "N new" description; null when there is none. */
    private fun badge(tab: String): Int? {
        val withNew = SemanticsMatcher("says new") { node ->
            node.config.getOrNull(SemanticsProperties.StateDescription)?.endsWith(" new") == true
        }
        val nodes = runCatching { compose.onAllNodes(hasText(tab) and withNew).fetchSemanticsNodes() }.getOrDefault(emptyList())
        val words = nodes.firstOrNull()?.config?.getOrNull(SemanticsProperties.StateDescription) ?: return null
        return words.removeSuffix(" new").trim().toIntOrNull() ?: 0
    }

    private fun tapTab(tab: String) {
        val node = compose.onAllNodes(hasText(tab) and hasClickAction())
        if (node.fetchSemanticsNodes().isNotEmpty()) node.onFirst().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun settle() {
        compose.waitForIdle()
        device.waitForIdle(1_500)
        Thread.sleep(1_000)
    }

    private fun refreshUntil(ms: Long, check: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (runCatching(check).getOrDefault(false)) return true
            runCatching { runBlocking { graph.model.refresh() } }
            Thread.sleep(3_000)
        }
        return runCatching(check).getOrDefault(false)
    }

    /** Asks the script to do its part; returns the number it wrote (0 when none). */
    private fun handOver(step: String): Long {
        val done = File(context.filesDir, "feat-$step.done")
        done.delete()
        File(context.filesDir, "feat-$step.ready").writeText("1")
        val end = System.currentTimeMillis() + 300_000
        while (System.currentTimeMillis() < end && !(done.exists() && done.readText().isNotBlank())) Thread.sleep(500)
        assertTrue("the script didn't do step $step", done.exists())
        return done.readText().trim().toLongOrNull() ?: 0L
    }

    private fun onHome(timeoutMs: Long): Boolean = try {
        compose.waitUntil(timeoutMs) {
            has(hasContentDescription("Settings")) || exists("Get started") || exists("Your mobile number") || exists("You're signed out")
        }
        has(hasContentDescription("Settings")) || exists("You're signed out")
    } catch (e: ComposeTimeoutException) {
        false
    }

    private fun has(matcher: SemanticsMatcher): Boolean =
        runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)

    private fun exists(text: String): Boolean = runCatching {
        compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }.getOrDefault(false)

    private fun waitFor(text: String, timeoutMs: Long = 15_000) {
        try {
            compose.waitUntil(timeoutMs) { exists(text) }
        } catch (e: ComposeTimeoutException) {
            shot("failed-waiting-${text.take(12).replace(' ', '-')}")
            throw AssertionError("'$text' didn't appear in ${timeoutMs / 1000}s", e)
        }
    }

    private fun tap(text: String) {
        waitFor(text)
        val clickable = compose.onAllNodes(hasText(text) and hasClickAction())
        if (clickable.fetchSemanticsNodes().isNotEmpty()) clickable.onFirst().performSemanticsAction(SemanticsActions.OnClick)
        else compose.onAllNodes(hasText(text, substring = true)).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        runCatching {
            val dir = File(context.getExternalFilesDir(null), "screens")
            dir.mkdirs()
            device.takeScreenshot(File(dir, "$name.png"))
        }
    }
}
