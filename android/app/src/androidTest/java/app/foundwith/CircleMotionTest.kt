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
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How smoothly the Circle opens on a real phone (Y: "Modern and smooth"). No sign-in: the page with
 * sample names, opened [ROUNDS] times, then a tap on each face. Every frame's time goes to motion.txt;
 * Test Lab films it. Only when asked (fwCircle=1). This is the debug build, slower than the one people get.
 */
@RunWith(AndroidJUnit4::class)
class CircleMotionTest {
    private val people = listOf("Kiran Sir", "Arjun", "Meena", "Priya", "Ravi").mapIndexed { i, name ->
        KnownPerson(id = "m$i-$name", name = name, e164 = "+9198450000%02d".format(i), inContacts = true, starred = i == 0)
    }

    private fun info(round: Int): NumberInfo {
        val now = System.currentTimeMillis()
        return NumberInfo(e164 = "+91984507712$round", name = ShownName("+91 98450 7712$round", NameSource.NUMBER), card = Card("r", total = 7, knownCount = 5),
            people = AskOrder.order(people), calls = listOf(CallEvent(1, "984507712$round", CallType.MISSED, at = now), CallEvent(2, "984507712$round", CallType.MISSED, at = now - 3 * 86_400_000L)))
    }

    @Test
    fun opensSmoothly() {
        val args: Bundle = InstrumentationRegistry.getArguments()
        assumeTrue("only when asked", args.getString("fwCircle") == "1")
        val frames = Collections.synchronizedList(ArrayList<Pair<Long, Float>>())
        val thread = HandlerThread("frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            frames += System.nanoTime() to metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000f
        }
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val lines = ArrayList<String>()
        fun say(what: String) {
            val all = frames.toList().map { it.second }; frames.clear()
            val rest = all.drop(1)
            val sorted = rest.sorted()
            lines += "$what: first frame ${all.firstOrNull()?.toInt()} ms, then ${rest.size} frames, middle ${sorted.getOrNull(rest.size / 2)?.toInt()} ms, " +
                "90% under ${sorted.getOrNull(rest.size * 9 / 10)?.toInt()} ms, slowest ${sorted.lastOrNull()?.toInt()} ms, over 32 ms: ${rest.count { it > 32f }}"
            Log.i("CircleMotion", lines.last())
        }
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { it.enableEdgeToEdge(); it.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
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
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "motion.txt").writeText(lines.joinToString("\n") + "\n")
    }

    private companion object { const val ROUNDS = 5 }
}
