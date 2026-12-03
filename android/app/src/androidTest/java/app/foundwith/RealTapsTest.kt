package app.foundwith

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * WhoHas used the way a person uses it, with real taps only (3 Dec 2026). FeaturesTest drives the
 * screens through Compose's test rule, which runs them on the test's own clock: a screen that
 * changes while that test only looks through UiAutomator (a notification tapped from the shade)
 * never draws, and the name page's Back arrow didn't respond there. Here WhoHas runs on its own,
 * and every tap and Back goes through Android's input, like a finger.
 *
 * Run by .github/scripts/features.sh, with FeaturesTest's hand-over files and result file.
 */
@RunWith(AndroidJUnit4::class)
class RealTapsTest {

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    companion object {
        /** Only with its driver script (Test Lab runs every test class). */
        @JvmStatic
        @BeforeClass
        fun onlyWithTheDriver() {
            assumeTrue("run by .github/scripts/features.sh",
                InstrumentationRegistry.getArguments().getString("fwFeatures") == "1")
        }
    }

    /** Your name: type it, Save, the keyboard closes, the Back arrow returns to Settings. */
    @Test
    fun r1_nameSaveThenBackArrow() {
        openApp()
        device.findObject(By.desc("Settings")).click()
        assertTrue("Settings didn't open", device.wait(Until.hasObject(By.text("Your name")), 10_000) == true)
        device.findObject(By.text("Your name")).click()
        val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10_000)
        assertTrue("the name page didn't open", field != null)
        field.click()                                   // a finger on the box: the keyboard opens
        field.text = "Real Taps"
        device.findObject(By.text("Save")).click()
        val named = device.wait(Until.hasObject(By.text("Name updated")), 20_000) == true
        shot("r1-name-saved")
        check("r1 your name saves", named)
        check("r1 the keyboard closes after saving", !keyboardShown())
        device.findObject(By.desc("Back"))?.click()
        val settings = device.wait(Until.hasObject(By.text("Notifications")), 10_000) == true
        shot("r1-after-back-arrow")
        check("r1 the Back arrow returns to Settings", settings)
        device.pressBack()
        check("r1 Back again returns to Home", device.wait(Until.hasObject(By.text("Call log")), 10_000) == true)
    }

    /** WhoHas closed; a change comes as a notification; tapping it opens that number's card. */
    @Test
    fun r2_notificationOpensCard() {
        openApp()
        device.pressHome()
        Thread.sleep(2_000)
        handOver("n")                                   // Bala saved FWNote63, which nobody had
        device.openNotification()
        val note = device.wait(Until.hasObject(By.textContains("FWNote63")), 90_000) == true
        Thread.sleep(1_000)
        shot("r2-notification")
        check("r2 the change comes as a notification while WhoHas is closed", note)
        if (!note) { device.pressBack(); return }
        device.findObject(By.textContains("FWNote63")).click()
        // The card's top: the Back arrow and the number (Home's Call log has neither).
        val opened = device.wait(Until.hasObject(By.textContains("90000 00063")), 15_000) == true &&
            device.wait(Until.hasObject(By.desc("Back")), 5_000) == true
        Thread.sleep(1_000)
        shot("r2-opened-card")
        check("r2 tapping it opens that number's card", opened)
        device.pressBack()
        check("r2 Back from the card goes to Home", device.wait(Until.hasObject(By.text("Call log")), 10_000) == true)
    }

    // ------------------------------------------------------------------ helpers

    private fun openApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        assertTrue("Home didn't open", device.wait(Until.hasObject(By.desc("Settings")), 60_000) == true)
    }

    private fun keyboardShown(): Boolean =
        runCatching { device.executeShellCommand("dumpsys input_method").contains("mInputShown=true") }.getOrDefault(false)

    private fun check(name: String, ok: Boolean) {
        val line = "check $name: ${if (ok) "ok" else "FAIL"}"
        Log.i("FoundWithFeatures", line)
        File(context.getExternalFilesDir(null), "features.txt").appendText(line + "\n")
    }

    /** The same hand-over as FeaturesTest: `feat-<step>.ready` from here, `.done` from the script. */
    private fun handOver(step: String) {
        val done = File(context.filesDir, "feat-$step.done")
        done.delete()
        File(context.filesDir, "feat-$step.ready").writeText("1")
        val end = System.currentTimeMillis() + 300_000
        while (System.currentTimeMillis() < end && !(done.exists() && done.readText().isNotBlank())) Thread.sleep(500)
        assertTrue("the script didn't do step $step", done.exists())
    }

    private fun shot(name: String) {
        runCatching {
            val dir = File(context.getExternalFilesDir(null), "screens")
            dir.mkdirs()
            device.takeScreenshot(File(dir, "$name.png"))
        }
    }
}
