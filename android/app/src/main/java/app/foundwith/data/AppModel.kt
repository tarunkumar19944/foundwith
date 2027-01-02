package app.foundwith.data

import android.os.SystemClock
import android.util.Log
import app.foundwith.AppGraph
import app.foundwith.BuildConfig
import app.foundwith.Features
import app.foundwith.core.CallEvent
import app.foundwith.core.ChangeItem
import app.foundwith.core.ChangeNotes
import app.foundwith.core.ContactEntry
import app.foundwith.core.HolderText
import app.foundwith.core.UpdatesOrder
import app.foundwith.core.LevelRules
import app.foundwith.core.Levels
import app.foundwith.core.JoinNotes
import app.foundwith.core.LinkJoins
import app.foundwith.core.Naming
import app.foundwith.core.ChangeLog
import app.foundwith.core.Changes
import app.foundwith.core.PhoneNumbers
import app.foundwith.work.Scheduling
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/** Where setting up stands: what the Home screen shows above the tabs. */
enum class Setup {
    /** Nothing allowed yet: the reward card with Allow. */
    NOT_ALLOWED,
    /** Allowed; the first full sync is running ("Finding who you know…"). */
    FINDING,
    /** The first full sync failed; it keeps trying. */
    FIND_FAILED,
    READY,
}

/** A screen that replaces the whole app until it's dealt with. */
enum class Gate { NONE, UPDATE_NEEDED, SUSPENDED, SIGNED_OUT }

/** Everything the screens show, from the phone and from the server. */
data class AppState(
    val profile: Profile? = null,
    val cards: CachedCards? = null,
    val index: NumberIndex = NumberIndex(),
    val contacts: List<SavedNumber> = emptyList(),
    val calls: List<CallEvent> = emptyList(),
    val changes: ChangeLog = ChangeLog(),
    val blocks: List<BlockEntry> = emptyList(),
    val setup: Setup = Setup.NOT_ALLOWED,
    val gate: Gate = Gate.NONE,
    val offline: Boolean = false,
    val refreshing: Boolean = false,
    /** Calls WhoHas only reached after the hour was up, in the last week (the phone stops it). */
    val lateCalls: Int = 0,
    /** Updates newer than this get a dot in Updates: when Updates was looked at before this visit. */
    val dotsSince: Long = 0L,
    /** Updates newer than this count on the Updates tab's badge: when Updates was last looked at. */
    val updatesSeenAt: Long = 0L,
    /** The last refresh reached the server but failed (30 Nov 2026): "Live" turns grey with when it last updated. */
    val refreshFailed: Boolean = false,
    /** Updates never opened yet (Y, 30 Nov 2026): its red count is every update, and all of them are New. */
    val updatesFirstTime: Boolean = false,
    val callsTabSeenAt: Long = 0L,
    val contactsTabSeenAt: Long = 0L,
    /** When each number's card was last opened: its change is no longer marked new (23 Nov 2026). */
    val seenNumbers: Map<String, Long> = emptyMap(),
    val loaded: Boolean = false,
    /** Contacts or the call log were allowed a moment ago and their numbers are on the way to the server (23 Dec 2026). */
    val checkingNew: Boolean = false,
    /** The answer to "Your calls count too" (the full version, 2 Jan 2027); null until the person gave one. */
    val callsCount: Boolean? = null,
) {
    val cardsByRef: Map<String, Card> by lazy(LazyThreadSafetyMode.NONE) {
        cards?.cards.orEmpty().associateBy { it.ref }
    }
    val contactsByE164: Map<String, SavedNumber> by lazy(LazyThreadSafetyMode.NONE) {
        val out = HashMap<String, SavedNumber>()
        for (c in contacts) c.e164?.let { if (it !in out) out[it] = c }
        out
    }
    val blockedRefs: Set<String> by lazy(LazyThreadSafetyMode.NONE) { blocks.mapNotNullTo(HashSet()) { it.ref } }
}

/**
 * The app's state in one place, shared by every screen. Phone data (contacts, calls) is read
 * here; server data (profile, cards, blocks) is refreshed here and cached, so the app opens
 * instantly and works offline with the last answers.
 */
class AppModel(private val graph: AppGraph) {
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()
    private val refreshLock = Mutex()

    private val store get() = graph.store
    private val api get() = graph.api

    fun reset() {
        // Signed out: whether the next account gets the red total is decided when it's first seen.
        _state.value = AppState(loaded = true)
        phoneReadAt = 0L                                      // the next account's opening reads the phone
    }

    /** Fast: the last saved answers plus the phone's own contacts and calls. No network. */
    /**
     * One read of the phone at a time (3 Dec 2026, Y: "clicked the icon, empty page"). Opening WhoHas
     * started up to three at once (here, onResume's reloadPhone, and refresh's load), each reading
     * every contact and call; on a big address book that ran past the opening screen. A caller that
     * finds one just done waits for it and uses its result.
     */
    private val phoneLock = Mutex()
    @Volatile private var phoneReadAt = 0L

    private fun freshlyRead(): Boolean = SystemClock.elapsedRealtime() - phoneReadAt < 3_000L

    suspend fun load(force: Boolean = false): Unit = phoneLock.withLock {
        val started = SystemClock.elapsedRealtime()
        // Saved answers are quick, so they're always read again: something saved a moment ago is never
        // missed. Only the phone's contacts and calls (the slow part) are skipped when just read.
        val readPhone = force || !freshlyRead()
        val contacts = if (readPhone) graph.book.contacts() else _state.value.contacts
        val calls = if (readPhone) graph.book.calls() else _state.value.calls
        val profile = store.profileJson?.let { runCatching { api.json.decodeFromString<Profile>(it) }.getOrNull() }
        val cards = store.cachedCards()
        val (_, lateAt, _) = store.callState()
        val weekAgo = System.currentTimeMillis() - Changes.KEEP_MS
        _state.update {
            it.copy(
                profile = profile,
                cards = cards,
                index = store.index(),
                contacts = contacts,
                calls = calls,
                changes = store.changeLog() ?: ChangeLog(),
                setup = setupFrom(profile, cards),
                gate = gateFrom(store.gate),
                lateCalls = lateAt.count { t -> t >= weekAgo },
                dotsSince = store.updatesSeenAt,
                updatesSeenAt = store.updatesSeenAt,
                updatesFirstTime = store.accountKind == "new" && !store.updatesEverOpened,
                callsTabSeenAt = store.callsTabSeenAt,
                contactsTabSeenAt = store.contactsTabSeenAt,
                seenNumbers = store.seenNumbers(),
                callsCount = store.callsCount,
                loaded = true,
            )
        }
        if (readPhone) {
            phoneReadAt = SystemClock.elapsedRealtime()
            Log.i(TAG, "opened saved data and phone in ${phoneReadAt - started} ms: " +
                "${contacts.size} contacts, ${calls.size} calls")
        } else {
            Log.i(TAG, "opened saved data in ${SystemClock.elapsedRealtime() - started} ms (phone read just now)")
        }
        Unit
    }

    /** Re-reads contacts and the call log, for when they changed while the app is open. [force]: also when just read. */
    suspend fun reloadPhone(force: Boolean = false): Unit = phoneLock.withLock {
        if (!force && freshlyRead()) return@withLock          // just read by load(): don't read it again
        val contacts = graph.book.contacts()
        val calls = graph.book.calls()
        _state.update { it.copy(contacts = contacts, calls = calls) }
        phoneReadAt = SystemClock.elapsedRealtime()
        Log.i(TAG, "read the phone again: ${contacts.size} contacts, ${calls.size} calls")
    }

    /**
     * Signing out waits (at most [maxMs]) for a refresh already on its way. Its next server calls fail
     * at once, signed out; without the wait, an answer that was already coming could be saved after
     * everything was cleared and show up in the next account signed in on this phone (3 Dec 2026).
     */
    suspend fun settle(maxMs: Long = 5_000L) {
        withTimeoutOrNull(maxMs) { refreshLock.withLock { } }
    }

    /** Everything from the server: profile, cards and blocks. Safe to call often. */
    suspend fun refresh() = refreshLock.withLock {
        if (!graph.auth.isSignedIn) return@withLock
        // Started by a push or a job with WhoHas closed: load the saved answers and the phone's
        // contacts first. Without them a contact looked like a stranger's number, so its first
        // holder (0 -> 1) was lost, with no notification (3 Dec 2026, device test h4).
        if (!_state.value.loaded) load()
        _state.update { it.copy(refreshing = true) }
        try {
            val profile = ensureProfile()
            sendCallsAnswer()
            var cards = fetchCards()
            // The number rules changed (Indian numbers only; extensions, labels and two numbers in a
            // field): send the whole book again once, so the server drops foreign numbers and picks
            // up the ones it couldn't read before.
            if (store.numberRules < PhoneNumbers.RULES) {
                if (store.snapshot() == null) {
                    store.numberRules = PhoneNumbers.RULES
                } else if (graph.book.hasContactsPermission() || graph.book.seesCalls()) {
                    if (runCatching { graph.sync.fullSync() }.isSuccess) {
                        store.numberRules = PhoneNumbers.RULES
                        cards = fetchCards()
                    }
                }
            }
            // A card can name someone the phone can't place (its map of numbers missed a sync); they'd
            // show as "Someone on your phone". Rebuild the map with a full sync, at most every 6 hours.
            val index = store.index()
            val unplaced = (cards.cards + listOfNotNull(cards.mine)).asSequence().flatMap { it.known }
                .any { holder -> holder.contactRef != null && holder.contactRef !in index.byRef }
            val now = System.currentTimeMillis()
            if (unplaced && now - store.indexRepairedAt > 6 * 3_600_000L &&
                (graph.book.hasContactsPermission() || graph.book.seesCalls())) {
                store.indexRepairedAt = now
                if (runCatching { graph.sync.fullSync() }.isSuccess) cards = fetchCards()
            }
            val blocks = runCatching { api.blocks().blocks }.getOrElse { _state.value.blocks }
            store.blockedRefs = blocks.mapNotNullTo(HashSet()) { it.ref }
            _state.update {
                it.copy(profile = profile, cards = cards, index = store.index(), changes = store.changeLog() ?: it.changes,
                    blocks = blocks, setup = setupFrom(profile, cards, it.setup), offline = false, gate = Gate.NONE, refreshFailed = false,
                    // Read again each time: signing in again doesn't reload the app (Y, 30 Nov 2026: no count seen).
                    updatesFirstTime = it.updatesFirstTime && !store.updatesEverOpened)
            }
            store.gate = null
            registerPush()
            Invites.redeemPending(api, store)
        } catch (e: CancellationException) {
            throw e
        } catch (e: OfflineException) {
            _state.update { it.copy(offline = true) }
        } catch (e: ApiException) {
            handle(e)
            _state.update { it.copy(refreshFailed = true) }
        } finally {
            _state.update { it.copy(refreshing = false) }
        }
        reloadPhone()
    }

    /**
     * The person tapped Allow and answered Android's questions. With contacts or the call log
     * allowed, they take part: consent is recorded, the whole address book is sent, and the cards
     * come back with names.
     */
    suspend fun startTakingPart() {
        if (!graph.book.hasContactsPermission() && !graph.book.seesCalls()) return
        _state.update { it.copy(setup = Setup.FINDING) }
        try {
            val profile = ensureProfile()
            if (!profile.sync.enabled || profile.sync.consentVersion != BuildConfig.CONSENT_VERSION) {
                val updated = api.setSync(true, BuildConfig.CONSENT_VERSION)
                saveProfile(updated)
            }
            store.syncEnabledHint = true
            if (store.callsWatchedSince == 0L) store.callsWatchedSince = System.currentTimeMillis()
            graph.sync.fullSync()
            val cards = fetchCards(first = true)
            Scheduling.scheduleAll(graph.context)
            // Start the after-call history now, so the very first call after allowing is news.
            app.foundwith.call.AfterCall.runNow(graph.context)
            _state.update { it.copy(cards = cards, index = store.index(), setup = Setup.READY, offline = false) }
            reloadPhone()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            handle(e)
            _state.update { it.copy(setup = Setup.FIND_FAILED) }
            Scheduling.syncNow(graph.context, delaySeconds = 30)
        } catch (e: Exception) {
            Log.w(TAG, "first sync failed", e)
            _state.update { it.copy(setup = Setup.FIND_FAILED, offline = e is OfflineException) }
            Scheduling.syncNow(graph.context, delaySeconds = 30)
        }
    }

    /**
     * Contacts or the call log were just allowed and WhoHas had started before: the phone is read again and
     * the new numbers go to the server at once, not through a background job. Until the answer is in, a
     * number the server hasn't seen says "Checking…"; for 3 to 4 seconds it said "No one on WhoHas has this
     * number", about one that 4 people had (seen in the video for Google's review, 23 Dec 2026).
     * Runs on its own, so opening another page doesn't stop it.
     */
    fun checkNewlyAllowed() {
        _state.update { it.copy(checkingNew = true) }          // now, before the next picture is drawn
        graph.scope.launch {
            try {
                reloadPhone(force = true)
                graph.sync.syncChanges()
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "checking what was just allowed failed", e)
                Scheduling.syncNow(graph.context)
            } finally {
                _state.update { it.copy(checkingNew = false) }
            }
        }
    }

    /**
     * The person answered "Your calls count too" on its card or in Settings (2 Jan 2027). It is kept first, so
     * without internet it goes with the next look.
     */
    fun answerCallsCount(yes: Boolean) {
        agreeCallsCount(yes)
        graph.scope.launch { runCatching { refresh() }.onFailure { Log.w(TAG, "sending the answer about calls failed", it) } }
    }

    /** The same, when what follows sends it anyway: the call log was allowed on the card that says it. */
    fun agreeCallsCount(yes: Boolean) {
        if (!Features.callsCanCount) return
        store.callsCount = yes
        _state.update { it.copy(callsCount = yes) }
    }

    /** The answer goes with the whole phone, so every call from before follows it too. Once; a failure is tried again at the next look. */
    private suspend fun sendCallsAnswer() {
        if (!Features.callsCanCount || store.callsCount == null || store.callsCountSent == store.callsCount) return
        if (store.snapshot() == null || !(graph.book.hasContactsPermission() || graph.book.seesCalls())) return   // the first upload takes it along
        try {
            graph.sync.fullSync()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "the answer about calls wasn't sent", e)
        }
    }

    /** "Try now" on "Couldn't finish". */
    suspend fun retryFinding() = startTakingPart()

    /** Best effort: a Tell that doesn't reach the server only loses the "invited you" line. */
    suspend fun recordTell(e164: String) {
        graph.store.markTold(e164)
        // Sent to the server only once the person agreed on the Allow card.
        if (store.syncEnabledHint) runCatching { api.recordTell(e164) }
    }

    suspend fun setName(name: String): String? = try {
        saveProfile(api.rename(name))
        store.nameAsked = true
        null
    } catch (e: ApiException) {
        e.message
    } catch (e: OfflineException) {
        e.message
    }

    suspend fun block(ownerId: String): String? = try {
        api.block(ownerId)
        refreshBlocks()
        null
    } catch (e: ApiException) {
        e.message
    } catch (e: OfflineException) {
        e.message
    }

    /** Sends a report about a person on WhoHas. Null when it was sent, else what went wrong. */
    suspend fun report(ownerId: String, reason: app.foundwith.core.ReportReason): String? = try {
        api.report(ownerId, reason.code)
        null
    } catch (e: ApiException) {
        e.message
    } catch (e: OfflineException) {
        e.message
    }

    suspend fun unblock(ref: String): String? {
        val entry = _state.value.blocks.firstOrNull { it.ref == ref } ?: return null
        return unblockId(entry.id)
    }

    suspend fun unblockId(id: Long): String? = try {
        api.unblock(id)
        refreshBlocks()
        null
    } catch (e: ApiException) {
        e.message
    } catch (e: OfflineException) {
        e.message
    }

    private suspend fun refreshBlocks() {
        val blocks = api.blocks().blocks
        store.blockedRefs = blocks.mapNotNullTo(HashSet()) { it.ref }
        _state.update { it.copy(blocks = blocks) }
        runCatching { fetchCards() }.getOrNull()?.let { cards -> _state.update { it.copy(cards = cards) } }
    }

    /** Remembered when the app goes to the background. */
    fun leftApp() {
        store.lastOpenedAt = System.currentTimeMillis()
    }

    /** Updates opened: the badge clears; what's new keeps its dot for this visit. */
    /** Call log or Contacts was opened (30 Nov 2026): its red count clears; the rows keep their dots. */
    fun openedCallsTab(now: Long = System.currentTimeMillis()) {
        store.callsTabSeenAt = now
        _state.update { it.copy(callsTabSeenAt = now) }
    }

    fun openedContactsTab(now: Long = System.currentTimeMillis()) {
        store.contactsTabSeenAt = now
        _state.update { it.copy(contactsTabSeenAt = now) }
    }

    fun openedUpdates(now: Long = System.currentTimeMillis()) {
        graph.notifier.cancelUpdates()                                  // seen: the dot on the app icon goes too
        val first = !store.updatesEverOpened && store.accountKind == "new"
        // The first time, every row is New (marked since the start), and Call log and Contacts start
        // counting from now, so they don't light up with the same rows (Y, 30 Nov 2026).
        val before = if (first) UpdatesOrder.FIRST_OPEN else store.updatesSeenAt
        store.updatesSeenAt = now
        if (first) { store.callsTabSeenAt = now; store.contactsTabSeenAt = now }
        _state.update {
            it.copy(dotsSince = before, updatesSeenAt = now, updatesFirstTime = false,
                callsTabSeenAt = if (first) now else it.callsTabSeenAt,
                contactsTabSeenAt = if (first) now else it.contactsTabSeenAt)
        }
    }

    /**
     * Left Updates (another tab, or the app went away): what came in while it was open was seen too,
     * and the marks in Call log and Contacts go (23 Nov 2026).
     */
    /** Back to WhoHas with Updates on the screen: what came meanwhile is in view, so its notifications go. */
    fun updatesInView() = graph.notifier.cancelUpdates()

    fun leftUpdates(now: Long = System.currentTimeMillis()) {
        store.updatesSeenAt = now
        _state.update { it.copy(updatesSeenAt = now, dotsSince = now) }
    }

    /**
     * A number's card was opened: its change has been seen. It is no longer marked new in Updates,
     * Call log or Contacts, the count goes down by one, and its notifications go (23 Nov 2026).
     */
    fun sawNumber(e164: String, now: Long = System.currentTimeMillis()) {
        val seen = store.markSeen(e164, now)
        _state.update { it.copy(seenNumbers = seen) }
        graph.notifier.cancelNumber(e164)
    }

    fun dismissFix() {
        store.fixDismissedAt = System.currentTimeMillis()
        _state.update { it.copy(lateCalls = 0) }
    }

    private suspend fun ensureProfile(): Profile {
        val profile = try {
            api.profile()
        } catch (e: ApiException) {
            if (e.code != "not_registered") throw e
            api.createProfile()
        }
        saveProfile(profile)
        decideAccountKind(profile)
        if (profile.suspended) throw ApiException(403, "account_suspended", "This account is suspended.")
        return profile
    }

    /**
     * The first time the account is seen after signing in (30 Nov 2026), before Allow can send anything:
     * an account that already shared contacts is returning. Its red total on Updates doesn't show;
     * everything up to now counts as seen, and only what changes later is New. No clocks compared.
     */
    private fun decideAccountKind(profile: Profile) {
        if (store.accountKind != null) return
        val returning = profile.sync.firstSyncAt != null
        store.accountKind = if (returning) "returning" else "new"
        if (!returning) { _state.update { it.copy(updatesFirstTime = !store.updatesEverOpened) }; return }
        if (store.updatesEverOpened) return
        val now = System.currentTimeMillis()
        store.updatesSeenAt = now
        store.callsTabSeenAt = now
        store.contactsTabSeenAt = now
        _state.update { it.copy(updatesFirstTime = false, updatesSeenAt = now, dotsSince = now, callsTabSeenAt = now, contactsTabSeenAt = now) }
    }

    private fun saveProfile(profile: Profile) {
        store.profileJson = api.json.encodeToString(profile)
        // Agreement lives with the account on the server: someone who agreed on another phone, or
        // before reinstalling, is still agreed here (and someone who turned sync off is not).
        store.syncEnabledHint = agreed(profile)
        // So does the yes to "Your calls count too": signing in again doesn't ask again.
        if (Features.callsCanCount && profile.callsCount && store.callsCount == null) store.callsCount = true
        _state.update { it.copy(profile = profile, callsCount = store.callsCount) }
    }

    /** The person agreed to the Allow card's notice, in its current version, and has sync on. */
    private fun agreed(profile: Profile?): Boolean =
        profile != null && profile.sync.enabled && profile.sync.consentVersion == BuildConfig.CONSENT_VERSION

    /** Loads up to [MAX_CACHED_CARDS] cards, keeps them, and notes which counts went up. */
    private suspend fun fetchCards(first: Boolean = false): CachedCards {
        val sent = store.snapshot()                           // what the server has of this phone as it answers
        val answer = if (Features.callsCanCount) store.callsCount else null
        val recounted = answer != store.callsCountSeen       // calls count from now on, or no more: counts jump, and that's no news
        val cards = ArrayList<Card>()
        var cursor: String? = null
        var total = 0
        var mine: Card? = null
        var takingPart = true
        do {
            val page = api.cards(cursor, PAGE_SIZE)
            if (cursor == null) {
                mine = page.mine
                takingPart = page.takingPart
            }
            cards += page.cards
            total = page.totalCards
            cursor = page.next
        } while (cursor != null && cards.size < MAX_CACHED_CARDS)
        val circle = try {
            api.circle()
        } catch (e: ApiException) {
            null
        } catch (e: OfflineException) {
            null
        } ?: store.cachedCards()?.circle
        // A card whose counts changed while paging can come back on two pages; show it once.
        val unique = cards.distinctBy { it.ref }
        val cached = CachedCards(System.currentTimeMillis(), total, unique, mine, circle, takingPart)
        store.saveCards(cached)
        if (takingPart) {
            val totals = unique.associate { it.ref to it.total } + listOfNotNull(mine?.let { it.ref to it.total })
            // Known people are tracked for your own number and for numbers only in the call log
            // ("now known to Kiran"); a contact's change is told by its count.
            val known = (unique.filter { !it.inContacts } + listOfNotNull(mine))
                .associate { card -> card.ref to card.known.map { it.id }.toSet() }
            val members = circle?.memberRefs?.toSet()
            val index = store.index()
            val contactRefs = _state.value.contacts.mapNotNullTo(HashSet()) { c -> c.e164?.let { index.refByE164[it] } }
            // A notification for every change (Y, 2 Jan 2027): contacts just saved, and call log numbers that get
            // their first person. Only what the server had: a contact or call it hasn't heard of yet has no card
            // either, and would look like "nobody has it" now and like news a moment later.
            fun refs(entries: Set<String>): Set<String> =
                entries.mapNotNullTo(HashSet()) { e -> PhoneNumbers.normalise(ContactEntry.raw(e))?.let { index.refByE164[it] } }
            val sentContacts = if (Features.tellsAtStart && sent != null) refs(sent.contacts) else null
            val sentCalls = if (Features.tellsAtStart && sent != null && cursor == null) refs(sent.callLog) else emptySet()
            var old = store.changeLog()
            // Once (30 Nov 2026): drop the wrong "0 -> 2" changes for call-log numbers made by 1.0.83-1.0.86.
            if (old != null && !store.zeroChangesCleared) {
                old = old.copy(changes = old.changes.filter { (ref, c) -> c.before > 0 || ref in contactRefs })
                store.zeroChangesCleared = true
            }
            // The last look came before this sign-in's first upload finished (1 Dec 2026, emulator test):
            // cards that appear now come from the upload itself, so no "0 -> N" news this round.
            if (old != null && (store.firstUploadAt == 0L || old.checkedAt < store.firstUploadAt)) old = old.copy(tracked = emptySet(), contacts = null)
            val updated = if (recounted && old != null && !first) Changes.rebase(old, totals, System.currentTimeMillis(), known, contactRefs + sentCalls)
                else Changes.update(old ?: ChangeLog(), totals, System.currentTimeMillis(),
                first = first || old == null, members = members, known = known, linkJoined = circle?.invite?.joinedRefs?.toSet(),
                // Call-log numbers drop in and out of the list as calls age, and their coming back looked like
                // "0 -> 2" for many at once (Y's Updates, 30 Nov 2026, 7:06 am): only those the server had count.
                tracked = contactRefs + sentCalls, memberSince = circle?.memberSince.orEmpty(), contacts = sentContacts)
            store.saveChangeLog(updated)
            if (old != null && !first && !recounted) notifyNews(old, updated, mine, unique, index)
            notifyLevel(mine?.total, first || recounted)
            if (recounted && answer == store.callsCountSent) store.callsCountSeen = answer
        }
        return cached
    }

    /**
     * What a refresh found, told (Y, 23 Nov 2026: a notification for every change; 22 Dec: one for each
     * event). A join is one notification that also says what the join changed ([JoinNotes]); every other
     * change gets its own, which pops up without sound and opens that number's card. Counts already told
     * about after a call are left out.
     */
    private fun notifyNews(old: ChangeLog, updated: ChangeLog, mine: Card?, cards: List<Card>, index: NumberIndex) {
        // The person is looking at WhoHas: the blue dots show what changed, no notification needed.
        if (graph.inFront) return
        val notifier = graph.notifier
        val contacts = _state.value.contactsByE164
        fun e164(ref: String) = index.byRef[ref]?.e164
        val tellChanges = graph.store.notifyChanges
        val blocked = graph.store.blockedRefs
        val items = if (!tellChanges) emptyList() else ChangeNotes.items(old, updated, mine?.ref).filter { item ->
            when (item) {
                is ChangeItem.CountUp -> e164(item.ref)?.let { graph.store.lastNotified(it) ?: 0 }?.let { it < item.total } ?: true
                is ChangeItem.Saved -> item.ref !in blocked
                else -> true
            }
        }

        val shown = notifier.joinsShown()
        val joins = if (!graph.store.notifyJoined || !notifier.canTellJoins()) emptyList() else JoinNotes.joins(old, updated,
            name = { ref -> e164(ref)?.let { contacts[it]?.shownName } },
            holderId = { ref -> mine?.known?.firstOrNull { it.contactRef == ref }?.id },
            shownAt = { ref, link -> if (link) shown.link(ref) else e164(ref)?.let { shown.contact(it) } })
        val plan = JoinNotes.plan(joins, items, updated, mine?.ref, counts = tellChanges)
        for (told in plan.joins) {
            val join = told.join
            val number = e164(join.ref)
            if (join.link) {
                val name = join.name ?: number?.let { PhoneNumbers.display(it) }
                notifier.postLinkJoined(join.ref, number, LinkJoins.title(listOf(name)), JoinNotes.linkText(told, mine?.total ?: 0), join.shownAt)
            } else if (number != null) {
                notifier.postJoined(number, "${join.name} joined WhoHas", JoinNotes.text(told), join.shownAt)
            }
            if (told.theirs != null && number != null) notifier.cancelChange(number)
        }

        val holderNames = HashMap<String, String>()
        for (card in cards + listOfNotNull(mine)) for (h in card.known) {
            val label = h.contactRef?.let { index.byRef[it] }
            holderNames[h.id] = Naming.person(label?.name, h.name, label?.e164)
        }
        fun names(ids: List<String>) = ids.mapNotNull { holderNames[it] }.filterNot { Naming.looksLikeNumber(it) }
        val byRef = cards.associateBy { it.ref }
        val notes = ChangeNotes.each(plan.rest,
            // A contact saved a moment ago is in the index before this process reads the contacts again.
            label = { ref -> e164(ref)?.let { contacts[it]?.shownName ?: index.byRef[ref]?.name ?: PhoneNumbers.display(it) } ?: "A number" },
            holders = { ids -> names(ids) },
            savedLine = { saved ->
                val card = byRef[saved.ref]
                listOfNotNull(HolderText.haveThis(saved.total, card?.totalIsLowerBound == true),
                    card?.let { HolderText.youKnowNames(names(it.known.map { h -> h.id }), it.knownTotal) }).joinToString(" · ")
            })
        val myNumber = _state.value.profile?.phone
        for (note in notes) {
            val number = if (note.many) null else if (note.ref == null) myNumber else e164(note.ref)
            notifier.postChange(number, note.title, note.text)
        }
    }

    /** Your own level: told when you reach a new one, and nudged at most once a week when close. */
    private fun notifyLevel(total: Int?, first: Boolean) {
        if (total == null) return
        val store = graph.store
        if (first || store.levelAnnounced < 0) {
            store.levelAnnounced = Levels.of(total).ordinal
            return
        }
        val now = System.currentTimeMillis()
        val before = store.levelAnnounced
        val decision = LevelRules.decide(before, total, store.levelNudgedAt, now)
        store.levelAnnounced = decision.announced
        if (decision.announced > before) store.levelReachedAt = now
        if (decision.nudged) store.levelNudgedAt = now
        val note = decision.note ?: return
        // While the app is open the banner on Updates says it; no notification on top.
        if (store.notifyLevel && !graph.inFront) graph.notifier.postLevel(note.title, note.text)
    }

    /** The phone's push token, so wake-ups reach it. */
    private suspend fun registerPush() {
        if (FirebaseApp.getApps(graph.context).isEmpty()) return
        val token = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull() ?: return
        store.pushToken = token
        if (store.pushTokenSent == token) return
        runCatching { api.saveDevice(token) }.onSuccess { store.pushTokenSent = token }
    }

    private fun handle(e: ApiException) {
        when (e.code) {
            "update_required", "consent_required" -> setGate("update")
            "account_suspended" -> setGate("suspended")
            // The account was deleted (here, on another phone, or by a test) or the sign-in no longer
            // works: say so and ask to sign in again, instead of showing old data as Live (Y, 30 Nov 2026).
            // Only while still signed in here: a refresh already on its way when you sign out yourself
            // gets "unauthenticated" too, and that isn't "your sign-in stopped working" (3 Dec 2026,
            // Test Lab Android 9: Sign out showed "You're signed out" instead of the sign-in screen).
            "reauth_required", "invalid_identity", "unauthenticated" -> if (graph.auth.isSignedIn) setGate("signed_out")
            else -> Log.w(TAG, "refresh failed: ${e.status} ${e.code}")
        }
    }

    private fun setGate(value: String) {
        store.gate = value
        _state.update { it.copy(gate = gateFrom(value)) }
    }

    private fun gateFrom(value: String?): Gate = when (value) {
        "update" -> Gate.UPDATE_NEEDED
        "suspended" -> Gate.SUSPENDED
        "signed_out" -> Gate.SIGNED_OUT
        else -> Gate.NONE
    }

    private fun setupFrom(profile: Profile?, cards: CachedCards?, current: Setup? = null): Setup = when {
        current == Setup.FINDING -> Setup.FINDING
        agreed(profile) && (graph.book.hasContactsPermission() || graph.book.seesCalls()) -> Setup.READY
        cards?.takingPart == true && store.syncEnabledHint -> Setup.READY
        else -> Setup.NOT_ALLOWED
    }

    private companion object {
        const val TAG = "FoundWith"
        const val PAGE_SIZE = 200
        const val MAX_CACHED_CARDS = 2000
    }
}
