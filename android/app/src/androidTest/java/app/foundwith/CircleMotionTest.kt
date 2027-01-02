package app.foundwith

import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import app.foundwith.core.AskOrder
import app.foundwith.core.CallEvent
import app.foundwith.core.CallType
import app.foundwith.core.KnownPerson
import app.foundwith.core.NameSource
import app.foundwith.core.ShownName
import app.foundwith.data.Card
import app.foundwith.ui.FoundWithTheme
import app.foundwith.ui.NumberActions
import app.foundwith.ui.NumberInfo
import app.foundwith.ui.NumberPage
import java.io.File
import java.util.Collections
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * How smoothly the Circle opens on a real phone (Y: "Modern and smooth"). No sign-in: the page with
 * sample names, opened [ROUNDS] times, then a tap on each face. Every frame's time goes to motion-*.txt;
 * Test Lab films it. Only from .github/workflows/motion.yml (fwCircle=1), with a build as fast as the one
 * people get. Test Lab's phones have animations off: they are turned on for this.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class CircleMotionTest {
    private val people = listOf("Kiran Sir", "Arjun", "Meena", "Priya", "Ravi").mapIndexed { i, name ->
        KnownPerson(id = "m$i-$name", name = name, e164 = "+9198450000%02d".format(i), inContacts = true, starred = i == 0)
    }

    private fun info(round: Int): NumberInfo {
        val now = System.currentTimeMillis()
        return NumberInfo(e164 = "+91984507712$round", name = ShownName("+91 98450 7712$round", NameSource.NUMBER), card = Card("r", total = 7, knownCount = 5),
            people = AskOrder.order(people), calls = listOf(CallEvent(1, "984507712$round", CallType.MISSED, at = now), CallEvent(2, "984507712$round", CallType.MISSED, at = now - 3 * 86_400_000L)))
    }

    /** Just installed from a file: Android prepares nothing ahead. */
    @Test
    fun a_justInstalled() = measure("just-installed")

    /**
     * What Google Play does while it installs, and a phone at night with an app installed from a file: the code listed
     * in baseline-prof.txt is prepared ahead. The next test runs in a new process (the orchestrator), with that code.
     */
    @Test
    fun b_prepare() {
        assumeTrue("only when asked", InstrumentationRegistry.getArguments().getString("fwCircle") == "1")
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val app = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        val said = listOf("am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE $app/androidx.profileinstaller.ProfileInstallReceiver",
            "cmd package compile -f -m speed-profile $app", "dumpsys package dexopt").joinToString("\n") { command ->
            val answer = device.executeShellCommand(command)
            Thread.sleep(2_000)
            "$command\n" + if (command.startsWith("dumpsys")) answer.substringAfter("[$app]").lines().take(6).joinToString("\n") else answer.trim()
        }
        write("prepared-how", said)
    }

    @Test
    fun c_prepared() = measure("prepared")

    private fun write(name: String, text: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "motion-$name.txt").writeText(text + "\n")
    }

    private fun measure(name: String) {
        val args: Bundle = InstrumentationRegistry.getArguments()
        assumeTrue("only when asked", args.getString("fwCircle") == "1")
        val frames = Collections.synchronizedList(ArrayList<Pair<Long, Float>>())      // when each frame was due, and how long it took
        val thread = HandlerThread("frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            frames += metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) to metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000f
        }
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        for (scale in listOf("animator_duration_scale", "transition_animation_scale", "window_animation_scale")) device.executeShellCommand("settings put global $scale 1")
        val lines = ArrayList<String>()
        var rate = 60f
        fun say(what: String) {
            val all = frames.toList(); frames.clear()
            val rest = all.drop(1)
            val sorted = rest.map { it.second }.sorted()
            // Frames the phone should have shown and didn't, from the time between two frames.
            val each = 1_000_000_000f / rate
            val missed = rest.zipWithNext { a, b -> ((b.first - a.first) / each + 0.3f).toInt() - 1 }.filter { it > 0 }
            lines += "$what: first frames ${all.take(4).joinToString(", ") { it.second.toInt().toString() }} ms, then ${rest.size} frames at ${rate.toInt()} Hz, half under ${sorted.getOrNull(rest.size / 2)?.toInt()} ms, " +
                "90% under ${sorted.getOrNull(rest.size * 9 / 10)?.toInt()} ms, slowest ${sorted.lastOrNull()?.toInt()} ms, left out ${missed.sum()} (most at once ${missed.maxOrNull() ?: 0})"
            Log.i("CircleMotion", lines.last())
        }
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            @Suppress("DEPRECATION")
            scenario.onActivity { rate = it.windowManager.defaultDisplay.refreshRate; it.enableEdgeToEdge(); it.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
            for (round in 0 until ROUNDS) {
                // An empty page in between, so each opening starts from nothing, as from the call log.
                scenario.onActivity { it.setContent { FoundWithTheme(dark = false) { Surface(Modifier.fillMaxSize()) {} } } }
                Thread.sleep(700)
                frames.clear()
                scenario.onActivity { it.setContent { key(round) { FoundWithTheme(dark = false) { Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) { NumberPage(info(round), NumberActions()) } } } } }
                Thread.sleep(1_800)
                say("opening ${round + 1}")
            }
            for (name in listOf("Arjun", "Meena", "Priya", "Ravi", "Kiran Sir")) {
                frames.clear()
                device.findObject(By.text(name))?.click()
                Thread.sleep(900)
                say("tap $name, button '${device.findObject(By.textStartsWith("Ask "))?.text}'")
            }
        }
        thread.quitSafely()
        write(name, lines.joinToString("\n"))
    }

    private companion object { const val ROUNDS = 8 }
}
