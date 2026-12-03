package app.foundwith

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import kotlin.concurrent.thread

/**
 * Device-test helper (3 Dec 2026): says what keeps the app's main thread busy, so a screen that
 * stays on "Opening WhoHas…" can be traced to its cause. Logs under FoundWithSlow:
 *  - every main-thread step of 200 ms or more, with what it was;
 *  - the main thread's stack while a step is still running after 400 ms (then every second);
 *  - frames of 100 ms or more, split into their parts (compose runs in "animation").
 */
object MainThreadWatch {
    private const val TAG = "FoundWithSlow"
    @Volatile private var since = 0L
    @Volatile private var what = ""
    @Volatile private var installed = false

    fun install() {
        if (installed) return
        installed = true
        val main = Looper.getMainLooper()
        main.setMessageLogging { line ->
            if (line.startsWith(">>>>> Dispatching")) {
                what = line
                since = SystemClock.uptimeMillis()
            } else if (line.startsWith("<<<<< Finished")) {
                val took = SystemClock.uptimeMillis() - since
                since = 0L
                if (took >= 200) Log.w(TAG, "main thread busy $took ms: ${what.take(220)}")
            }
        }
        thread(isDaemon = true, name = "fw-main-watch") {
            var dumpedFor = 0L
            var dumps = 0
            while (true) {
                Thread.sleep(200)
                val started = since
                if (started == 0L) continue
                val running = SystemClock.uptimeMillis() - started
                if (started != dumpedFor) { dumpedFor = started; dumps = 0 }
                if (running >= 400 + dumps * 1_000L && dumps < 6) {
                    dumps++
                    val stack = main.thread.stackTrace.take(40).joinToString("\n    at ")
                    Log.w(TAG, "main thread still busy after $running ms: ${what.take(160)}\n    at $stack")
                }
            }
        }
    }

    /** Logs slow frames of [activity] until [stopFrames]. Android 7+. */
    fun watchFrames(activity: Activity): Any? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        val handlerThread = HandlerThread("fw-frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000
            if (total >= 100) {
                fun ms(id: Int) = metrics.getMetric(id) / 1_000_000
                Log.w(TAG, "frame took $total ms: waiting ${ms(FrameMetrics.UNKNOWN_DELAY_DURATION)}, " +
                    "input ${ms(FrameMetrics.INPUT_HANDLING_DURATION)}, " +
                    "animation/compose ${ms(FrameMetrics.ANIMATION_DURATION)}, " +
                    "measure ${ms(FrameMetrics.LAYOUT_MEASURE_DURATION)}, draw ${ms(FrameMetrics.DRAW_DURATION)}, " +
                    "sync ${ms(FrameMetrics.SYNC_DURATION)}, gpu ${ms(FrameMetrics.COMMAND_ISSUE_DURATION) + ms(FrameMetrics.SWAP_BUFFERS_DURATION)}" +
                    (if (dropped > 0) ", $dropped reports dropped" else ""))
            }
        }
        activity.runOnUiThread { activity.window.addOnFrameMetricsAvailableListener(listener, Handler(handlerThread.looper)) }
        return listener to handlerThread
    }

    fun stopFrames(activity: Activity, watch: Any?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || watch == null) return
        @Suppress("UNCHECKED_CAST")
        val pair = watch as Pair<Window.OnFrameMetricsAvailableListener, HandlerThread>
        val (listener, handlerThread) = pair
        activity.runOnUiThread {
            runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
            handlerThread.quitSafely()
        }
    }
}
