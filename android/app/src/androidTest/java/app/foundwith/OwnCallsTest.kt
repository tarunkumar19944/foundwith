package app.foundwith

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
import app.foundwith.call.RingPopup
import app.foundwith.core.DataNotice
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

/**
 * The version for Google Play (24 Dec 2026): calls without the call log permission. A fresh install with nothing
 * allowed, set up like a person or a reviewer would, then real calls: .github/scripts/own-calls.sh rings the
 * emulator, answers, hangs up and dials when this test writes `call-<step>.ready`. Kiran Sir, Meena and two
 * others have +91 90000 00066 and 68 (.github/scripts/demo.py).
 */
@RunWith(AndroidJUnit4::class)
class OwnCallsTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val args get() = InstrumentationRegistry.getArguments()

    companion object {
        /** Only with its driver script (Test Lab runs every test class), and only in this version. */
        @JvmStatic
        @BeforeClass
        fun onlyWithTheDriver() {
            assumeTrue("run by .github/scripts/own-calls.sh", InstrumentationRegistry.getArguments().getString("fwOwnCalls") == "1")
            assumeTrue("the version without the call log permission", Features.calls && !Features.callLog)
        }

        /** Android's own questions: "com.google.android.permissioncontroller" on phones with Google Play. */
        private val ANDROID: Pattern = Pattern.compile("com\\.(google\\.)?android\\.permissioncontroller")
        private const val BOX = "android.widget.EditText"
        private val ALLOW = By.res("com.android.permissioncontroller:id/permission_allow_button")
        private fun any(text: String): Pattern = Pattern.compile(".*" + Pattern.quote(text) + ".*", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
    }

    @Test
    fun a_setUpAndCalls() {
        signIn()
        // The code page's keyboard came up over Home once and stayed (24 Dec 2026, Android 13).
        Thread.sleep(3_000)
        check("o0 after signing in no keyboard covers the page", !keyboardOpen())
        shot("own-0-signed-in")
        tap(By.text("Allow contacts"), 90_000)
        assertTrue("Android didn't ask for contacts", wait(ALLOW, 15_000))
        allow()

        check("o1 the first tab is Calls, with the caller ID card", wait(By.text("Turn on caller ID"), 60_000) && has(By.text("Calls")))
        check("o1 the card says what is sent, also with the app closed", has(By.text(DataNotice.CALLER_SENT)))
        check("o1 the card says only you see it", has(By.text(DataNotice.CALLS_SEEN)))
        check("o1 nothing on Home says call log", !has(By.text(any("call log"))))
        shot("own-1-card")

        tap(By.text("Turn on caller ID"))
        check("o2 Android asks about the caller ID app, naming WhoHas", wait(By.pkg(ANDROID).text(any("caller ID")), 15_000) &&
            has(By.pkg(ANDROID).text(any("WhoHas"))))
        shot("own-2-android-asks")
        tap(By.pkg(ANDROID).text("WhoHas"))
        shot("own-2-chosen")
        tap(By.pkg(ANDROID).text(any("Set as default")))
        check("o3 then Android asks about Phone", wait(ALLOW, 15_000) && has(By.text(any("phone calls"))))
        shot("own-3-phone")
        allow()
        check("o3 WhoHas is the caller ID app", RingPopup.isCallerId(context))
        check("o4 no calls yet, and it says from when they show", wait(By.text("No calls yet"), 30_000) &&
            has(By.text("Calls from now on show here, with who has each number.")))
        shot("own-4-empty")

        call("missed")
        check("o5 a missed call shows", wait(By.text(any("Missed call")), 60_000) && has(By.text(any("90000 00066"))))
        check("o5 with who has the number", wait(By.text(any("Kiran Sir, Meena and 2 more")), 30_000))
        shot("own-5-missed")

        call("answered")
        check("o6 an answered call shows with its length", wait(By.text(Pattern.compile("(?s)Received · .* · \\d+[ \u00A0]sec")), 60_000) && has(By.text(any("90000 00068"))))
        shot("own-6-answered")

        call("dialled")
        check("o7 a dialled call shows", wait(By.text(any("90000 00072")), 60_000) && has(By.text(any("You called"))))
        check("o7 it never says not answered, which WhoHas can't know", !has(By.text(any("not answered"))))
        shot("own-7-dialled")

        call("contact")
        check("o8 a call from a contact shows under their name", wait(By.text(any("Raju Plumber")), 60_000))
        shot("own-8-contact")
        // Android may leave out a call you make to someone in your contacts: said, not judged.
        call("dialled-contact")
        Thread.sleep(3_000)
        note("o8 a call made to a contact shows too: ${if (callsWith("Kiran Sir") > 0) "yes" else "no, Android doesn't tell of it"}")
        shot("own-8-dialled-contact")

        tap(By.text(any("90000 00066")))
        check("o9 the number's page has the call and who has the number",
            wait(By.text(any("Your calls with this number")), 20_000) || has(By.text(any("Missed call"))))
        check("o9 4 people have it and you know 2", has(By.text("You know 2 of them")))
        shot("own-9-page")
        device.pressBack(); Thread.sleep(1_000)

        tap(By.desc("Settings"))
        check("o10 Settings: Caller ID is on, and no Call log row", wait(By.text("What WhoHas can use"), 10_000) &&
            has(By.text("Caller ID")) && !has(By.text(any("call log"))))
        shot("own-10-settings")
        // Android lets the caller ID app show over the ringing screen by itself (seen on Android 11 to 16, not on 10).
        val overlay = RingPopup.canOverlay(context)
        note("o10 Android allowed the card over the ringing screen together with caller ID: $overlay")
        tap(By.text("Notifications"))
        check("o10 the card while it rings is on, or asks for its one setting", wait(By.text("Show who knows the caller while it rings"), 10_000) &&
            has(By.text("Needs one Android setting: display over other apps.")) != overlay)
        shot("own-10-notifications")
        device.pressBack(); Thread.sleep(700)
        tap(By.text("Help"))
        tap(By.text("How WhoHas works"))
        check("o10 how it works says caller ID, and that calls are only for you", wait(By.text("1. You allow contacts and turn on caller ID."), 10_000) &&
            has(By.text("4. Your calls are only for you.")) && !has(By.text(any("call log"))))
        shot("own-10-how")
    }

    // ------------------------------------------------------------------ helpers

    /** The script makes this call, start to end, and says when it is over. */
    private fun call(step: String) {
        File(context.filesDir, "call-$step.done").delete()
        File(context.filesDir, "call-$step.ready").writeText("1")
        val end = System.currentTimeMillis() + 150_000
        while (!File(context.filesDir, "call-$step.done").exists()) {
            assertTrue("the script never made the $step call", System.currentTimeMillis() < end)
            Thread.sleep(300)
        }
        // The phone's own call screen may still be in front.
        if (!has(By.pkg(context.packageName))) openApp(fresh = false)
        assertTrue("WhoHas isn't in front after the $step call", wait(By.pkg(context.packageName), 15_000))
    }

    private fun openApp(fresh: Boolean) = context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or (if (fresh) Intent.FLAG_ACTIVITY_CLEAR_TASK else 0)))

    private fun signIn() {
        // The account is a test's own from its first request on: nobody with its number saved hears of it.
        context.applicationContext.graph.store.testRun = true
        openApp(fresh = true)
        // Google's number sheet opens by itself, sooner or later (after more than 8 s on a phone that has just started).
        val until = System.currentTimeMillis() + 90_000
        while (!wait(By.text("Your mobile number"), 1_500)) {
            // An old emulator: "Update Google Play services", from Google's own library. A person closes it too.
            if (has(By.text("Update Google Play services"))) device.pressBack()
            else if (has(By.pkg("com.google.android.gms"))) { device.pressBack(); device.wait(Until.gone(By.pkg("com.google.android.gms")), 5_000) }
            // The page can change between finding the button and pressing it (28 Dec 2026, Android 16): then look again.
            else if (has(By.text("Get started"))) runCatching { device.findObject(By.text("Get started"))?.click() }
            if (System.currentTimeMillis() > until) { shot("own-no-sign-in"); throw AssertionError("the page for the number never came") }
        }
        type(args.getString("fwNumber") ?: "9000000009")
        tap(By.text("Send code"))
        assertTrue("no box for the code", wait(By.text("Enter the code"), 90_000))
        type(args.getString("fwCode")!!)
        assertTrue("no Allow contacts card", wait(By.text("See who has each number"), 90_000))
    }

    /** Into the box a person can type in: the "+91" beside the number is a box too, but switched off. */
    private fun type(text: String) {
        val box = device.wait(Until.findObject(By.clazz(BOX).enabled(true)), 20_000)
        assertTrue("no box to type in", box != null)
        box.text = text
        device.waitForIdle()
    }

    /** Android's own question ignores a tap that comes the moment it opens (Android 16): again until it is gone. */
    private fun allow() {
        repeat(5) {
            runCatching { device.findObject(ALLOW)?.click() }
            if (device.wait(Until.gone(ALLOW), 3_000) == true) { Thread.sleep(700); return }
        }
        shot("own-allow-stays")
        throw AssertionError("Android's question stayed open")
    }

    private fun has(what: BySelector) = device.hasObject(what)
    private fun wait(what: BySelector, ms: Long) = device.wait(Until.hasObject(what), ms) == true
    private fun tap(what: BySelector, ms: Long = 15_000) {
        for (n in 1..3) {
            val found = device.wait(Until.findObject(what), ms)
            if (found == null) shot("own-nothing-to-tap")
            assertTrue("nothing to tap: $what", found != null)
            try { found.click(); break } catch (e: StaleObjectException) { if (n == 3) throw e }     // drawn again in between
        }
        device.waitForIdle()
        Thread.sleep(700)
    }

    private fun keyboardOpen() = "mInputShown=true" in device.executeShellCommand("dumpsys input_method")

    /** How many finished calls WhoHas has with this contact. */
    private fun callsWith(name: String): Int = kotlinx.coroutines.runBlocking {
        val graph = context.applicationContext.graph
        val numbers = graph.book.contacts().filter { it.name == name }.mapNotNull { app.foundwith.core.PhoneNumbers.normalise(it.raw) }.toSet()
        graph.book.calls().count { it.e164 in numbers }
    }

    private fun note(line: String) {
        Log.i("FoundWithFeatures", "note $line")
        File(context.getExternalFilesDir(null), "features.txt").appendText("note $line\n")
    }

    private fun check(name: String, ok: Boolean) {
        val line = "check $name: ${if (ok) "ok" else "FAIL"}"
        Log.i("FoundWithFeatures", line)
        if (!ok) shot("own-fail-" + name.substringBefore(' '))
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
