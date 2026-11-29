package app.foundwith.call

import android.app.role.RoleManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import app.foundwith.BuildConfig
import app.foundwith.core.HolderText
import app.foundwith.core.Levels
import app.foundwith.core.Naming
import app.foundwith.core.PhoneNumbers
import app.foundwith.graph
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Caller ID (Y, 29 Nov 2026): while the phone rings, who you know has the number, before you pick up.
 *
 * Started by [WhoHasScreeningService] (when WhoHas is the phone's caller ID app; Android calls it the
 * moment a call from a number not in your contacts starts) and by the phone's "ringing" signal in
 * [CallEndedReceiver] (any ringing call, contacts too, when Phone is allowed). Shown as a small card
 * over the ringing screen when "Display over other apps" is allowed, else as a notification. It goes
 * when the call is answered or ends.
 */
object RingPopup {
    private const val TAG = "FoundWithRing"
    private val main = Handler(Looper.getMainLooper())
    private var shown: View? = null
    private var shownNumber: String? = null
    private var shownAt = 0L

    /** WhoHas holds the caller ID role (Android 10+). */
    fun isCallerId(context: Context): Boolean =
        BuildConfig.CALL_LOG && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true

    fun canOverlay(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** Caller ID is fully on: the role (or Phone), and the card over the ringing screen. */
    fun isReady(context: Context): Boolean = (isCallerId(context) || context.graph.book.hasPhonePermission()) && canOverlay(context)

    /** The phone started ringing with [raw]: look up who has it and show the card. Twice for one call is once. */
    /** [alreadyRinging]: from the phone's "ringing" signal (else caller ID, which starts just before). */
    fun ringing(context: Context, raw: String?, alreadyRinging: Boolean = false): kotlinx.coroutines.Job? {
        val app = context.applicationContext
        val graph = app.graph
        val e164 = PhoneNumbers.normalise(raw) ?: return null
        if (!graph.auth.isSignedIn || !graph.store.ringCard) { Log.i(TAG, "ringing: off or signed out"); return null }
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (shownNumber == e164 && now - shownAt < 60_000) { if (alreadyRinging) sawRinging = true; return null }
            shownNumber = e164; shownAt = now
            sawRinging = alreadyRinging
        }
        Log.i(TAG, "ringing: card for a call, overlay=${canOverlay(app)}, callerId=${isCallerId(app)}")
        show(app, e164, "Checking who you know has it…", null)
        main.post { watchCallState(app) }
        return graph.scope.launch {
            val text = try {
                withTimeout(6_000) { words(app, e164) }
            } catch (e: TimeoutCancellationException) {
                Words("Couldn't check in time", "WhoHas will tell you after the call")
            } catch (e: Exception) {
                Log.w(TAG, "ring lookup failed", e)
                Words("Couldn't check this number", "WhoHas will tell you after the call")
            }
            synchronized(this@RingPopup) { if (shownNumber != e164) return@launch }   // the call already ended
            show(app, e164, text.title, text.line)
        }
    }

    /**
     * A late "ended" for the call before mustn't take a new card: the phone is ringing right now, or the
     * card is only seconds old (caller ID starts just before the phone rings). A real quick hang-up is
     * still caught at once by the call-state watch.
     */
    fun stillRinging(context: Context): Boolean =
        (shownNumber != null && !sawRinging && System.currentTimeMillis() - shownAt < 5_000) || ringingNow(context)

    private fun ringingNow(context: Context): Boolean = runCatching {
        @Suppress("DEPRECATION", "MissingPermission")
        context.getSystemService(android.telephony.TelephonyManager::class.java).callState ==
            android.telephony.TelephonyManager.CALL_STATE_RINGING
    }.getOrDefault(false)

    /**
     * While a card is up, the phone's call state straight from Android: "answered" and "ended" come
     * at once this way, where the broadcast can come many seconds late (29 Nov 2026, Android 13 test).
     */
    private var stateWatch: Any? = null

    private fun watchCallState(context: Context) {
        if (stateWatch != null) return
        val tm = context.getSystemService(android.telephony.TelephonyManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : android.telephony.TelephonyCallback(), android.telephony.TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) = changed(context, state)
                }
                @Suppress("MissingPermission")
                tm.registerTelephonyCallback(context.mainExecutor, cb)
                stateWatch = cb
            } else {
                @Suppress("DEPRECATION")
                val listener = object : android.telephony.PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) = changed(context, state)
                }
                @Suppress("DEPRECATION")
                tm.listen(listener, android.telephony.PhoneStateListener.LISTEN_CALL_STATE)
                stateWatch = listener
            }
        }.onFailure { Log.w(TAG, "can't watch the call state", it) }
    }

    /**
     * Caller ID can start before the phone rings (Android asks WhoHas first), so "not ringing" counts
     * only after it has rung: answered or ended.
     */
    @Volatile private var sawRinging = false

    private fun changed(context: Context, state: Int) {
        if (state == android.telephony.TelephonyManager.CALL_STATE_RINGING) sawRinging = true
        else if (sawRinging) gone(context)
    }

    private fun stopWatching(context: Context) {
        val watch = stateWatch ?: return
        stateWatch = null
        val tm = context.getSystemService(android.telephony.TelephonyManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && watch is android.telephony.TelephonyCallback) tm.unregisterTelephonyCallback(watch)
            else @Suppress("DEPRECATION") if (watch is android.telephony.PhoneStateListener)
                tm.listen(watch, android.telephony.PhoneStateListener.LISTEN_NONE)
        }
    }

    /** The call was answered or ended. */
    fun gone(context: Context) {
        synchronized(this) { shownNumber = null; sawRinging = false }
        main.post {
            shown?.let { v -> runCatching { (context.applicationContext.getSystemService(WindowManager::class.java)).removeView(v) } }
            shown = null
            stopWatching(context.applicationContext)
        }
        context.graph.notifier.cancelRinging()
    }

    /** For the caller ID test: what the card over the ringing screen says now (title, line), or null. */
    @androidx.annotation.VisibleForTesting
    fun cardText(): Pair<String, String?>? {
        val v = shown ?: return null
        val title = v.findViewWithTag<TextView>("title")?.text?.toString() ?: return null
        val line = v.findViewWithTag<TextView>("line")?.takeIf { it.visibility == View.VISIBLE }?.text?.toString()
        return title to line
    }

    private data class Words(val title: String, val line: String?)

    private suspend fun words(context: Context, e164: String): Words {
        val graph = context.graph
        val result = graph.api.lookup(e164, "call")
        graph.lookups[e164] = result
        if (result.hidden || result.takenOut) return Words("WhoHas can't show this number", null)
        val names = result.known.map { holder ->
            val label = holder.contactRef?.let { graph.store.index().byRef[it] }
            Naming.person(label?.name, holder.name, label?.e164)
        }.filterNot { Naming.looksLikeNumber(it) }
        val saved = runCatching { graph.book.contactFor(e164) }.getOrNull() != null
        val level = Levels.of(result.total, result.totalIsLowerBound).label
        return when {
            names.isNotEmpty() -> Words(HolderText.knownTo(names, result.total, result.totalIsLowerBound),
                "${HolderText.count(result.total, result.totalIsLowerBound)} on WhoHas · $level")
            result.total > 0 -> Words("None of your people have this number",
                "${HolderText.count(result.total, result.totalIsLowerBound)} on WhoHas " +
                    (if (result.total == 1 && !result.totalIsLowerBound) "has" else "have") + " it · $level")
            saved -> Words("No one else on WhoHas has this number", null)
            else -> Words("None of your people have this number", "Be careful if they ask for money or an OTP")
        }
    }

    private fun show(context: Context, e164: String, title: String, line: String?) {
        if (!canOverlay(context)) {
            Log.i(TAG, "show: as a notification (can post: ${context.graph.notifier.canPost()})")
            context.graph.notifier.postRinging(e164, title, line)
            return
        }
        main.post {
            runCatching {
                val wm = context.getSystemService(WindowManager::class.java)
                val existing = shown
                if (existing != null) {
                    (existing.findViewWithTag<TextView>("title")).text = title
                    existing.findViewWithTag<TextView>("line").apply { text = line.orEmpty(); visibility = if (line == null) View.GONE else View.VISIBLE }
                    return@runCatching
                }
                val view = card(context, e164, title, line)
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    // The middle of the screen: clear of the incoming-call banner at the top (unlocked)
                    // and of Answer / Decline at the bottom (locked), on every phone (29 Nov 2026).
                    gravity = Gravity.TOP; y = (context.resources.displayMetrics.heightPixels * 0.36f).toInt()
                }
                wm.addView(view, params)
                shown = view
                // Never stuck: if no "answered" or "ended" comes, the card goes by itself.
                main.postDelayed({ if (shown === view) gone(context) }, 120_000)
            }.onFailure { Log.w(TAG, "couldn't show the ringing card", it); context.graph.notifier.postRinging(e164, title, line) }
        }
    }

    /** The card: plain Android views, as it sits over another app's screen. */
    private fun card(context: Context, e164: String, title: String, line: String?): View {
        val night = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bg = if (night) Color.rgb(0x26, 0x2A, 0x30) else Color.WHITE
        val fg = if (night) Color.rgb(0xEE, 0xEE, 0xEE) else Color.rgb(0x1B, 0x1B, 0x1F)
        val muted = if (night) Color.rgb(0xB0, 0xB4, 0xBA) else Color.rgb(0x5F, 0x63, 0x68)
        val blue = Color.rgb(0x1A, 0x5F, 0xD8)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 12), dp(context, 12), dp(context, 14))
            background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(context, 18).toFloat() }
            elevation = dp(context, 8).toFloat()
        }
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(context).apply {
            text = "WhoHas · ${PhoneNumbers.display(e164)}"; setTextColor(blue); textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(TextView(context).apply {
            text = "✕"; setTextColor(muted); textSize = 18f; contentDescription = "Close"
            setPadding(dp(context, 12), dp(context, 4), dp(context, 6), dp(context, 4))
            setOnClickListener { gone(context) }
        })
        box.addView(top)
        box.addView(TextView(context).apply {
            tag = "title"; text = title; setTextColor(fg); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, dp(context, 4), 0, 0)
        })
        box.addView(TextView(context).apply {
            tag = "line"; text = line.orEmpty(); setTextColor(muted); textSize = 14f
            visibility = if (line == null) View.GONE else View.VISIBLE
        })
        return LinearLayout(context).apply {
            setPadding(dp(context, 12), 0, dp(context, 12), 0)
            addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()
}
