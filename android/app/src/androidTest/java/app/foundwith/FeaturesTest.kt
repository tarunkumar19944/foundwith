package app.foundwith

import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import kotlinx.coroutines.runBlocking
import app.foundwith.core.Messages
import app.foundwith.core.ReportReason
import app.foundwith.core.ReportText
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
            MainThreadWatch.install()                     // FoundWithSlow: what keeps the screen from updating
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

        // 2: the call-log number's first holder is news too (Y, 2 Jan 2027: a notification for every change, the
        // call log included). Until then it wasn't, as numbers coming back into the call log looked like news.
        refreshUntil(60_000) { (graph.model.state.value.cardFor(callLog66)?.total ?: 0) >= 1 }
        val state = graph.model.state.value
        val ref66 = state.index.refByE164[callLog66]
        val ref67 = state.index.refByE164[contact67]
        log("2 refs: 66=$ref66 67=$ref67 changes=${state.changes.changes.values.map { "${state.index.byRef[it.ref]?.e164}:${it.before}->${it.now}" }}")
        check("2 the call-log number got its holder", (state.cardFor(callLog66)?.total ?: 0) >= 1)
        check("2 the call-log number's first holder IS a change", ref66 != null && ref66 in state.changes.changes.keys)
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

    // ------------------------------------------------------------------ everything else (3 Dec 2026)
    // Y: "Are you sure all our features are working? Check everything from start to end." These
    // cover what had no test on a device: a number's card, press and hold, block, name, invite and
    // share, notification settings, Help, Your data, a notification opening its card, offline,
    // searches, repeat calls, and deleting the account in the app.

    /** A contact's card: the count, who you know, What does this mean?, copying the number. */
    @Test
    fun g1_contactCard() {
        assertTrue("Home didn't open", onHome(60_000))
        refreshUntil(60_000) { (graph.model.state.value.cardFor(contact67)?.total ?: 0) >= 1 }
        tapTab("Contacts")
        tap("FWBadge67")
        waitFor("person has this number", 20_000)
        shot("g1-contact-card")
        check("g1 card says 1 person has this number", existsExact("1 person has this number"))
        check("g1 card names BalaTest, whom you know", exists("BalaTest"))
        check("g1 card shows Your calls section or level", exists("Not popular") || exists("Your calls"))
        tap("What does this mean?")
        val sheet = try { compose.waitUntil(10_000) { exists("1 person has this number.") && exists("You know 1 of them.") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g1-what-does-this-mean")
        check("g1 What does this mean? opens its sheet", sheet)
        if (exists("OK")) tap("OK")
        compose.onAllNodes(hasContentDescription("Copy number")).onFirst().performClick()
        compose.waitForIdle()
        var copied: String? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            copied = cm?.primaryClip?.getItemAt(0)?.text?.toString()
        }
        log("g1 copied: $copied")
        check("g1 copy puts the plain 10 digits on the clipboard", copied == "9000000067")
        // The Circle (2 Jan 2027): on a contact's page a tap on a face opens that person's page, and Back returns.
        tap("BalaTest")
        val theirs = try { compose.waitUntil(10_000) { exists("90000 00003") && !exists("90000 00067") }; true } catch (e: ComposeTimeoutException) { false }
        settle()
        shot("g1-a-face-opens-their-page")
        check("g1 a tap on a face opens that person's page", theirs)
        device.pressBack()
        val again = try { compose.waitUntil(10_000) { exists("90000 00067") && !exists("90000 00003") }; true } catch (e: ComposeTimeoutException) { false }
        settle()
        check("g1 Back from there returns to the contact", again)
        device.pressBack()
        compose.waitForIdle()
    }

    /** Call log: repeat calls are one row; press and hold; a caller's card with your calls and Ask. */
    @Test
    fun g2_callLogAndPressAndHold() {
        assertTrue("Home didn't open", onHome(60_000))
        tapTab("Call log")
        settle()
        shot("g2-call-log")
        val rows64 = runCatching { compose.onAllNodes(hasText("+91 90000 00064"), useUnmergedTree = true).fetchSemanticsNodes().size }.getOrDefault(-1)
        log("g2 rows for the repeat caller: $rows64")
        check("g2 three missed calls in a row from one number are one row", rows64 == 1)
        compose.onAllNodes(hasText("+91 90000 00066")).onFirst().performTouchInput { longClick() }
        compose.waitForIdle()
        val menu = try { compose.waitUntil(10_000) { exists("Open card") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g2-press-and-hold")
        check("g2 press and hold shows Copy number, Truecaller, Call back, Open card",
            menu && exists("Copy number") && exists("Search in Truecaller") && exists("Call back"))
        if (menu) tap("Open card")
        val card = try { compose.waitUntil(20_000) { exists("Your calls with this number") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g2-caller-card")
        check("g2 Open card shows the caller's card with your calls", card)
        check("g2 the caller's card names BalaTest", exists("BalaTest"))
        check("g2 the caller's card asks the person you know", exists("Ask BalaTest"))
        check("g2 the caller's card has Call back, as they called last", existsExact("Call back"))
        settle()
        shot("g2-caller-card-settled")
        tap("You know 1 of them")
        val list = try { compose.waitUntil(10_000) { existsExact("Ask") && exists("In your contacts") }; true } catch (e: ComposeTimeoutException) { false }
        settle()
        shot("g2-people-list")
        check("g2 You know 1 of them opens the list of people, with Ask", list)
        device.pressBack()
        runCatching { compose.waitUntil(5_000) { !existsExact("Ask") } }
        device.pressBack()
        compose.waitForIdle()
        // The repeat caller's card lists all three calls.
        compose.onAllNodes(hasText("+91 90000 00064")).onFirst().performClick()
        compose.waitForIdle()
        val calls = try { compose.waitUntil(20_000) { exists("Your calls with this number") }; true } catch (e: ComposeTimeoutException) { false }
        val opened = System.currentTimeMillis()
        val answered = try { compose.waitUntil(15_000) { !exists("Checking…") }; true } catch (e: ComposeTimeoutException) { false }
        log("g2 the card's lookup took ${System.currentTimeMillis() - opened} ms")
        check("g2 a card for a number with no card yet finishes Checking… within 15 s", answered)
        check("g2 a number nobody has says so", exists("No one on WhoHas has this number"))
        settle()
        shot("g2-repeat-caller-card")
        val missed = runCatching { compose.onAllNodes(hasText("Missed call", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size }.getOrDefault(0)
        log("g2 missed-call lines on the repeat caller's card: $missed")
        check("g2 the repeat caller's card lists all three calls", calls && (missed >= 3 || exists("See all 3")))
        device.pressBack()
        compose.waitForIdle()
    }

    /** Block a contact on WhoHas from their card; they leave other cards; unblock. */
    @Test
    fun g3_blockAndUnblock() {
        assertTrue("Home didn't open", onHome(60_000))
        tapTab("Contacts")
        tap("BalaTest")
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription("More")).onFirst().performClick()
        compose.waitForIdle()
        tap("Block BalaTest")
        val dialog = try { compose.waitUntil(10_000) { exists("Block BalaTest?") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g3-block-dialog")
        check("g3 Block asks first", dialog)
        compose.onAllNodes(hasText("Block") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        val blocked = try { compose.waitUntil(20_000) { exists("Unblock") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g3-blocked")
        check("g3 the card says Blocked, with Unblock", blocked && exists("Blocked"))
        device.pressBack()
        compose.waitForIdle()
        refreshUntil(30_000) { graph.model.state.value.cardFor(contact67)?.known?.isEmpty() != false }
        tap("FWBadge67")
        runCatching { compose.waitUntil(15_000) { !exists("Checking…") } }
        settle()
        shot("g3-other-card-while-blocked")
        check("g3 a blocked person isn't named on other cards", !exists("BalaTest") || !exists("You know"))
        device.pressBack()
        compose.waitForIdle()
        tap("BalaTest")
        compose.waitForIdle()
        if (exists("Unblock")) tap("Unblock")
        val back = try { compose.waitUntil(20_000) { !exists("Unblock") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g3-unblocked")
        check("g3 Unblock brings them back", back)
        device.pressBack()
        compose.waitForIdle()
    }

    /** Report a person on WhoHas from their number's page (Y, 23 Dec 2026): beside Block, one question, and the server has it. */
    @Test
    fun j2_reportAPerson() {
        assertTrue("Home didn't open", onHome(60_000))
        refreshUntil(60_000) { graph.model.state.value.cardFor(bala)?.ownerId != null }
        tapTab("Contacts")
        tap("BalaTest")
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription("More")).onFirst().performClick()
        compose.waitForIdle()
        shot("j2-menu")
        check("j2 the menu has Report beside Block", exists("Report BalaTest") && exists("Block BalaTest"))
        tap("Report BalaTest")
        val asks = try { compose.waitUntil(10_000) { exists(ReportText.title("BalaTest")) }; true } catch (e: ComposeTimeoutException) { false }
        check("j2 it asks why, with every reason", asks && ReportReason.values().all { exists(it.label) })
        compose.onAllNodes(hasText(ReportReason.IMPERSONATION.label)).onFirst().performClick()
        compose.waitForIdle()
        shot("j2-dialog")
        compose.onAllNodes(hasText("Report") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        Thread.sleep(1_500)
        shot("j2-reported")
        val end = System.currentTimeMillis() + 20_000
        var kept = false
        while (!kept && System.currentTimeMillis() < end) {
            kept = runCatching { "impersonation" in runBlocking { graph.api.export() } }.getOrDefault(false)
            if (!kept) Thread.sleep(1_000)
        }
        check("j2 the server has the report, with the reason", kept)
        check("j2 the page is back, without an error", !exists(ReportText.title("BalaTest")) && exists("BalaTest") && !exists("went wrong"))
        device.pressBack()
        compose.waitForIdle()
    }

    /** Settings: your name, Invite friends and Share in group, notifications, the phone fix page, Help. */
    @Test
    fun g4_settingsPages() {
        assertTrue("Home didn't open", onHome(60_000))
        openSettings()
        shot("g4-settings")
        check("g4 Settings lists Contacts, Call log, Notifications, Your name, Invite friends, Your data, Help",
            listOf("Contacts", "Call log", "Notifications", "Your name", "Invite friends", "Your data", "Help").all { exists(it) })

        // Your name is checked with real taps in RealTapsTest.r1 (3 Dec 2026).

        tap("Notifications")
        settle()
        shot("g4-notifications")
        check("g4 the notification switches are there",
            listOf("Changes to your numbers", "Friends who join", "Your level").all { exists(it) })
        val before = graph.store.notifyLevel
        // Only the switch takes the tap; "Your level" is the last one on the page.
        val switches = compose.onAllNodes(androidx.compose.ui.test.isToggleable())
        val last = switches.fetchSemanticsNodes().size - 1
        if (last >= 0) switches[last].performClick()
        compose.waitForIdle()
        val flipped = graph.store.notifyLevel != before
        if (last >= 0) switches[last].performClick()
        compose.waitForIdle()
        check("g4 a notification switch turns off and on", flipped && graph.store.notifyLevel == before)
        if (exists("Not getting notifications after calls?")) {
            tap("Not getting notifications after calls?")
            val fix = try { compose.waitUntil(10_000) { exists("Let WhoHas check your calls") }; true } catch (e: ComposeTimeoutException) { false }
            shot("g4-phone-fix")
            check("g4 the phone settings fix page opens", fix)
            goBack()
        }
        goBack()

        tap("Help")
        settle()
        shot("g4-help")
        // The test build has the release's website address (3 Dec 2026), so these rows show as they do for people.
        check("g4 Help has How WhoHas works, Delete without the app, Privacy policy, Terms of use, Grievance officer",
            listOf("How WhoHas works", "Delete my account without the app", "Privacy policy", "Terms of use", "Grievance officer").all { exists(it) })
        tap("How WhoHas works")
        val how = try { compose.waitUntil(10_000) { exists("never message or call") || exists("You allow contacts") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g4-how-it-works")
        check("g4 How WhoHas works opens", how)
        goBack()
        goBack()

        tap("Invite friends")
        settle()
        shot("g4-invite")
        check("g4 Invite friends opens with Share in group", exists("Share in group"))
        val app = device.currentPackageName
        compose.onAllNodes(hasText("Share in group") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        Thread.sleep(3_000)
        val sheet = device.currentPackageName
        shot("g4-share-sheet")
        log("g4 share opened: $app -> $sheet")
        check("g4 Share in group opens Android's share sheet", sheet != null && sheet != app)
        device.pressBack(); Thread.sleep(1_000)
        device.pressBack(); compose.waitForIdle()
        device.pressBack(); compose.waitForIdle()
    }

    /** What WhoHas opens in other apps, caught on its way: nothing else opens. */
    private class Outgoing : android.app.Instrumentation.ActivityMonitor() {
        private val caught = java.util.concurrent.LinkedBlockingQueue<Intent>()
        override fun onStartActivity(intent: Intent): android.app.Instrumentation.ActivityResult {
            caught.add(Intent(intent))
            return android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_OK, null)
        }
        fun next(): Intent? = caught.poll(20, java.util.concurrent.TimeUnit.SECONDS)
    }

    /** A photo on its way to one person: who it is for, its text, and the picture (kept with the screens). */
    private fun checkPhoto(step: String, sent: Intent?, person: String, text: String, since: Long, height: Int) {
        log("$step after ${System.currentTimeMillis() - since} ms: ${sent?.action} ${sent?.`package`} ${sent?.getStringExtra("jid")} " +
            "\"${sent?.getStringExtra(Intent.EXTRA_TEXT)?.replace("\n", " / ")}\"")
        check("$step opens WhatsApp for that person", sent != null && sent.action == Intent.ACTION_SEND && sent.`package` == "com.whatsapp" &&
            sent.getStringExtra("jid") == person.trimStart('+') + "@s.whatsapp.net")
        check("$step has the right text", sent?.getStringExtra(Intent.EXTRA_TEXT) == text)
        val uri = sent?.clipData?.getItemAt(0)?.uri
        val picture = uri?.let { u -> runCatching { context.contentResolver.openInputStream(u)?.use { it.readBytes() } }.getOrNull() }
        if (picture != null) File(context.getExternalFilesDir(null), "screens").apply { mkdirs() }.resolve("$step-photo.png").writeBytes(picture)
        val shown = picture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
        check("$step has its photo (${shown?.width} x ${shown?.height}, ${(picture?.size ?: 0) / 1024} KB)",
            shown != null && shown.width == 1080 && shown.height == height)
    }

    /**
     * Ask, Tell and Invite friends go to one person with a photo (Y, 23 Dec 2026). WhatsApp isn't on an
     * emulator: what would open there is caught, and its photo kept. Bala is someone the phone knows,
     * and has 66 (a caller) and 67 (a contact not on WhoHas) in his contacts.
     */
    @Test
    fun j1_photosForOnePerson() {
        assertTrue("Home didn't open", onHome(60_000))
        refreshUntil(90_000) {
            val state = graph.model.state.value
            (state.cardFor(contact67)?.total ?: 0) >= 1 && state.cardFor(callLog66)?.known.orEmpty().isNotEmpty()
        }
        val state = graph.model.state.value
        val link = state.cards?.circle?.invite?.link.orEmpty()
        val asked = state.cardFor(callLog66)?.known?.firstOrNull()
        log("j1 name=${state.profile?.name} link=$link asked=${asked?.name} saved=${asked?.saved} total=${state.cardFor(callLog66)?.total}")
        check("j1 the server says Bala has the caller's number saved", asked?.saved == true)
        val outgoing = Outgoing()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.addMonitor(outgoing)
        try {
            tapTab("Call log")
            settle()
            compose.onAllNodes(hasText("+91 90000 00066")).onFirst().performClick()
            waitFor("Ask", 20_000)
            settle()
            var at = System.currentTimeMillis()
            tap("Ask")
            checkPhoto("j1-ask", outgoing.next(), bala, Messages.ask(callLog66), at, height = 1080)
            goBack()

            tapTab("Contacts")
            tap("FWBadge67")
            waitFor("Tell FWBadge67 on WhatsApp", 20_000)
            settle()
            shot("j1-contact-card")
            at = System.currentTimeMillis()
            tap("Tell FWBadge67 on WhatsApp")
            checkPhoto("j1-tell", outgoing.next(), contact67, Messages.join(1, link), at, height = 1350)
            check("j1 the button then says Told", exists("Told"))
            goBack()

            openSettings()
            tap("Invite friends")
            settle()
            shot("j1-invite")
            // The first one with Tell, whoever it is: a photo with their count, or the WhoHas picture at 0.
            at = System.currentTimeMillis()
            compose.onAllNodes(hasText("Tell") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            val sent = outgoing.next()
            val person = "+" + sent?.getStringExtra("jid").orEmpty().substringBefore('@')
            val others = graph.model.state.value.cardFor(person)?.total ?: 0
            check("j1 Invite friends tells one of the phone's contacts", person in graph.model.state.value.contactsByE164)
            checkPhoto("j1-invite", sent, person, if (others > 0) Messages.join(others, link) else Messages.invite(0, link), at,
                height = if (others > 0) 1350 else 1698)
            goBack()
            goBack()
        } finally {
            instrumentation.removeMonitor(outgoing)
        }
        // For real, on this phone without WhatsApp: a text message, as before.
        tapTab("Call log")
        settle()
        compose.onAllNodes(hasText("+91 90000 00066")).onFirst().performClick()
        waitFor("Ask", 20_000)
        settle()
        val app = device.currentPackageName
        tap("Ask")
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end && device.currentPackageName == app) Thread.sleep(500)
        log("j1 without WhatsApp: $app -> ${device.currentPackageName}")
        Thread.sleep(2_000)
        shot("j1-without-whatsapp")
        check("j1 without WhatsApp, Ask opens a text message", device.currentPackageName != app)
        device.pressBack(); Thread.sleep(1_000)
        device.pressBack(); compose.waitForIdle()
    }

    /** Your data: what's stored, Download my data, Blocked people. */
    @Test
    fun g5_yourData() {
        assertTrue("Home didn't open", onHome(60_000))
        openSettings()
        tap("Your data")
        val counted = try { compose.waitUntil(15_000) { !existsExact("…") }; true } catch (e: ComposeTimeoutException) { false }
        settle()
        shot("g5-your-data")
        check("g5 Your data shows the contact and call log counts", counted)
        check("g5 Your data lists number, contacts, call log numbers, blocked, download, sign out, delete",
            listOf("Your number", "Contacts", "Call log numbers", "Blocked people", "Download my data", "Sign out", "Delete my account").all { exists(it) })
        tap("Blocked people")
        settle()
        check("g5 Blocked people opens (nobody blocked now)", exists("You haven't blocked anyone."))
        device.pressBack(); compose.waitForIdle()
        val app = device.currentPackageName
        tap("Download my data")
        val end = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < end && device.currentPackageName == app) Thread.sleep(500)
        shot("g5-download")
        check("g5 Download my data hands a file to Android's share sheet", device.currentPackageName != app)
        device.pressBack(); Thread.sleep(1_000)
        device.pressBack(); compose.waitForIdle()
        device.pressBack(); compose.waitForIdle()
    }

    /** Searching: a name, part of a number, a short code, another country's number, a full number. */
    @Test
    fun g6_search() {
        assertTrue("Home didn't open", onHome(60_000))
        val box = compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst()
        box.performClick()
        box.performTextReplacement("FWBadge")
        settle()
        shot("g6-search-name")
        check("g6 a name finds your contact", exists("Your contacts") && exists("FWBadge67"))
        box.performTextReplacement("98451")
        settle()
        // Five digits can be a short code (like 56161): it waits for the Search button.
        check("g6 part of a number never searches by itself", exists("Type the number") || existsExact("Search"))
        box.performTextReplacement("121")
        settle()
        shot("g6-search-short")
        check("g6 a short code waits for the Search button", exists("Search"))
        box.performTextReplacement("+971501234567")
        settle()
        check("g6 another country's number waits for the Search button", exists("Search"))
        box.performTextReplacement("9000000067")
        // A saved contact's number shows the contact, with who has it.
        val found = try { compose.waitUntil(20_000) { exists("1 person has it") || exists("person has this number") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g6-search-number")
        check("g6 a full number shows who has it", found)

        // Recent searches (7 Dec 2026): the search is kept, and Back from its card doesn't search again.
        fun searchedAt() = graph.searches.items.value.firstOrNull { it.result.number == "+919000000067" }?.at
        val at1 = searchedAt()
        check("g6 the search is kept", at1 != null)
        tap("FWBadge67"); settle()
        device.pressBack(); settle()
        Thread.sleep(2_000)
        check("g6 Back from the card doesn't search again", searchedAt() == at1)
        box.performTextReplacement("")
        box.performClick(); settle()
        shot("g6-recent-searches")
        check("g6 the empty search box shows recent searches", exists("Recent searches") && exists("Searched ·"))
        tap("FWBadge67"); settle()
        shot("g6-card-from-recent")
        // A saved contact's card is its live one (a number not on the phone shows Searched · Check again).
        check("g6 a recent search opens its card", exists("person has this number") || exists("people have this number"))
        device.pressBack(); settle()
        box.performTextReplacement("")
        device.pressBack(); compose.waitForIdle()
    }

    /**
     * Updates, newest first (Y, 1 Dec 2026): Bala saves FWOrder81, and once the phone has that,
     * FWOrder82. In Updates, 82's row is the top one and above 81's (3 Dec 2026).
     */
    @Test
    fun h1_updatesNewestFirst() {
        assertTrue("Home didn't open", onHome(60_000))
        handOver("q1")                               // Bala saved 81
        val got81 = refreshUntil(60_000) { (graph.model.state.value.cardFor("+919000000081")?.total ?: 0) >= 1 }
        handOver("q2")                               // then 82
        val got82 = refreshUntil(60_000) { (graph.model.state.value.cardFor("+919000000082")?.total ?: 0) >= 1 }
        check("h1 both changes reached the phone", got81 && got82)
        tapTab("Updates")
        settle()
        shot("h1-updates-newest-first")
        val tops = compose.onAllNodes(hasText("FWOrder8", substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes().associate { node ->
                (node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") ?: "") to node.boundsInRoot.top
            }
        val top81 = tops.entries.firstOrNull { it.key.contains("81") }?.value
        val top82 = tops.entries.firstOrNull { it.key.contains("82") }?.value
        log("h1 rows: 82 at $top82, 81 at $top81")
        check("h1 the newer change is above the older one", top81 != null && top82 != null && top82 < top81)
        // The list Updates draws: rows with a time run newest first, and 82 leads.
        val items = app.foundwith.ui.updateItems(graph.model.state.value)
        val times = items.mapNotNull { it.latest?.at }
        log("h1 first rows: ${items.take(4).map { it.e164.takeLast(2) + "@" + it.latest?.at }}")
        check("h1 the whole list runs newest first", times == times.sortedDescending())
        check("h1 the newest change is the first row", items.firstOrNull()?.e164 == "+919000000082")
        tapTab("Call log")
    }

    /**
     * A big address book (Y, 3 Dec 2026: "clicked the icon, it's giving empty page"): 2,000 contacts
     * and 1,500 calls, with UK numbers kept for TV and films (+44 7700 900000-999), written with the
     * phone's own shell permissions. h7b then opens WhoHas afresh.
     */
    @Test
    fun h7_bigAddressBook() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.adoptShellPermissionIdentity()
        try {
            val resolver = context.contentResolver
            val ops = ArrayList<android.content.ContentProviderOperation>()
            for (i in 0 until 2_000) {
                val number = "+4477009%05d".format(i % 1_000)
                val back = ops.size
                ops += android.content.ContentProviderOperation.newInsert(android.provider.ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(android.provider.ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(android.provider.ContactsContract.RawContacts.ACCOUNT_NAME, null).build()
                ops += android.content.ContentProviderOperation.newInsert(android.provider.ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(android.provider.ContactsContract.Data.RAW_CONTACT_ID, back)
                    .withValue(android.provider.ContactsContract.Data.MIMETYPE, android.provider.ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(android.provider.ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, "Big Book %04d".format(i)).build()
                ops += android.content.ContentProviderOperation.newInsert(android.provider.ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(android.provider.ContactsContract.Data.RAW_CONTACT_ID, back)
                    .withValue(android.provider.ContactsContract.Data.MIMETYPE, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER, number).build()
                if (ops.size >= 450) { resolver.applyBatch(android.provider.ContactsContract.AUTHORITY, ops); ops.clear() }
            }
            if (ops.isNotEmpty()) resolver.applyBatch(android.provider.ContactsContract.AUTHORITY, ops)
            val now = System.currentTimeMillis()
            val calls = (0 until 1_500).map { i ->
                android.content.ContentValues().apply {
                    put(android.provider.CallLog.Calls.NUMBER, "+4477009%05d".format((i * 7) % 1_000))
                    put(android.provider.CallLog.Calls.TYPE, if (i % 3 == 0) android.provider.CallLog.Calls.MISSED_TYPE else android.provider.CallLog.Calls.INCOMING_TYPE)
                    put(android.provider.CallLog.Calls.DATE, now - 2 * 60 * 60 * 1000L - i * 45 * 60 * 1000L)
                    put(android.provider.CallLog.Calls.DURATION, if (i % 3 == 0) 0 else 60)
                    put(android.provider.CallLog.Calls.NEW, 0)
                }
            }.toTypedArray()
            resolver.bulkInsert(android.provider.CallLog.Calls.CONTENT_URI, calls)
        } finally {
            automation.dropShellPermissionIdentity()
        }
        // WhoHas reads the latest 500 calls (DeviceBook.calls), so 500 is the most it ever shows.
        val book = kotlinx.coroutines.runBlocking { graph.book.contacts().size to graph.book.calls().size }
        log("h7 phone now has ${book.first} contacts, ${book.second} calls")
        check("h7 the big address book is in place (${book.first} contacts, ${book.second} calls)", book.first >= 2_000 && book.second >= 500)
    }

    /** WhoHas opened afresh on the big address book: never an empty page, and Home soon (3 Dec 2026). */
    @Test
    fun h7b_bigBookOpensWithoutEmptyPage() {
        val opened = android.os.SystemClock.elapsedRealtime()
        val frames = MainThreadWatch.watchFrames(compose.activity)
        // The opening screen stays at most 3 s; just after that the page must show something.
        Thread.sleep(3_500)
        val opening = exists("Opening WhoHas")
        val home = has(hasContentDescription("Settings"))
        shot("h7-opening-3-5s")
        log("h7 at 3.5 s: opening=$opening home=$home loaded=${graph.model.state.value.loaded}")
        check("h7 at 3.5 s the page shows Home or 'Opening WhoHas…', never empty", opening || home)
        val loaded = try { compose.waitUntil(20_000) { graph.model.state.value.loaded }; true } catch (e: ComposeTimeoutException) { false }
        val took = android.os.SystemClock.elapsedRealtime() - opened
        log("h7 loaded after $took ms")
        check("h7 Home opens within 10 s on 2,000 contacts and 1,500 calls (${took} ms)", loaded && took <= 10_000)
        assertTrue("Home didn't open", onHome(30_000))
        settle()
        shot("h7-home-big-book")
        MainThreadWatch.stopFrames(compose.activity, frames)
    }

    /**
     * The dot on the app icon (Y, 4 Dec 2026) says there's something new in Updates. Android shows it
     * while a notification from a channel with the dot on is in the panel (on Samsung and Xiaomi, the
     * number of them). Only updates make it; a swiped one takes its share away; opening Updates takes
     * them all away, and so does coming back to WhoHas with Updates showing. Call notes never make it.
     */
    @Test
    fun i1_iconDotFollowsUpdates() {
        assertTrue("Home didn't open", onHome(60_000))
        tapTab("Contacts")
        settle()
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        // Android bundles 3 or more under a summary of its own; launchers don't count a summary.
        fun dots() = manager.activeNotifications.count {
            (it.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) == 0 &&
                manager.getNotificationChannel(it.notification.channelId)?.canShowBadge() == true
        }
        fun panel() = manager.activeNotifications.joinToString { "${it.tag}/${it.notification.channelId}" }
        fun shown(title: String) = manager.activeNotifications.any {
            it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() == title
        }
        for (id in listOf(app.foundwith.call.Notifier.CHANGES, app.foundwith.call.Notifier.JOINED, app.foundwith.call.Notifier.LEVEL))
            check("1 '$id' makes the dot", manager.getNotificationChannel(id)?.canShowBadge() == true)
        for (id in listOf(app.foundwith.call.Notifier.CALLS_SOUND, app.foundwith.call.Notifier.CALLS_QUIET, app.foundwith.call.Notifier.LAST_CALL))
            check("1 '$id' (calls) makes no dot", manager.getNotificationChannel(id)?.canShowBadge() == false)
        check("1 the old call channels are gone", listOf("callers", "calls_other", "after_call").all { manager.getNotificationChannel(it) == null })

        // 2: two updates and a call note, as if they came while WhoHas was closed (three at most, so
        // Android doesn't bundle them yet and each can be swiped on its own).
        val notifier = graph.notifier
        manager.cancelAll()
        notifier.postChange("+919000000071", "FWDot Raju", "1 more person has this number · now 2")
        notifier.postChange("+919000000072", "FWDot Meena", "Now known to Bala")
        notifier.postCall(app.foundwith.core.AfterCallNote(app.foundwith.core.Alert.QUIET, "FWDot call note", "Known to Bala", "+919000000074"))
        Thread.sleep(1_500)
        log("2 in the panel: ${manager.activeNotifications.map { "${it.tag}/${it.notification.channelId}" }}")
        check("2 two updates make the dot (Samsung and Xiaomi show 2) [${panel()}]", dots() == 2)
        check("2 the call note is in the panel, without a dot", shown("FWDot call note"))

        // 3: swiped away in the panel: its share of the dot goes, the other stays.
        device.openNotification()
        val row = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("FWDot Meena")), 10_000)
        if (row != null) {
            val y = row.visibleCenter.y
            device.swipe(device.displayWidth / 8, y, device.displayWidth - 10, y, 25)
        }
        Thread.sleep(2_000)
        shot("i1-panel-after-swipe")
        device.pressBack()
        Thread.sleep(1_000)
        check("3 the swiped update is gone, one left for the dot [${panel()}]", row != null && !shown("FWDot Meena") && dots() == 1)

        // 4: one more update, then Updates is opened: no dot; the call note stays.
        notifier.postJoined("+919000000073", "FWDot Priya joined WhoHas", "Has your number")
        Thread.sleep(1_000)
        check("4 a join makes the dot too [${panel()}]", dots() == 2)
        tapTab("Updates")
        settle()
        check("4 Updates opened: no dot [${panel()}]", dots() == 0)
        check("4 the call note stays", shown("FWDot call note"))

        // 5: an update while away; back to WhoHas from its icon with Updates still showing: no dot.
        device.pressHome()
        Thread.sleep(2_000)
        notifier.postChange("+919000000071", "FWDot Raju", "1 more person has this number · now 3")
        Thread.sleep(1_000)
        check("5 an update while away makes the dot [${panel()}]", dots() == 1)
        context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(3_000)
        settle()
        shot("i1-back-on-updates")
        check("5 back with Updates showing: no dot [${panel()}]", dots() == 0)
        // Opening WhoHas takes the call notes away too: Xiaomi counts them on the icon (4 Dec 2026).
        check("5 opening WhoHas took the call note away [${panel()}]", !shown("FWDot call note"))
        manager.cancelAll()
        tapTab("Call log")
    }

    /**
     * The 15-minute catch-up is set (3 Dec 2026). WorkManager repeats work itself, so it isn't a
     * repeating job in Android's own list: ask WorkManager.
     */
    @Test
    fun h6_catchUpSet() {
        val infos = androidx.work.WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(app.foundwith.work.Scheduling.DAILY).get()
        val live = infos.firstOrNull { !it.state.isFinished }
        val every = live?.periodicityInfo?.repeatIntervalMillis
        log("h6 catch-up: ${infos.map { "${it.state} every ${it.periodicityInfo?.repeatIntervalMillis}" }}")
        check("h6 the 15-minute catch-up is set (every ${every?.div(60_000)} min)", every == 15 * 60_000L)
    }

    /** With WhoHas closed, a contact's count goes up: a notification, and tapping it opens the card. */
    // A notification tapped from the shade: RealTapsTest.r2 (3 Dec 2026). Under this class's Compose
    // test rule the app only draws when the test syncs, so the card never showed.

    /** No internet: Home says it shows what it had; search says it needs the internet. */
    @Test
    fun g8_offline() {
        assertTrue("Home didn't open", onHome(60_000))
        handOver("o")                            // the script turned Wi-Fi and data off
        runCatching { runBlocking { graph.model.refresh() } }
        val banner = try { compose.waitUntil(60_000) { exists("No internet") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g8-offline-home")
        check("g8 offline, Home says No internet and shows what it had", banner)
        val box = compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst()
        box.performClick()
        box.performTextReplacement("9000000062")
        val search = try { compose.waitUntil(30_000) { exists("Search needs the internet") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g8-offline-search")
        check("g8 offline, search says it needs the internet", search)
        box.performTextReplacement("")
        device.pressBack(); compose.waitForIdle()
        handOver("p")                            // back online
        val live = refreshUntil(60_000) { !graph.model.state.value.offline }
        settle()
        check("g8 back online, Home is live again", live && !exists("No internet ·"))
    }

    /**
     * The two screens the server can put in front of the app (3 Dec 2026): "Update WhoHas" for an
     * app too old for the server, and a suspended account. Each goes away by itself once the server
     * answers normally (the next refresh), so nobody is stuck on them.
     */
    @Test
    fun g10_updateAndSuspendedScreens() {
        assertTrue("Home didn't open", onHome(60_000))
        graph.store.gate = "update"
        runBlocking { graph.model.load() }
        val update = try { compose.waitUntil(10_000) { exists("Update WhoHas") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g10-update")
        check("g10 an app too old for the server says Update WhoHas, with Update",
            update && exists("Update from the Play Store") && has(hasText("Update") and hasClickAction()))
        runBlocking { graph.model.refresh() }
        check("g10 once the server answers normally, Home is back", onHome(30_000) && !exists("Update WhoHas"))

        graph.store.gate = "suspended"
        runBlocking { graph.model.load() }
        val suspended = try { compose.waitUntil(10_000) { exists("Your account is suspended") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g10-suspended")
        check("g10 a suspended account says so, with Sign out", suspended && exists("Sign out"))
        runBlocking { graph.model.refresh() }
        check("g10 and it goes away when the server answers normally", onHome(30_000) && !exists("Your account is suspended"))
    }

    /** Delete my account in the app: asks first, then "Your account is deleted". Last step. */
    @Test
    fun g9_deleteAccount() {
        assertTrue("Home didn't open", onHome(60_000))
        openSettings()
        tap("Your data")
        compose.waitForIdle()
        runCatching { compose.onNode(androidx.compose.ui.test.hasScrollAction()).performScrollToNode(hasText("Delete my account")) }
        tap("Delete my account")
        val asked = try { compose.waitUntil(10_000) { exists("Keep my account") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g9-delete-dialog")
        check("g9 Delete asks first, with Keep my account", asked)
        val buttons = compose.onAllNodes(hasText("Delete my account") and hasClickAction()).fetchSemanticsNodes()
        compose.onAllNodes(hasText("Delete my account") and hasClickAction())[buttons.size - 1].performSemanticsAction(SemanticsActions.OnClick)
        val gone = try { compose.waitUntil(30_000) { exists("Your account is deleted") }; true } catch (e: ComposeTimeoutException) { false }
        shot("g9-deleted")
        check("g9 then says Your account is deleted", gone)
        if (gone) tap("Done")
        val out = try { compose.waitUntil(20_000) { !graph.auth.isSignedIn }; true } catch (e: ComposeTimeoutException) { false }
        shot("g9-after-done")
        check("g9 and the phone is signed out", out)
    }

    private fun existsExact(text: String): Boolean = runCatching {
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }.getOrDefault(false)

    /** The page's own Back arrow; Android's Back would first close the keyboard. */
    private fun goBack() {
        val arrow = compose.onAllNodes(hasContentDescription("Back"))
        if (arrow.fetchSemanticsNodes().isNotEmpty()) arrow.onFirst().performClick() else device.pressBack()
        compose.waitForIdle()
    }

    private fun keyboardShown(): Boolean =
        runCatching { device.executeShellCommand("dumpsys input_method").contains("mInputShown=true") }.getOrDefault(false)

    private fun openSettings() {
        compose.onAllNodes(hasContentDescription("Settings")).onFirst().performClick()
        compose.waitForIdle()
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
