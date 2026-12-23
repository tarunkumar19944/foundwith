package app.foundwith.call

import android.app.role.RoleManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import app.foundwith.Features
import app.foundwith.core.Naming
import app.foundwith.core.PhoneNumbers
import app.foundwith.core.RingWords
import app.foundwith.core.Ringing
import app.foundwith.core.RingingCall
import app.foundwith.core.ShownName
import app.foundwith.data.SavedNumber
import app.foundwith.graph
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Caller ID (Y, 29 Nov 2026): while the phone rings, who is calling (their name, 22 Dec 2026) and who you
 * know has the number, before you pick up. The words are in [Ringing].
 *
 * Started by [WhoHasScreeningService] (when WhoHas is the phone's caller ID app; Android calls it the
 * moment a call from a number not in your contacts starts) and by the phone's "ringing" signal in
 * [CallEndedReceiver] (any ringing call, contacts too, when Phone is allowed). Shown as a small card
 * over the ringing screen when "Display over other apps" is allowed, else as a notification. It goes
 * when the call is answered or ends.
 */
object RingPopup {
    private const val TAG = "FoundWithRing"
    /** A phone rings 30 seconds for a mobile caller in India (TRAI), a little more elsewhere. */
    private const val RINGS_MS = 45_000L
    private val main = Handler(Looper.getMainLooper())
    private var shown: View? = null
    /** Which call the card is for (22 Dec 2026: never the one before, however late Android tells of it). */
    private val call = RingingCall()

    /** WhoHas holds the caller ID role (Android 10+). */
    fun isCallerId(context: Context): Boolean =
        Features.calls && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true

    fun canOverlay(context: Context): Boolean = Settings.canDrawOverlays(context)

    /**
     * Caller ID is fully on: the role (or Phone, where the call log permission makes Android give the number
     * with "ringing"), and the card over the ringing screen.
     */
    fun isReady(context: Context): Boolean =
        (isCallerId(context) || (Features.callLog && context.graph.book.hasPhonePermission())) && canOverlay(context)

    /**
     * The phone started ringing with [raw]: look up who has it and show the card. Twice for one call is once.
     * [alreadyRinging]: from the phone's "ringing" signal (else caller ID, which starts just before).
     */
    fun ringing(context: Context, raw: String?, alreadyRinging: Boolean = false): kotlinx.coroutines.Job? {
        val app = context.applicationContext
        val graph = app.graph
        val e164 = PhoneNumbers.normalise(raw) ?: return null
        if (!graph.auth.isSignedIn || !graph.store.ringCard) { Log.i(TAG, "ringing: off or signed out"); return null }
        // Without the call log version's permission question, the caller ID card is where the person agrees.
        if (!Features.callLog && !graph.book.seesCalls()) { Log.i(TAG, "ringing: not agreed yet"); return null }
        when (call.signal(e164, System.currentTimeMillis(), fromAndroid = alreadyRinging)) {
            RingingCall.Signal.SAME -> return null
            RingingCall.Signal.LATE -> { Log.i(TAG, "ringing: late word of the call before, ignored"); return null }
            RingingCall.Signal.NEW -> Unit
        }
        Log.i(TAG, "ringing: card for a call, overlay=${canOverlay(app)}, callerId=${isCallerId(app)}")
        show(app, e164, RingWords(null, Ringing.CHECKING))
        main.post { watchCallState(app) }
        return graph.scope.launch {
            // Your own contact's name needs no internet: it shows while the rest is looked up, and stays
            // when the lookup fails.
            val saved = runCatching { graph.book.contactFor(e164) }.getOrNull()
            val contact = Ringing.contact(saved?.shownName)
            if (contact != null && call.isFor(e164)) show(app, e164, RingWords(contact, Ringing.CHECKING))
            val words = try {
                withTimeout(6_000) { lookUp(app, e164, saved) }
            } catch (e: TimeoutCancellationException) {
                RingWords(contact, "Couldn't check in time", Ringing.AFTER_THE_CALL)
            } catch (e: Exception) {
                Log.w(TAG, "ring lookup failed", e)
                RingWords(contact, "Couldn't check this number", Ringing.AFTER_THE_CALL)
            }
            if (!call.isFor(e164)) return@launch                          // the call already ended
            Log.i(TAG, "ringing: answered, name from ${words.name?.source ?: "nobody"}")
            show(app, e164, words)
        }
    }

    /**
     * A late "ended" for the call before mustn't take a new card: the phone is ringing right now, or the
     * card is only seconds old (caller ID starts just before the phone rings). A real quick hang-up is
     * still caught at once by the call-state watch.
     */
    fun stillRinging(context: Context): Boolean =
        call.justStarted(System.currentTimeMillis()) || ringingNow(context)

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
        if (!context.graph.book.hasPhonePermission()) { watchSound(context); return }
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
     * Without the Phone permission Android doesn't tell when a call is picked up or ends, and the card stayed on
     * the screen for two minutes (24 Dec 2026, the emulator test). The sound tells, and needs no permission: the
     * phone rings, then it doesn't. On silent, or during another call, the sound says nothing: then the card
     * stays only as long as a phone rings.
     */
    private fun watchSound(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        (stateWatch as? Runnable)?.let { main.removeCallbacks(it) }          // another call: its own time
        val since = SystemClock.elapsedRealtime()
        val look = object : Runnable {
            override fun run() {
                if (stateWatch !== this) return
                if (audio.mode == AudioManager.MODE_RINGTONE) call.rung()
                else if (call.hasRung || SystemClock.elapsedRealtime() - since > RINGS_MS) { gone(context); return }
                main.postDelayed(this, 500)
            }
        }
        stateWatch = look
        main.post(look)
    }

    /**
     * Caller ID can start before the phone rings (Android asks WhoHas first), so "not ringing" counts
     * only after it has rung: answered or ended.
     */
    private fun changed(context: Context, state: Int) {
        if (state == android.telephony.TelephonyManager.CALL_STATE_RINGING) call.rung()
        else if (call.hasRung) gone(context)
    }

    private fun stopWatching(context: Context) {
        val watch = stateWatch ?: return
        stateWatch = null
        if (watch is Runnable) { main.removeCallbacks(watch); return }
        val tm = context.getSystemService(android.telephony.TelephonyManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && watch is android.telephony.TelephonyCallback) tm.unregisterTelephonyCallback(watch)
            else @Suppress("DEPRECATION") if (watch is android.telephony.PhoneStateListener)
                tm.listen(watch, android.telephony.PhoneStateListener.LISTEN_NONE)
        }
    }

    /** The call was answered or ended. */
    fun gone(context: Context) {
        call.ended()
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

    /** For the caller ID test: the name on the card with its tag ("Bala Test their own name"), or null. */
    @androidx.annotation.VisibleForTesting
    fun cardName(): String? = shown?.findViewWithTag<TextView>("name")?.takeIf { it.visibility == View.VISIBLE }
        ?.text?.toString()?.replace('\u00A0', ' ')?.replace(Regex(" +"), " ")

    private suspend fun lookUp(context: Context, e164: String, saved: SavedNumber?): RingWords {
        val graph = context.graph
        val result = graph.api.lookup(e164, "call")
        graph.lookups[e164] = result
        val known = result.known.map { holder ->
            val label = holder.contactRef?.let { graph.store.index().byRef[it] }
            Naming.person(label?.name, holder.name, label?.e164)
        }.filterNot { Naming.looksLikeNumber(it) }
        return Ringing.words(contactName = saved?.shownName, saved = saved != null, ownerName = result.name,
            popularName = result.popularName, known = known, total = result.total, lowerBound = result.totalIsLowerBound,
            hidden = result.hidden || result.takenOut)
    }

    private fun note(context: Context, e164: String, words: RingWords) = context.graph.notifier.postRinging(e164,
        words.noteTitle, if (words.name == null) words.line else words.title, more = words.line.takeIf { words.name != null })

    private fun show(context: Context, e164: String, words: RingWords) {
        if (!canOverlay(context)) {
            Log.i(TAG, "show: as a notification (can post: ${context.graph.notifier.canPost()})")
            note(context, e164, words)
            return
        }
        main.post {
            if (!call.isFor(e164)) return@post                           // it ended just now: no card after that
            runCatching {
                val wm = context.getSystemService(WindowManager::class.java)
                val existing = shown
                if (existing != null) {
                    fill(existing, e164, words, Colours(context))
                    return@runCatching
                }
                val view = card(context, e164, words)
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
            }.onFailure { Log.w(TAG, "couldn't show the ringing card", it); note(context, e164, words) }
        }
    }

    private class Colours(context: Context) {
        private val night = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bg = if (night) Color.rgb(0x26, 0x2A, 0x30) else Color.WHITE
        val fg = if (night) Color.rgb(0xEE, 0xEE, 0xEE) else Color.rgb(0x1B, 0x1B, 0x1F)
        val muted = if (night) Color.rgb(0xB0, 0xB4, 0xBA) else Color.rgb(0x5F, 0x63, 0x68)
        val blue = if (night) Color.rgb(0x5A, 0xA2, 0xFF) else Color.rgb(0x1A, 0x5F, 0xD8)
    }

    /** The card: plain Android views, as it sits over another app's screen. */
    @androidx.annotation.VisibleForTesting
    fun card(context: Context, e164: String, words: RingWords): View {
        val c = Colours(context)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 12), dp(context, 12), dp(context, 14))
            background = GradientDrawable().apply { setColor(c.bg); cornerRadius = dp(context, 18).toFloat() }
            elevation = dp(context, 8).toFloat()
        }
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(context).apply {
            tag = "number"; setTextColor(c.blue); textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(TextView(context).apply {
            text = "✕"; setTextColor(c.muted); textSize = 18f; contentDescription = "Close"
            setPadding(dp(context, 12), dp(context, 4), dp(context, 6), dp(context, 4))
            setOnClickListener { gone(context) }
        })
        box.addView(top)
        box.addView(TextView(context).apply {
            tag = "name"; setTextColor(c.fg); setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(context, 2), 0, 0)
        })
        box.addView(TextView(context).apply {
            tag = "title"; setTextColor(c.fg); setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, dp(context, 4), 0, 0)
        })
        box.addView(TextView(context).apply {
            tag = "line"; setTextColor(c.muted); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setPadding(0, dp(context, 1), 0, 0)
        })
        fill(box, e164, words, c)
        return LinearLayout(context).apply {
            setPadding(dp(context, 12), 0, dp(context, 12), 0)
            addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /**
     * Puts [words] on a card that is made or already showing (a second call can come while the first one rings:
     * then the number changes too). The caller's name, when there is one, comes first.
     */
    private fun fill(card: View, e164: String, words: RingWords, c: Colours) {
        card.findViewWithTag<TextView>("number").text = "WhoHas · ${PhoneNumbers.display(e164)}"
        card.findViewWithTag<TextView>("name").apply {
            text = words.name?.let { named(it, c.muted) } ?: ""
            visibility = if (words.name == null) View.GONE else View.VISIBLE
        }
        card.findViewWithTag<TextView>("title").apply {
            text = words.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (words.name == null) 17f else 15f)
        }
        card.findViewWithTag<TextView>("line").apply {
            text = words.line.orEmpty()
            visibility = if (words.line == null) View.GONE else View.VISIBLE
        }
    }

    /** "Ravi Kumar" in bold, then "their own name" small and grey. The tag stays in one piece: after a long name it goes under it. */
    private fun named(name: ShownName, muted: Int): CharSequence = SpannableStringBuilder().apply {
        fun add(text: String, vararg spans: Any) {
            val from = length
            append(text)
            for (span in spans) setSpan(span, from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        add(name.text, StyleSpan(android.graphics.Typeface.BOLD))
        name.tag?.let {
            append("  ")
            add(it.replace(' ', '\u00A0'), RelativeSizeSpan(0.65f), ForegroundColorSpan(muted))
        }
    }

    private fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()
}
