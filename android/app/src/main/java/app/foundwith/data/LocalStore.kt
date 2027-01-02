package app.foundwith.data

import android.content.Context
import app.foundwith.core.CallSwitch
import app.foundwith.core.ChangeLog
import app.foundwith.core.CountChange
import app.foundwith.core.KnownGain
import app.foundwith.core.HealthDay
import app.foundwith.core.HeldBack
import app.foundwith.core.OwnCall
import app.foundwith.core.PhoneNow
import app.foundwith.core.Snapshot
import app.foundwith.core.ToldCall
import app.foundwith.core.ToldCalls
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The last cards loaded, so Home and the incoming-call panel can show something instantly. */
@Serializable
data class CachedCards(
    @SerialName("saved_at") val savedAt: Long,
    @SerialName("total_cards") val totalCards: Int,
    val cards: List<Card>,
    /** The viewer's own number. */
    val mine: Card? = null,
    val circle: Circle? = null,
    /** False until the person allows WhoHas to use their phone. */
    @SerialName("taking_part") val takingPart: Boolean = true,
)

@Serializable
private data class ChangeFile(
    val baseline: Map<String, Int> = emptyMap(),
    val changes: List<ChangeRow> = emptyList(),
    val members: List<String>? = null,
    val joined: Map<String, Long> = emptyMap(),
    val known: Map<String, List<String>>? = null,
    val gains: List<GainRow> = emptyList(),
    @SerialName("link_refs") val linkRefs: List<String>? = null,
    val linked: Map<String, Long> = emptyMap(),
    val tracked: List<String>? = null,
    @SerialName("checked_at") val checkedAt: Long = 0L,
    val contacts: List<String>? = null,
    val saved: Map<String, Long> = emptyMap(),
)

@Serializable
private data class GainRow(val ref: String, val ids: List<String>, val at: Long)

@Serializable
private data class ChangeRow(val ref: String, val before: Int, val now: Int, val at: Long)

@Serializable
private data class CallsFile(
    /** Call log ids already handled after a call, newest last. */
    val handled: List<Long> = emptyList(),
    /** When calls were only reached after the hour was up: the phone is stopping the app. */
    @SerialName("late_at") val lateAt: List<Long> = emptyList(),
    val health: HealthRow? = null,
)

@Serializable
private data class HealthRow(val day: String, val seen: Int, val checked: Int, val in10: Int = 0, val in60: Int = 0)

/** A call that was told about as it started ([ToldCall]). */
@Serializable
private data class ToldRow(
    val number: String,
    val at: Long,
    val out: Boolean = false,
    val who: String = "",
    val saved: Boolean = false,
    val text: String = "",
    @SerialName("new") val isNew: Boolean = false,
    val nobody: Boolean = false,
)

/** A call WhoHas saw itself ([OwnCall]). */
@Serializable
private data class OwnCallRow(
    val id: Long,
    val number: String? = null,
    val out: Boolean = false,
    val at: Long,
    val picked: Long? = null,
    val ended: Long? = null,
    val unsure: Boolean = false,
)

/** What the viewer calls a number, for the cards. */
@Serializable
data class NumberLabel(val e164: String, val name: String? = null)

/**
 * Maps between the server's references and the viewer's own numbers. Built from sync replies
 * and the phone's contacts; never leaves the phone.
 */
@Serializable
data class NumberIndex(
    @SerialName("by_ref") val byRef: Map<String, NumberLabel> = emptyMap(),
    @SerialName("ref_by_e164") val refByE164: Map<String, String> = emptyMap(),
)

@Serializable
private data class SnapshotFile(val contacts: List<String> = emptyList(), @SerialName("call_log") val callLog: List<String> = emptyList())

@Serializable
private data class HeldFile(
    val contacts: List<String> = emptyList(),
    @SerialName("call_log") val callLog: List<String> = emptyList(),
    val until: Long = 0L,
)

/**
 * Everything the app keeps on the phone, in its private storage (excluded from backups).
 * Small settings live in SharedPreferences; cards, labels and the sync snapshot in JSON files
 * written atomically.
 */
/** A lookup kept for a call's card, with when it was made. */
@Serializable
data class SavedLookup(val at: Long, val result: LookupResult)

class LocalStore(context: Context) {
    private val dir = File(context.filesDir, "foundwith").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("foundwith", Context.MODE_PRIVATE)
    /** About how this copy of the app was installed. Kept through sign-out, unlike [prefs]. */
    private val install = context.getSharedPreferences("foundwith_install", Context.MODE_PRIVATE)
    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val lock = Mutex()

    @Volatile private var cards: CachedCards? = null
    @Volatile private var index: NumberIndex? = null
    @Volatile private var ownCalls: List<OwnCall>? = null
    private val ownCallsLock = Mutex()

    var devPhone: String?
        get() = prefs.getString("dev_phone", null)
        set(value) { prefs.edit().putString("dev_phone", value).apply() }

    /**
     * A random key put in WhoHas's own "open this number" notifications. MainActivity is exported (it's
     * the launcher), so it opens a number only when the key matches: another app can't make it look
     * numbers up and use the person's daily searches.
     */
    val openKey: String
        get() = prefs.getString("open_key", null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString("open_key", it).apply()
        }

    /** Whether the person has sync on, as last seen from the server (used before the first network call). */
    var syncEnabledHint: Boolean
        get() = prefs.getBoolean("sync_enabled", false)
        // The answer about contacts so far is written down with it: turning on caller ID alone is no yes to contacts.
        set(value) { prefs.edit().putBoolean("contacts_agreed", contactsAgreed).putBoolean("sync_enabled", value).apply() }

    /**
     * Allow contacts was tapped, on the card that says what is sent (28 Dec 2026). Android's permission alone isn't
     * that yes: it can be left from the app that had this listing before WhoHas, or from an account that was deleted.
     * Not written yet: WhoHas is older than that day here, and whoever takes part said yes with the same button.
     */
    var contactsAgreed: Boolean
        get() = prefs.getBoolean("contacts_agreed", syncEnabledHint)
        set(value) { prefs.edit().putBoolean("contacts_agreed", value).apply() }

    /** "everyone" or "known", from the profile: decides what the consent screen says. */
    var visibility: String
        get() = prefs.getString("visibility", "known") ?: "known"
        set(value) { prefs.edit().putString("visibility", value).apply() }

    /** Whether Google Play has been asked which invite link, if any, the app was installed from. */
    var referrerChecked: Boolean
        get() = install.getBoolean("referrer_checked", false)
        set(value) { install.edit().putBoolean("referrer_checked", value).apply() }

    /** An invite code from the install link, waiting to be redeemed once the person has signed up. */
    var pendingInvite: String?
        get() = install.getString("pending_invite", null)
        set(value) { install.edit().putString("pending_invite", value).apply() }

    /** When the first upload after signing in finished (1 Dec 2026): looks before it can't tell real "0 -> N" news. */
    var firstUploadAt: Long
        get() = prefs.getLong("first_upload", 0L)
        set(value) { prefs.edit().putLong("first_upload", value).apply() }

    var lastFullSyncAt: Long
        get() = prefs.getLong("last_full_sync", 0L)
        set(value) { prefs.edit().putLong("last_full_sync", value).apply() }

    /** When the person last had Home open: Updates since then get a green dot. */
    var lastOpenedAt: Long
        get() = prefs.getLong("last_opened", 0L)
        set(value) { prefs.edit().putLong("last_opened", value).apply() }

    /**
     * When the person last looked at Updates (22 Nov 2026): newer updates count on the Updates tab's
     * badge and get a dot. Before this existed, the last time the app was left stood in for it.
     */
    /** When the Call log and Contacts tabs were last opened (30 Nov 2026): opening a tab clears its red count. */
    var callsTabSeenAt: Long
        get() = prefs.getLong("calls_tab_seen", 0L)
        set(value) { prefs.edit().putLong("calls_tab_seen", value).apply() }
    var contactsTabSeenAt: Long
        get() = prefs.getLong("contacts_tab_seen", 0L)
        set(value) { prefs.edit().putLong("contacts_tab_seen", value).apply() }

    /**
     * "new" or "returning", decided the first time the account is seen after signing in (30 Nov 2026):
     * new if it had never shared contacts. Only a new account gets the red total on Updates.
     */
    var accountKind: String?
        get() = prefs.getString("account_kind", null)
        set(value) { prefs.edit().putString("account_kind", value).apply() }

    /** Updates was opened at least once since signing in (30 Nov 2026): before that, its red count is the total. */
    val updatesEverOpened: Boolean get() = prefs.getLong("updates_seen", 0L) > 0L

    var updatesSeenAt: Long
        get() = prefs.getLong("updates_seen", 0L).takeIf { it > 0 } ?: lastOpenedAt
        set(value) { prefs.edit().putLong("updates_seen", value).apply() }

    /**
     * When each number's card was last opened (E.164 -> millis, 23 Nov 2026): a change older than
     * that is no longer marked new anywhere. Kept for 8 days, at most 500 numbers.
     */
    fun seenNumbers(): Map<String, Long> = prefs.getStringSet("seen_numbers", emptySet()).orEmpty().mapNotNull { entry ->
        val (number, at) = entry.split('@').takeIf { it.size == 2 } ?: return@mapNotNull null
        at.toLongOrNull()?.let { number to it }
    }.toMap()

    fun markSeen(e164: String, at: Long = System.currentTimeMillis()): Map<String, Long> {
        val kept = seenNumbers().filterKeys { it != e164 }.filterValues { at - it < 8L * 24 * 3600_000 }
            .entries.sortedByDescending { it.value }.take(499).associate { it.key to it.value } + (e164 to at)
        prefs.edit().putStringSet("seen_numbers", kept.map { "${it.key}@${it.value}" }.toSet()).apply()
        return kept
    }

    /** When each number was last told from the Tell card or the Invite page (E.164 -> millis). */
    fun toldAt(): Map<String, Long> = prefs.getStringSet("told", emptySet()).orEmpty().mapNotNull { entry ->
        val (number, at) = entry.split('@').takeIf { it.size == 2 } ?: return@mapNotNull null
        at.toLongOrNull()?.let { number to it }
    }.toMap()

    fun markTold(e164: String, at: Long = System.currentTimeMillis()) {
        val kept = toldAt().filterKeys { it != e164 }.filterValues { at - it < 90L * 24 * 3600_000 }
        prefs.edit().putStringSet("told", (kept + (e164 to at)).map { "${it.key}@${it.value}" }.toSet()).apply()
    }

    /** The number rules (PhoneNumbers.RULES) this phone last sent its numbers under. */
    var numberRules: Int
        get() = prefs.getInt("number_rules", 1)
        set(value) { prefs.edit().putInt("number_rules", value).apply() }

    /** When the phone last rebuilt its map of the person's numbers because a card named someone it couldn't place. */
    var indexRepairedAt: Long
        get() = prefs.getLong("index_repaired", 0L)
        set(value) { prefs.edit().putLong("index_repaired", value).apply() }

    /** When the person tapped Hide on the Tell card (it stays away for 7 days). */
    var tellHiddenAt: Long
        get() = prefs.getLong("tell_hidden", 0L)
        set(value) { prefs.edit().putLong("tell_hidden", value).apply() }

    /** The "Turn on notifications" card was answered or put off with Later. */
    var notifAsked: Boolean
        get() = prefs.getBoolean("notif_asked", false)
        set(value) { prefs.edit().putBoolean("notif_asked", value).apply() }

    /** Whether names have shown on Home at least once: the name and notification cards wait for it. */
    var firstNamesSeen: Boolean
        get() = prefs.getBoolean("first_names_seen", false)
        set(value) { prefs.edit().putBoolean("first_names_seen", value).apply() }

    /** The one-time "Add your name" card has been answered or dismissed. */
    var nameAsked: Boolean
        get() = prefs.getBoolean("name_asked", false)
        set(value) { prefs.edit().putBoolean("name_asked", value).apply() }

    /** "Not now" on the first Allow contacts card (28 Dec 2026): the tabs open, and the card waits on the Contacts tab. */
    var contactsLater: Boolean
        get() = prefs.getBoolean("contacts_later", false)
        set(value) { prefs.edit().putBoolean("contacts_later", value).apply() }

    /** How many times Android's permission question was answered "no": after two, Android stops asking. */
    fun denials(permission: String): Int = prefs.getInt("denied_$permission", 0)
    fun addDenial(permission: String) = prefs.edit().putInt("denied_$permission", denials(permission) + 1).apply()
    fun clearDenials(permission: String) = prefs.edit().remove("denied_$permission").apply()

    /** Notification switches (22 Nov 2026), all on by default. */
    var notifyUnknownCalls: Boolean
        get() = prefs.getBoolean("n_unknown_calls", true)
        set(value) { prefs.edit().putBoolean("n_unknown_calls", value).apply() }
    var notifyOtherCalls: Boolean
        get() = prefs.getBoolean("n_other_calls", true)
        set(value) { prefs.edit().putBoolean("n_other_calls", value).apply() }
    /** The full version (2 Jan 2027): "Your calls count too" was turned off in Settings. See [DeviceBook.callsCount]. */
    var callsOff: Boolean
        get() = prefs.getBoolean("calls_off", false)
        set(value) { prefs.edit().putBoolean("calls_off", value).apply() }
    /** What the server knows about it ([DeviceBook.callsCount]), sent with the whole phone. */
    var callsCountSent: Boolean?
        get() = answer("calls_count_sent")
        set(value) = keepAnswer("calls_count_sent", value)
    /** What the counts on this phone follow: until it is the same, a count that jumps is no news. */
    var callsCountSeen: Boolean?
        get() = answer("calls_named_seen")           // a new name when people from the call log became people you know: that is no news either
        set(value) = keepAnswer("calls_named_seen", value)

    private fun answer(key: String): Boolean? = if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    private fun keepAnswer(key: String, value: Boolean?) =
        prefs.edit().apply { if (value == null) remove(key) else putBoolean(key, value) }.apply()

    /** All three call switches off: nothing will be shown, so nothing is looked up (no network, no battery). */
    val tellsCalls: Boolean get() = notifyUnknownCalls || notifyOtherCalls || notifyEveryCall

    /** In the version that tells as a call starts, every call belongs to one of the three switches. */
    fun wants(switch: CallSwitch): Boolean = when (switch) {
        CallSwitch.UNKNOWN -> notifyUnknownCalls
        CallSwitch.OTHER -> notifyOtherCalls
        CallSwitch.NOBODY -> notifyEveryCall
    }

    /**
     * Calls WhoHas had an answer for (30 Nov 2026), for asking permissions when they're needed: the
     * latest one's known name and time (for "Your 4:10 pm caller is known to Priya"), and how many.
     */
    fun foundCaller(knownName: String?, at: Long) {
        prefs.edit().putInt("found_callers", prefs.getInt("found_callers", 0) + 1)
            .putString("found_name", knownName).putLong("found_at", at).apply()
    }
    val foundCallers: Int get() = prefs.getInt("found_callers", 0)
    val foundName: String? get() = prefs.getString("found_name", null)
    val foundAt: Long get() = prefs.getLong("found_at", 0L)

    /** A banner the person closed comes back after a week, at most twice (30 Nov 2026). */
    fun bannerShows(key: String, now: Long = System.currentTimeMillis()): Boolean {
        val closes = prefs.getInt("banner_${key}_closes", 0)
        val at = prefs.getLong("banner_${key}_closed_at", 0L)
        return closes == 0 || (closes < 2 && now - at > 7 * 24 * 3_600_000L)
    }
    fun closeBanner(key: String, now: Long = System.currentTimeMillis()) {
        prefs.edit().putInt("banner_${key}_closes", prefs.getInt("banner_${key}_closes", 0) + 1)
            .putLong("banner_${key}_closed_at", now).apply()
    }

    /** The wrong "0 -> 2" changes for call-log numbers (1.0.83-1.0.86) were cleared once. */
    var zeroChangesCleared: Boolean
        get() = prefs.getBoolean("zero_changes_cleared", false)
        set(value) { prefs.edit().putBoolean("zero_changes_cleared", value).apply() }

    /**
     * The automatic tests are driving this phone (22 Dec 2026): set by the test that signs in, and only looked
     * at in debug builds. A person using a test number by hand is an ordinary account.
     */
    var testRun: Boolean
        get() = prefs.getBoolean("test_run", false)
        set(value) { prefs.edit().putBoolean("test_run", value).commit() }

    /** Caller ID: the card while the phone rings (29 Nov 2026). On unless switched off in Settings. */
    var ringCard: Boolean
        get() = prefs.getBoolean("ring_card", true)
        set(value) { prefs.edit().putBoolean("ring_card", value).apply() }
    /** The "See who knows the caller while it rings" banner was closed. */
    var callerIdBannerClosed: Boolean
        get() = prefs.getBoolean("caller_id_banner_closed", false)
        set(value) { prefs.edit().putBoolean("caller_id_banner_closed", value).apply() }
    /** The "Get call notifications right after the call" banner was closed. */
    var phoneBannerClosed: Boolean
        get() = prefs.getBoolean("phone_banner_closed", false)
        set(value) { prefs.edit().putBoolean("phone_banner_closed", value).apply() }
    /** The app's install/update time at the last call check: calls late around an update don't count. */
    var checkedUpdateAt: Long
        get() = prefs.getLong("checked_update_at", 0L)
        set(value) { prefs.edit().putLong("checked_update_at", value).apply() }
    /** "Tell me after every call" (Y, 24 Nov 2026): calls with nothing new arrive quietly too. */
    var notifyEveryCall: Boolean
        get() = prefs.getBoolean("n_every_call", true)
        set(value) { prefs.edit().putBoolean("n_every_call", value).apply() }
    var notifyChanges: Boolean
        get() = prefs.getBoolean("n_changes", true)
        set(value) { prefs.edit().putBoolean("n_changes", value).apply() }
    var notifyJoined: Boolean
        get() = prefs.getBoolean("n_joined", true)
        set(value) { prefs.edit().putBoolean("n_joined", value).apply() }
    var notifyLevel: Boolean
        get() = prefs.getBoolean("n_level", true)
        set(value) { prefs.edit().putBoolean("n_level", value).apply() }

    /** The highest level already told about (0 not popular, 1 popular, 2 highly popular); -1 until first seen. */
    var levelAnnounced: Int
        get() = prefs.getInt("level_announced", -1)
        set(value) { prefs.edit().putInt("level_announced", value).apply() }
    /** When a new level was reached: Updates shows "You're Popular now" at the top for one day. */
    var levelReachedAt: Long
        get() = prefs.getLong("level_reached_at", 0L)
        set(value) { prefs.edit().putLong("level_reached_at", value).apply() }
    fun levelReachedRecently(now: Long): Boolean = now - levelReachedAt in 0 until 24 * 60 * 60 * 1000L

    var levelNudgedAt: Long
        get() = prefs.getLong("level_nudged_at", 0L)
        set(value) { prefs.edit().putLong("level_nudged_at", value).apply() }

    /** The count WhoHas last told about per caller, so a repeat call is told only when more people have it. */
    fun lastNotified(e164: String): Int? = prefs.getInt("told_$e164", -1).takeIf { it >= 0 }
    fun setLastNotified(e164: String, total: Int) {
        val keys = prefs.getString("told_keys", "").orEmpty().split(',').filter { it.isNotEmpty() && it != e164 } + e164
        val drop = keys.dropLast(MAX_TOLD)
        prefs.edit().apply {
            putInt("told_$e164", total)
            drop.forEach { remove("told_$it") }
            putString("told_keys", keys.takeLast(MAX_TOLD).joinToString(","))
        }.apply()
    }

    /** When Found With started watching calls (the person allowed it): calls before are history. */
    var callsWatchedSince: Long
        get() = prefs.getLong("calls_watched_since", 0L)
        set(value) { prefs.edit().putLong("calls_watched_since", value).apply() }

    /**
     * The person tapped the button on the caller ID card, which says what is sent (24 Dec 2026). WhoHas looks at
     * no call before that, even when it was made the caller ID app in Android's own settings (Google Play's rule
     * on telling first).
     */
    var callsAgreed: Boolean
        get() = prefs.getBoolean("calls_agreed", false)
        set(value) { prefs.edit().putBoolean("calls_agreed", value).apply() }

    /** The phone-settings banner was closed; it comes back if calls are missed again later. */
    var fixDismissedAt: Long
        get() = prefs.getLong("fix_dismissed", 0L)
        set(value) { prefs.edit().putLong("fix_dismissed", value).apply() }

    var pushToken: String?
        get() = prefs.getString("push_token", null)
        set(value) { prefs.edit().putString("push_token", value).apply() }

    /** The push token the server has; differs from [pushToken] until it has been sent. */
    var pushTokenSent: String?
        get() = prefs.getString("push_token_sent", null)
        set(value) { prefs.edit().putString("push_token_sent", value).apply() }

    /** The last profile, so the app can open with the right screen before the network answers. */
    var profileJson: String?
        get() = prefs.getString("profile", null)
        set(value) { prefs.edit().putString("profile", value).apply() }

    /** The blocked people, for leaving them out of lists and notifications. */
    var blockedRefs: Set<String>
        get() = prefs.getStringSet("blocked_refs", emptySet()) ?: emptySet()
        set(value) { prefs.edit().putStringSet("blocked_refs", value).apply() }

    /** The server said this version is too old, or the account is suspended: shown until fixed. */
    var gate: String?
        get() = prefs.getString("gate", null)
        set(value) { prefs.edit().putString("gate", value).apply() }

    // ---------------------------------------------------------------- what changed

    suspend fun changeLog(): ChangeLog? = read("changes.json", ChangeFile.serializer())?.let { file ->
        ChangeLog(
            file.baseline,
            file.changes.associate { it.ref to CountChange(it.ref, it.before, it.now, it.at) },
            file.members?.toSet(),
            file.joined,
            file.known?.mapValues { it.value.toSet() },
            file.gains.associate { it.ref to KnownGain(it.ref, it.ids, it.at) },
            file.linkRefs?.toSet(),
            file.linked,
            file.tracked?.toSet(),
            file.checkedAt,
            file.contacts?.toSet(),
            file.saved,
        )
    }

    suspend fun saveChangeLog(value: ChangeLog) = write("changes.json", ChangeFile.serializer(),
        ChangeFile(
            value.baseline,
            value.changes.values.map { ChangeRow(it.ref, it.before, it.now, it.at) },
            value.members?.toList(),
            value.joined,
            value.known?.mapValues { it.value.toList() },
            value.gains.values.map { GainRow(it.ref, it.ids, it.at) },
            value.linkRefs?.toList(),
            value.linked,
            value.tracked?.toList(),
            value.checkedAt,
            value.contacts?.toList(),
            value.saved,
        ))

    // ---------------------------------------------------------------- after calls

    /** Call ids already handled, the times calls were reached too late, and today's health. */
    suspend fun callState(): Triple<Set<Long>, List<Long>, HealthDay?> {
        val file = read("calls.json", CallsFile.serializer()) ?: CallsFile()
        return Triple(file.handled.toSet(), file.lateAt, file.health?.let { HealthDay(it.day, it.seen, it.checked, it.in10, it.in60) })
    }

    suspend fun saveCallState(handled: Collection<Long>, lateAt: List<Long>, health: HealthDay?) =
        write("calls.json", CallsFile.serializer(), CallsFile(
            handled = handled.sorted().takeLast(MAX_HANDLED),
            lateAt = lateAt.sorted().takeLast(50),
            health = health?.let { HealthRow(it.day, it.callsSeen, it.callsChecked, it.within10s, it.within60s) },
        ))

    /** Ringing, on a call or quiet, as Android last said ([PhoneNow]); kept here because Android may stop WhoHas in between. */
    var phoneNow: PhoneNow
        get() = PhoneNow.decode(prefs.getString("phone_now", null))
        set(value) { prefs.edit().putString("phone_now", value.encode()).apply() }

    /** Calls that were told about as they started, oldest first. */
    suspend fun toldCalls(): List<ToldCall> = read(TOLD_CALLS, toldList).orEmpty()
        .map { ToldCall(it.number, it.at, it.out, it.who, it.saved, it.text, it.isNew, it.nobody) }

    suspend fun saveToldCall(call: ToldCall) = write(TOLD_CALLS, toldList,
        ToldCalls.add(toldCalls(), call).map { ToldRow(it.e164, it.at, it.dialled, it.who, it.saved, it.text, it.isNew, it.nobody) })

    private val toldList = ListSerializer(ToldRow.serializer())

    /**
     * The calls WhoHas saw itself, oldest first, in the version without the call log permission
     * ([app.foundwith.core.OwnCalls]). They stay on this phone; only the numbers are sent, by the sync.
     */
    suspend fun ownCalls(): List<OwnCall> = ownCallsLock.withLock { readOwnCalls() }

    /** One change at a time, in the order they come: a call can end while its start is still being written. */
    suspend fun changeOwnCalls(change: (List<OwnCall>) -> List<OwnCall>) = ownCallsLock.withLock {
        val before = readOwnCalls()
        val after = change(before)
        if (after == before) return@withLock
        ownCalls = after
        write(OWN_CALLS, ownCallList, after.map { OwnCallRow(it.id, it.raw, it.outgoing, it.startedAt, it.pickedUpAt, it.endedAt, it.unsure) })
    }

    private suspend fun readOwnCalls(): List<OwnCall> = ownCalls ?: read(OWN_CALLS, ownCallList).orEmpty()
        .map { OwnCall(it.id, it.number, it.out, it.at, it.picked, it.ended, it.unsure) }.also { ownCalls = it }

    private val ownCallList = ListSerializer(OwnCallRow.serializer())

    // ---------------------------------------------------------------- cards

    suspend fun cachedCards(): CachedCards? {
        cards?.let { return it }
        return read("cards.json", CachedCards.serializer())?.also { cards = it }
    }

    suspend fun saveCards(value: CachedCards) {
        cards = value
        write("cards.json", CachedCards.serializer(), value)
    }

    // ---------------------------------------------------------------- labels

    suspend fun index(): NumberIndex {
        index?.let { return it }
        return (read("index.json", NumberIndex.serializer()) ?: NumberIndex()).also { index = it }
    }

    suspend fun saveIndex(value: NumberIndex) {
        index = value
        write("index.json", NumberIndex.serializer(), value)
    }

    // ---------------------------------------------------------------- sync snapshot

    suspend fun snapshot(): Snapshot? =
        read("snapshot.json", SnapshotFile.serializer())?.let { Snapshot(it.contacts.toSet(), it.callLog.toSet()) }

    suspend fun saveSnapshot(value: Snapshot) =
        write("snapshot.json", SnapshotFile.serializer(), SnapshotFile(value.contacts.sorted(), value.callLog.sorted()))

    suspend fun clearSnapshot() = lock.withLock { withContext(Dispatchers.IO) { File(dir, "snapshot.json").delete() } }

    /** Numbers the server held back, kept off the syncs for a while (4 Dec 2026). */
    suspend fun heldBack(): HeldBack =
        read("held.json", HeldFile.serializer())?.let { HeldBack(it.contacts.toSet(), it.callLog.toSet(), it.until) } ?: HeldBack()

    suspend fun saveHeldBack(value: HeldBack) =
        write("held.json", HeldFile.serializer(), HeldFile(value.contacts.sorted(), value.callLog.sorted(), value.until))

    /**
     * The lookup made for a call's notification, so tapping the notification opens the card with the
     * same count straight away instead of looking the number up again. The last 50, for one day.
     */
    suspend fun callLookup(e164: String, now: Long = System.currentTimeMillis()): SavedLookup? =
        read(CALL_LOOKUPS, savedLookups)?.get(e164)?.takeIf { now - it.at in 0..CALL_LOOKUP_KEEP_MS }

    suspend fun saveCallLookup(e164: String, result: LookupResult, now: Long = System.currentTimeMillis()) {
        val kept = read(CALL_LOOKUPS, savedLookups).orEmpty().filter { (k, v) -> k != e164 && now - v.at in 0..CALL_LOOKUP_KEEP_MS }
        val all = (kept.entries.sortedBy { it.value.at }.map { it.key to it.value } + (e164 to SavedLookup(now, result))).takeLast(MAX_CALL_LOOKUPS)
        write(CALL_LOOKUPS, savedLookups, all.toMap())
    }

    private val savedLookups = MapSerializer(String.serializer(), SavedLookup.serializer())

    /** Recent searches (7 Dec 2026): newest first, see [app.foundwith.core.RecentSearches]. */
    suspend fun searches(): List<SavedLookup> = read(SEARCHES, searchList).orEmpty()

    suspend fun saveSearches(value: List<SavedLookup>) = write(SEARCHES, searchList, value)

    private val searchList = ListSerializer(SavedLookup.serializer())

    private companion object {
        private const val MAX_TOLD = 200
        const val MAX_HANDLED = 1000
        const val CALL_LOOKUPS = "call_lookups.json"
        const val SEARCHES = "searches.json"
        const val OWN_CALLS = "own_calls.json"
        const val TOLD_CALLS = "told_calls.json"
        const val MAX_CALL_LOOKUPS = 50
        const val CALL_LOOKUP_KEEP_MS = 24 * 60 * 60 * 1000L
    }

    /** Forget everything: used when the person signs out or deletes their account. */
    suspend fun clear() = lock.withLock {
        cards = null
        index = null
        ownCalls = null
        withContext(Dispatchers.IO) {
            dir.listFiles()?.forEach { it.delete() }
            prefs.edit().clear().apply()
        }
    }

    // ---------------------------------------------------------------- files

    private suspend fun <T> read(name: String, serializer: KSerializer<T>): T? = lock.withLock {
        withContext(Dispatchers.IO) {
            val file = File(dir, name)
            if (!file.exists()) return@withContext null
            runCatching { json.decodeFromString(serializer, file.readText()) }.getOrNull()
        }
    }

    private suspend fun <T> write(name: String, serializer: KSerializer<T>, value: T) = lock.withLock {
        withContext(Dispatchers.IO) {
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(json.encodeToString(serializer, value))
            if (!tmp.renameTo(File(dir, name))) {
                File(dir, name).delete()
                tmp.renameTo(File(dir, name))
            }
        }
    }
}
