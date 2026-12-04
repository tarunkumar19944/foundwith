package app.foundwith

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import app.foundwith.call.Notifier
import app.foundwith.core.AfterCallNote
import app.foundwith.core.Alert
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Pictures of the dot (or number) on WhoHas's icon on each phone's own launcher (Y, 4 Dec 2026),
 * run on Test Lab's real phones by hand (phone tests, input dotlook). Three updates and a call note
 * are in the panel: Samsung and Xiaomi should show 3, Pixel and Motorola a dot. Pictures only: what
 * a launcher draws can't be read back, so nothing here fails on what it shows.
 */
@RunWith(AndroidJUnit4::class)
class IconDotLookTest {
    companion object {
        @BeforeClass @JvmStatic
        fun onlyWhenAsked() {
            assumeTrue("run by phone tests with dotlook", InstrumentationRegistry.getArguments().getString("fwDotLook") == "1")
        }
    }

    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    @Test
    fun theDotOnEachLauncher() {
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val notifier = Notifier(context)
        notifier.createChannels()
        manager.cancelAll()
        notifier.postChange("+919000000071", "Raju Plumber", "1 more person has this number · now 2")
        notifier.postChange("+919000000072", "Meena", "Now known to Bala")
        notifier.postJoined("+919000000073", "Priya joined WhoHas", "Has your number")
        notifier.postCall(AfterCallNote(Alert.QUIET, "Call from Vijaya", "Known to Bala", "+919000000074"))
        Thread.sleep(8_000)                                   // the pop-ups at the top go away first
        log("${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}); in the panel: " +
            manager.activeNotifications.joinToString { "${it.tag}/${it.notification.channelId}${xiaomiCount(it.notification)}" })

        // Home screen pages (Xiaomi and others with no all-apps page keep every app on them).
        device.pressHome()
        Thread.sleep(2_500)
        var found = onScreen()
        for (page in 1..4) {
            if (found) break
            swipeAcross(); Thread.sleep(1_500); found = onScreen()
        }
        shot(if (found) "dot-1-home" else "dot-1-home-no-icon")
        // The all-apps page (most launchers: swipe up from the bottom), then down or across its pages.
        device.pressHome()
        Thread.sleep(1_500)
        device.pressHome()
        Thread.sleep(1_500)
        swipeUp(device.displayHeight * 9 / 10)
        Thread.sleep(2_500)
        found = onScreen()
        for (i in 1..4) { if (found) break; swipeUp(device.displayHeight * 3 / 4); Thread.sleep(1_200); found = onScreen() }
        for (i in 1..4) { if (found) break; swipeAcross(); Thread.sleep(1_200); found = onScreen() }
        shot(if (found) "dot-2-all-apps" else "dot-2-all-apps-no-icon")
        // Updates seen (as on opening Updates): only the call note is left, which makes no dot.
        notifier.cancelUpdates()
        Thread.sleep(3_000)
        log("updates seen; in the panel: " + manager.activeNotifications.joinToString { "${it.tag}/${it.notification.channelId}" })
        shot(if (found) "dot-4-updates-seen" else "dot-4-updates-seen-no-icon")
        // WhoHas opened and closed: the call note goes too, so Xiaomi's 1 goes (4 Dec 2026).
        context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(4_000)
        log("WhoHas opened; in the panel: " + manager.activeNotifications.joinToString { "${it.tag}/${it.notification.channelId}" })
        device.pressHome()
        Thread.sleep(2_500)
        // Back to where the icon was found.
        found = onScreen()
        for (page in 1..4) { if (found) break; swipeAcross(); Thread.sleep(1_500); found = onScreen() }
        if (!found) {
            device.pressHome(); Thread.sleep(1_000)
            swipeUp(device.displayHeight * 9 / 10); Thread.sleep(2_500); found = onScreen()
            for (i in 1..4) { if (found) break; swipeUp(device.displayHeight * 3 / 4); Thread.sleep(1_200); found = onScreen() }
            for (i in 1..4) { if (found) break; swipeAcross(); Thread.sleep(1_200); found = onScreen() }
        }
        shot(if (found) "dot-5-after-opening-whohas" else "dot-5-after-opening-whohas-no-icon")
    }

    /** Xiaomi's own count for a notification on the app icon (" xiaomi=0"), or "" on other phones. */
    private fun xiaomiCount(n: android.app.Notification): String = runCatching {
        val extra = n.javaClass.getDeclaredField("extraNotification").apply { isAccessible = true }.get(n)
        " xiaomi=" + extra!!.javaClass.getDeclaredMethod("getMessageCount").invoke(extra)
    }.getOrDefault("")

    private fun swipeUp(fromY: Int) =
        device.swipe(device.displayWidth / 2, fromY, device.displayWidth / 2, device.displayHeight / 4, 30)

    private fun swipeAcross() =
        device.swipe(device.displayWidth * 9 / 10, device.displayHeight / 2, device.displayWidth / 10, device.displayHeight / 2, 20)

    private fun onScreen() = device.hasObject(By.text("WhoHas"))

    @After
    fun cleanUp() {
        runCatching { device.pressHome() }
        runCatching { manager.cancelAll() }
    }

    private fun log(line: String) {
        Log.i("FoundWithDotLook", line)
        File(context.getExternalFilesDir(null), "dot-look.txt").appendText(line + "\n")
    }

    private fun shot(name: String) {
        runCatching {
            val dir = File(context.getExternalFilesDir(null), "screens").apply { mkdirs() }
            device.takeScreenshot(File(dir, "$name.png"))
            log("picture: $name")
        }
    }
}
