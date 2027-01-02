package app.foundwith

import android.Manifest
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.foundwith.core.DataNotice
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

/**
 * Android's own questions, answered like a person, with nothing allowed beforehand (23 Dec 2026).
 * Every other test allows everything first, so nobody had seen that refusing contacts led nowhere and
 * that Settings › Call log never reached its question; Google Play rejected WhoHas for a "missing user
 * prompt for permissions access". Each test needs a fresh install and an account that has shared
 * nothing yet: .github/scripts/features.sh (allow_run) sees to both.
 */
@RunWith(AndroidJUnit4::class)
class AllowTest {

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val args get() = InstrumentationRegistry.getArguments()

    companion object {
        /** Only with its driver script (Test Lab runs every test class). */
        @JvmStatic
        @BeforeClass
        fun onlyWithTheDriver() {
            assumeTrue("run by .github/scripts/features.sh", InstrumentationRegistry.getArguments().getString("fwAllow") == "1")
        }

        private const val ANDROID = "com.android.permissioncontroller:id/"
        private const val BOX = "android.widget.EditText"
        private val ALLOW = By.res(ANDROID + "permission_allow_button")
        /** "Don't allow"; the second time the same button has another name, and Android asks no more. */
        private val REFUSE = By.res(Pattern.compile(Pattern.quote(ANDROID) + "permission_deny(_and_dont_ask_again)?_button"))
    }

    /** What a careful person (or a reviewer) does: no to contacts, yes to the call log, then contacts after all. */
    @Test
    fun a_refuseContactsThenAllowCallLog() {
        signIn()
        val card = wait(By.text("Allow contacts"), 90_000)
        shot("allow-a1-contacts-card")
        check("k1 after sign-in the Allow contacts card shows", card)
        check("k1 the card says what is sent, also with the app closed", has(By.text(DataNotice.CONTACTS_SENT)))
        check("k1 the card says what others see", has(By.text(DataNotice.CONTACTS_SEEN)))
        check("k1 the card has a way to say no", has(By.text("Not now")))

        tap(By.text("Allow contacts"))
        check("k2 Android asks for contacts", asks("contacts"))
        shot("allow-a2-android-asks-contacts")
        tap(REFUSE)
        check("k3 after refusing contacts, the Allow call log card shows by itself", wait(By.text("Allow call log"), 20_000))
        shot("allow-a3-call-log-card")
        check("k3 the tabs are open", has(By.text("Contacts")) && has(By.text("Updates")))
        check("k3 the card says what is sent, also with the app closed", has(By.text(DataNotice.CALLS_SENT)))
        check("k3 the card says who sees it: calls count too (2 Jan 2027)", has(By.text(DataNotice.CALLS_COUNT)) && has(By.text(DataNotice.CALLS_COUNT_WHO)))

        tap(By.text("Allow call log"))
        check("k4 Android asks for the call log", asks("call log"))
        shot("allow-a4-android-asks-call-log")
        tap(ALLOW)
        check("k5 the calls show, with contacts refused", wait(By.textContains("90000 00066"), 90_000))
        shot("allow-a5-calls")

        tap(By.text("Contacts"))
        check("k6 the Contacts tab has the same card, with what is sent",
            // Waited for too: right after the tab opened, the button was there a moment before the words (24 Dec 2026).
            wait(By.text("Allow contacts"), 10_000) && wait(By.text(DataNotice.CONTACTS_SENT), 5_000))
        shot("allow-a6-contacts-tab")
        tap(By.text("Allow contacts"))
        check("k6 Android asks for contacts again", asks("contacts"))
        tap(ALLOW)
        check("k6 the contacts show", wait(By.textContains("FWTest75"), 60_000))
        shot("allow-a7-contacts")
    }

    /** Settings › Call log before anything is allowed; then contacts refused for good and turned on in Android's settings. */
    @Test
    fun b_settingsThenTurnedOnInAndroid() {
        signIn()
        assertTrue("no Allow contacts card", wait(By.text("Allow contacts"), 90_000))
        tap(By.desc("Settings"))
        assertTrue("Settings didn't open", wait(By.text("What WhoHas can use"), 10_000))
        tap(By.text("Call log"))
        check("k7 Settings › Call log leads to the Allow call log card", wait(By.text("Allow call log"), 10_000))
        shot("allow-b1-from-settings")
        tap(By.text("Allow call log"))
        check("k7 and Android asks for the call log", asks("call log"))
        tap(REFUSE)
        check("k7 refused once, the card stays", wait(By.text("Allow call log"), 10_000))

        tap(By.text("Contacts"))
        repeat(2) { n ->
            assertTrue("no Allow contacts card ($n)", wait(By.text("Allow contacts"), 10_000))
            tap(By.text("Allow contacts"))
            assertTrue("Android didn't ask ($n)", asks("contacts"))
            tap(REFUSE)
        }
        check("k8 refused twice: the tab says contacts are off", wait(By.text("Contacts are off"), 10_000))
        shot("allow-b2-contacts-off")
        tap(By.text("Open Settings"))
        check("k8 the button opens Android's settings", device.wait(Until.gone(By.pkg(context.packageName)), 15_000) == true)
        device.executeShellCommand("pm grant ${context.packageName} ${Manifest.permission.READ_CONTACTS}")
        Thread.sleep(1_000)
        // Back to WhoHas from its icon, as it is (not started again).
        context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        check("k9 turned on there: WhoHas goes on by itself and the contacts show", wait(By.textContains("FWTest75"), 90_000))
        shot("allow-b3-goes-on")
    }

    /** "Not now" (28 Dec 2026): the tabs open without Android asking anything, also after a restart; contacts can still be allowed. */
    @Test
    fun c_notNow() {
        signIn()
        assertTrue("no Allow contacts card", wait(By.text("Allow contacts"), 90_000))
        tap(By.text("Not now"))
        check("l1 after Not now the tabs open, with the call log card", wait(By.text("Allow call log"), 15_000) && has(By.text("Updates")))
        check("l1 and Android asked nothing", !has(By.pkg("com.android.permissioncontroller")) && !has(By.pkg("com.google.android.permissioncontroller")))
        shot("allow-c1-not-now")
        openApp()
        check("l2 started again, the tabs are open", wait(By.text("Allow call log"), 30_000) && !has(By.text("Not now")))
        tap(By.text("Contacts"))
        check("l3 the Contacts tab has the card, without Not now",
            wait(By.text("Allow contacts"), 10_000) && wait(By.text(DataNotice.CONTACTS_SENT), 5_000) && !has(By.text("Not now")))
        shot("allow-c2-contacts-tab")
        tap(By.text("Allow contacts"))
        check("l3 Android asks for contacts", asks("contacts"))
        tap(ALLOW)
        check("l3 the contacts show", wait(By.textContains("FWTest75"), 60_000))
    }

    /**
     * Android already allows contacts before the first start: left from the app that had this listing before, or from an
     * account that was deleted (28 Dec 2026). Not now is still a no: nothing is read or sent until Allow contacts is tapped.
     */
    @Test
    fun d_notNowThoughAndroidAllowsContacts() {
        device.executeShellCommand("pm grant ${context.packageName} ${Manifest.permission.READ_CONTACTS}")
        val graph = context.applicationContext.graph
        signIn()
        check("m1 the card still comes first, and contacts aren't read",
            wait(By.text("Allow contacts"), 90_000) && graph.book.allowed(Manifest.permission.READ_CONTACTS) && !graph.book.hasContactsPermission())
        tap(By.text("Not now"))
        tap(By.text("Allow call log"))
        tap(ALLOW)
        check("m2 the calls show", wait(By.textContains("90000 00066"), 90_000))
        val held = runBlocking { graph.api.myData() }.numbers
        check("m2 the server has the call and no contact (${held.contacts} contacts, ${held.callLog} calls)", held.contacts == 0 && held.callLog > 0)
        tap(By.text("Contacts"))
        check("m3 the Contacts tab still asks, and shows no contact", wait(By.text("Allow contacts"), 10_000) && !has(By.textContains("FWTest75")))
        shot("allow-d1-contacts-tab")
        tap(By.text("Allow contacts"))
        check("m4 tapped: the contacts show, without a question from Android", wait(By.textContains("FWTest75"), 60_000))
        check("m4 and the server has them", (1..20).any { Thread.sleep(1_000); runBlocking { graph.api.myData() }.numbers.contacts > 0 })
    }

    // ------------------------------------------------------------------ the video for Google's review

    /**
     * .github/scripts/demo.sh records these two: the same path, slow enough to read, as a reviewer would
     * tap it. Each tap's place and time go to the log, so the video can show where the finger was.
     */
    @Test
    fun z1_demoSignIn() {
        assumeTrue(args.getString("fwDemo") == "1")
        context.applicationContext.graph.store.testRun = true
        openApp()
        closeNumberPicker()
        if (!wait(By.text("Your mobile number"), 5_000)) { Thread.sleep(2_500); demoTap("get-started", By.text("Get started")); closeNumberPicker() }
        Thread.sleep(1_500)
        typeNumber()
        mark("number")
        Thread.sleep(3_000)
        demoTap("send-code", By.text("Send code"))
        assertTrue("no box for the code", wait(By.text("Enter the code"), 90_000))
        mark("code-page")
        Thread.sleep(2_500)
        mark("code-typed")          // from here to the next mark the code is on the screen: never shown
        type(args.getString("fwCode")!!)
        assertTrue("no Allow contacts card", wait(By.text("Allow contacts"), 90_000))
        mark("signed-in")
        Thread.sleep(2_000)
    }

    @Test
    fun z2_demoAllow() {
        assumeTrue(args.getString("fwDemo") == "1")
        openApp()
        assertTrue("no Allow contacts card", wait(By.text("Allow contacts"), 90_000))
        mark("contacts-card"); shot("demo-1-contacts-card")
        Thread.sleep(9_000)
        demoTap("allow-contacts", By.text("Allow contacts"))
        assertTrue("Android didn't ask for contacts", asks("contacts"))
        mark("asks-contacts"); shot("demo-2-asks-contacts")
        Thread.sleep(4_000)
        demoTap("yes-contacts", ALLOW)
        assertTrue("no Allow call log card", wait(By.text("Allow call log"), 90_000))
        mark("calls-card"); shot("demo-3-calls-card")
        Thread.sleep(9_000)
        demoTap("allow-calls", By.text("Allow call log"))
        assertTrue("Android didn't ask for the call log", asks("call log"))
        mark("asks-calls"); shot("demo-4-asks-calls")
        Thread.sleep(6_000)
        demoTap("yes-calls", ALLOW)
        assertTrue("the calls don't show", wait(By.textContains("90000 00066"), 90_000))
        mark("calls-listed"); shot("demo-5-first")
        assertTrue("the missed call doesn't show who knows it", wait(By.textContains("Meena and 2 more"), 90_000))
        mark("calls"); Thread.sleep(2_500); shot("demo-5-calls")
        Thread.sleep(6_000)
        demoTap("open-call", By.textContains("90000 00066"))
        assertTrue("the number's page didn't open", wait(By.textContains("this number"), 30_000))
        mark("page"); Thread.sleep(2_500); shot("demo-6-page")
        Thread.sleep(6_000)
        device.pressBack()
        Thread.sleep(1_500)
        for ((name, tab) in listOf("demo-7-contacts" to "Contacts", "demo-8-updates" to "Updates")) {
            tap(By.text(tab)); Thread.sleep(3_000); shot(name)
        }
        mark("end")
        // For the store pictures only, after the part of the recording that is used.
        tap(By.textContains("people have your number"))
        Thread.sleep(3_000); shot("demo-9-your-number")
        device.pressBack(); Thread.sleep(1_000)
        type("9000000068")
        wait(By.textContains("people have it"), 15_000)
        Thread.sleep(1_500); shot("demo-10-search")
    }

    private fun openApp() = context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))

    private fun demoTap(name: String, what: BySelector) {
        val found = device.wait(Until.findObject(what), 20_000)
        assertTrue("nothing to tap: $what", found != null)
        val at = found.visibleCenter
        mark("tap:$name", "${at.x} ${at.y}")
        found.click()
        device.waitForIdle()
    }

    private fun mark(name: String, more: String = "") { Log.i("FoundWithDemo", "$name $more".trim()) }

    // ------------------------------------------------------------------ helpers

    private fun signIn() {
        // The account is a test's own from its first request on: nobody with its number saved hears of it.
        context.applicationContext.graph.store.testRun = true
        context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        closeNumberPicker()
        if (!wait(By.text("Your mobile number"), 5_000)) {
            tap(By.text("Get started"))
            closeNumberPicker()
        }
        typeNumber()
        tap(By.text("Send code"))
        assertTrue("no box for the code", wait(By.text("Enter the code"), 90_000))
        type(args.getString("fwCode")!!)
    }

    private fun typeNumber() {
        val number = args.getString("fwNumber") ?: "9000000009"
        // Again, when Google's sheet came late and took the first try (28 Dec 2026).
        repeat(3) {
            if (has(By.pkg("com.google.android.gms"))) closeNumberPicker()
            type(number)
            if (wait(By.clazz(BOX).text(number), 5_000)) return
        }
        shot("allow-no-number")
        throw AssertionError("the number isn't in its box")
    }

    /** Into the box a person can type in: the "+91" beside the number is a box too, but switched off. */
    private fun type(text: String) {
        val box = device.wait(Until.findObject(By.clazz(BOX).enabled(true)), 20_000)
        assertTrue("no box to type in", box != null)
        box.text = text
        device.waitForIdle()
    }

    /** Google's own "Choose a phone number" sheet can open by itself, over WhoHas: closed, the number is typed. */
    private fun closeNumberPicker() {
        if (device.wait(Until.hasObject(By.pkg("com.google.android.gms")), 8_000) == true) {
            device.pressBack()
            device.wait(Until.gone(By.pkg("com.google.android.gms")), 5_000)
        }
    }

    /** Android's question is on the screen, and it is about this. */
    private fun asks(about: String): Boolean =
        wait(ALLOW, 15_000) && wait(REFUSE, 5_000) &&
            has(By.text(Pattern.compile(".*WhoHas.*$about.*", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)))

    private fun has(what: BySelector) = device.hasObject(what)

    /**
     * UiAutomator can go on with an old copy of a page (28 Dec 2026: the card stood on the screen for 10 s, and its
     * words were "not there"). Every 2 seconds it has to let go of that copy and read the page again.
     */
    private fun wait(what: BySelector, ms: Long): Boolean {
        val until = System.currentTimeMillis() + ms
        while (true) {
            if (device.wait(Until.hasObject(what), minOf(2_000L, ms)) == true) return true
            if (System.currentTimeMillis() >= until) return false
            readAgain()
        }
    }

    private fun readAgain() = runCatching { InstrumentationRegistry.getInstrumentation().uiAutomation.let { it.serviceInfo = it.serviceInfo } }

    private fun tap(what: BySelector) {
        for (n in 1..3) {
            wait(what, 15_000)
            val found = device.findObject(what)
            if (found == null) shot("allow-nothing-to-tap")
            assertTrue("nothing to tap: $what", found != null)
            try { found.click(); break } catch (e: StaleObjectException) { if (n == 3) throw e }     // drawn again in between
        }
        device.waitForIdle()
        Thread.sleep(700)
    }

    private fun check(name: String, ok: Boolean) {
        val line = "check $name: ${if (ok) "ok" else "FAIL"}"
        Log.i("FoundWithFeatures", line)
        File(context.getExternalFilesDir(null), "features.txt").appendText(line + "\n")
    }

    private fun shot(name: String) {
        runCatching {
            val dir = File(context.getExternalFilesDir(null), "screens")
            dir.mkdirs()
            device.takeScreenshot(File(dir, "$name.png"))
        }
    }
}
