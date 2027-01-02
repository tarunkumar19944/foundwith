package app.foundwith.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.foundwith.core.AskWhy
import app.foundwith.core.CallEvent
import app.foundwith.core.CallType
import app.foundwith.core.Circle
import app.foundwith.core.HolderText
import app.foundwith.core.KnownPerson
import app.foundwith.core.Level
import app.foundwith.core.Levels
import app.foundwith.core.LinkJoins
import app.foundwith.core.NameSource
import app.foundwith.core.Naming
import app.foundwith.core.ShownName
import app.foundwith.data.Card

/** Everything a number's page shows. [CardScreen] works it out; the page only draws it. */
internal data class NumberInfo(
    val e164: String,
    val name: ShownName,
    val saved: Boolean = false,
    val mine: Boolean = false,
    val card: Card? = null,
    /** The people you know who have it, in the order to ask them. */
    val people: List<Pair<KnownPerson, AskWhy>> = emptyList(),
    /** Who of them has it only since you last looked. */
    val newPeople: Set<String> = emptySet(),
    val checking: Boolean = false,
    val problem: String? = null,
    /** Whether Check again can help (not when today's searches are over). */
    val canCheckAgain: Boolean = false,
    val rechecking: Boolean = false,
    /** When you searched this number; null for one from your phone. */
    val searchedAt: Long? = null,
    val takenOut: Boolean = false,
    val blocked: Boolean = false,
    /** What changed since you last looked ("Now known to Kiran Sir · 10:42 am"); [joined]: green. */
    val news: String? = null,
    val joined: Boolean = false,
    /** "+3 today", on your own number "+5 this week". */
    val up: String? = null,
    val calls: List<CallEvent> = emptyList(),
    /** A contact who isn't on WhoHas yet, so there is something to tell them. */
    val canTell: Boolean = false,
    val told: Boolean = false,
    val joins: List<LinkJoin> = emptyList(),
    /** Your contacts who aren't on WhoHas; on your own number's page. */
    val reach: Int = 0,
) {
    val total: Int get() = card?.total ?: 0
    val lowerBound: Boolean get() = card?.totalIsLowerBound == true
    val known: Int get() = card?.knownTotal ?: 0
    val title: String get() = if (mine) "Your number" else if (saved) name.text else shown(e164).removePrefix("+91 ")
    /** Still looking, or the look failed: never claim that no one has it. */
    val unanswered: Boolean get() = card == null && !mine && (checking || problem != null)
}

/** What can be done on a number's page. */
internal class NumberActions(
    val back: () -> Unit = {},
    val copy: () -> Unit = {},
    val ask: (KnownPerson) -> Unit = {},
    val call: () -> Unit = {},
    val open: (String) -> Unit = {},
    val people: () -> Unit = {},
    val meaning: () -> Unit = {},
    val checkAgain: () -> Unit = {},
    val unblock: () -> Unit = {},
    val tell: () -> Unit = {},
    val share: () -> Unit = {},
    val invite: () -> Unit = {},
)

/**
 * A number's page with the Circle (Y, 2 Jan 2027: "I want this"): who has it around the number, then
 * how many, whom to ask, Call back, your calls with it. The same page for an unknown number, a contact
 * and your own number. The words are docs/WHOHAS_COPY.md's.
 */
@Composable
internal fun NumberPage(info: NumberInfo, actions: NumberActions, menu: @Composable () -> Unit = {}) {
    val colours = circleColours()
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // Whom the Ask button names: the first one, until another face is tapped.
    val asking = !info.saved && !info.mine && !info.takenOut && !info.blocked
    var tapped by rememberSaveable(info.e164) { mutableStateOf<String?>(null) }
    val faces = remember(info) {
        if (info.takenOut || info.blocked || info.total <= 0) emptyList() else info.people.take(Circle.faces(info.people.size, info.known)).map { it.first }
    }
    val picked = if (asking) faces.firstOrNull { it.id == tapped } ?: faces.firstOrNull() else null
    // The page comes in over a few frames, so the number is there at once also on a slow phone: first the number in the
    // middle, then the words and the buttons, then the people (still behind the number) and your calls. Only when all
    // is there do the people come out, so nothing holds up the movement. Back on the page, it is whole from the start.
    var parts by rememberSaveable(info.e164) { mutableIntStateOf(1) }
    LaunchedEffect(info.e164) { while (parts < READY) { withFrameNanos { }; parts++ } }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.navigationBars)) {
        val top = with(density) { WindowInsets.statusBars.getTop(density).toDp() } + BAR
        // A phone held sideways: the Circle on the left, the words on the right.
        val sideways = maxWidth > 540.dp && maxHeight < 460.dp
        val left = maxWidth * SIDE
        // What should stay in sight under the Circle: the count, who you know and the buttons. With large text that
        // would leave too little of the Circle to read, so there the page is scrolled instead.
        val below = 44f + 121f * density.fontScale.coerceAtMost(1.15f) + if (!info.saved && info.name.source != NameSource.NUMBER) 42f else 0f
        val scale = if (sideways) Circle.scale(left.value, (maxHeight - top).value, 0f) else Circle.scale(maxWidth.value, (maxHeight - top).value, below)

        val people = parts >= 3
        val view = remember(info, people) {
            val nobody = !people || info.takenOut || info.blocked || info.total <= 0
            CircleView(
                e164 = info.e164,
                name = if (info.saved && !info.mine) info.name.text else null,
                mine = info.mine,
                faces = if (nobody) emptyList() else faces.map { RingFace(it.id, it.name, it.id in info.newPeople) },
                more = if (nobody) 0 else info.known - faces.size,
                strangers = if (nobody) 0 else (info.total - info.known).coerceAtLeast(0),
                level = if (info.total > 0) Levels.of(info.total, info.lowerBound) else null,
                checking = (info.checking && info.card == null) || info.rechecking,
                off = info.takenOut || info.blocked,
            )
        }
        val circle: @Composable (Modifier) -> Unit = { place ->
            NumberCircle(
                view,
                scale = scale,
                picked = picked?.id,
                onFace = { face ->
                    if (asking) tapped = face.id
                    else faces.firstOrNull { it.id == face.id }?.e164?.let(actions.open) ?: actions.people()
                },
                onMore = actions.people,
                onMiddle = actions.copy,
                modifier = place,
                go = parts >= READY,
            )
        }
        // How wide the words and the buttons may be.
        val room = (if (sideways) maxWidth - left else maxWidth) - 40.dp
        val words: @Composable () -> Unit = {
            if (parts >= 2) Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 20.dp)) {
                Words(info, actions, room)
                Actions(info, actions, picked, room)
                if (parts < 4) return@Column
                if (info.mine) Growth(info, actions)
                // Whether they are on WhoHas is known once the answer is in.
                if (info.canTell && !info.unanswered && !info.blocked && !info.takenOut) TellBlock(info, actions)
                if (!info.takenOut && !info.blocked) {
                    Calls(info)
                    Text(
                        "What does this mean?", fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold,
                        color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = actions.meaning).padding(vertical = 13.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        if (sideways) Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(left).fillMaxHeight().background(colours.area).padding(top = top), contentAlignment = Alignment.Center) { circle(Modifier) }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(scroll).padding(top = top)) { words() }
        } else Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp)).background(colours.area)) {
                // While the page moves up, the Circle steps back a little.
                circle(Modifier.padding(top = top).graphicsLayer {
                    val up = (scroll.value / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    alpha = (1.15f - up).coerceIn(0f, 1f)
                    scaleX = 1f - 0.12f * up
                    scaleY = scaleX
                })
            }
            words()
        }

        val gone by remember(scale, density, sideways) { derivedStateOf { !sideways && scroll.value > with(density) { ((Circle.MIDDLE_Y + 20f) * scale).dp.toPx() } } }
        Row(
            Modifier.fillMaxWidth().background(colours.area).statusBarsPadding().height(BAR).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = MaterialTheme.colorScheme.onSurface
            IconButton(onClick = actions.back) { Icon(CallIcons.Back, contentDescription = "Back", tint = ink, modifier = Modifier.size(26.dp)) }
            Box(Modifier.weight(1f)) {
                // Once the number in the Circle has moved out of sight, it stands here.
                androidx.compose.animation.AnimatedVisibility(gone, enter = fadeIn(), exit = fadeOut()) {
                    FrameText {
                        Text(info.title, fontSize = 17.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
            IconButton(onClick = actions.copy) { Icon(CallIcons.Copy, contentDescription = "Copy number", tint = ink, modifier = Modifier.size(24.dp)) }
            menu()
        }
    }
}

/** The bar with the arrow, Copy and ⋮. */
private val BAR = 48.dp

/** How many frames the page takes to be whole: the number, the words, the people, your calls, and one to settle. */
private const val READY = 5

/** The Circle's share of the width on a phone held sideways. */
private const val SIDE = 0.47f

/** The page's first line: on one line where it can be, a little smaller if need be, else on two even lines. */
@Composable
private fun Headline(text: String, room: Dp) {
    val wide = rememberWidths(FontWeight.Bold)
    val unit = with(LocalDensity.current) { 25.sp.toDp().value / 25 }
    val fits = (room.value - 1) / (wide(text) * unit)
    val size = if (fits >= 25f || fits < 20f) 25f else fits
    Text(text, fontSize = size.sp, lineHeight = (size * 1.2f).sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface, style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading, lineHeightStyle = EvenLines),
        modifier = Modifier.semantics { heading() })
}

/** How many have it, how many of them you know, and what goes with that. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Words(info: NumberInfo, actions: NumberActions, room: Dp) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        // A name that isn't from your contacts always says whose word it is.
        if (!info.saved && !info.mine && !info.takenOut) when (info.name.source) {
            NameSource.THEIR_OWN -> Tag("Their own name: ${info.name.text}", Kind.BLUE, Modifier.padding(bottom = 10.dp), big = true)
            NameSource.POPULAR -> {
                val n = info.card?.popularNamePeople ?: 0
                Tag(if (n >= 3) "$n people know it as “${info.name.text}”" else "People know it as “${info.name.text}”", Kind.BLUE, Modifier.padding(bottom = 10.dp), big = true)
            }
            else -> Unit
        }
        Headline(
            when {
                info.takenOut -> "Hidden by the owner"
                info.blocked -> "Blocked"
                info.unanswered -> if (info.checking) "Checking…" else "Couldn't check this number"
                // Your own number before anyone has it: how far Popular is, never "no one" (Y, 30 Nov 2026).
                info.total <= 0 && info.mine -> Levels.progress(0).orEmpty().replaceFirstChar { it.uppercase() }
                info.total <= 0 -> if (info.saved) HolderText.NO_ONE_ELSE else "No one on WhoHas has this number yet"
                info.mine -> HolderText.haveYours(info.total, info.lowerBound)
                else -> HolderText.haveThis(info.total, info.lowerBound)
            },
            room,
        )
        val line = when {
            info.takenOut -> "They removed this number from WhoHas."
            info.blocked -> "You don't see each other on WhoHas."
            info.unanswered -> null
            info.total <= 0 && info.mine -> Levels.why(Level.NOT_POPULAR)
            info.total <= 0 -> "When someone who has it joins, it shows here."
            else -> HolderText.youKnowCount(info.known)
        }
        val counted = !info.takenOut && !info.blocked && info.total > 0
        if (line != null) FlowRow(
            Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(line, fontSize = 17.sp, lineHeight = 23.sp, letterSpacing = 0.sp, color = muted, style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading),
                modifier = Modifier.align(Alignment.CenterVertically).then(
                    if (counted && info.people.isNotEmpty()) Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable(onClickLabel = "See who", role = Role.Button, onClick = actions.people) else Modifier))
            if (counted && !info.mine) {
                val level = Levels.of(info.total, info.lowerBound)
                Tag(level.label, when (level) { Level.NOT_POPULAR -> Kind.GREY; Level.POPULAR -> Kind.BLUE; Level.HIGHLY_POPULAR -> Kind.GOLD },
                    Modifier.align(Alignment.CenterVertically), onClick = actions.meaning)
            }
            if (counted && info.up != null) Tag(info.up, Kind.GREEN, Modifier.align(Alignment.CenterVertically))
        }
        if (info.problem != null) Text(info.problem, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp,
            color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
        if (!info.mine && (info.searchedAt != null || (info.unanswered && info.canCheckAgain))) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (info.searchedAt != null) {
                Text(timesTogether("Searched " + whenText(info.searchedAt)), fontSize = 15.sp, letterSpacing = 0.sp, color = muted)
                Spacer(Modifier.width(12.dp))
            }
            if (info.rechecking) CircularProgressIndicator(Modifier.padding(vertical = 11.dp).size(18.dp), strokeWidth = 2.dp)
            else if (!info.checking) Text("Check again", fontSize = 15.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = actions.checkAgain).padding(vertical = 10.dp))
        }
        if (info.news != null && !info.takenOut && !info.blocked) Row(
            Modifier.padding(top = 12.dp).fillMaxWidth().background(newRowTint(), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NewDot()
            Spacer(Modifier.width(10.dp))
            Text(timesTogether(info.news), fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold,
                color = if (info.joined) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
        }
        if (info.mine) {
            Spacer(Modifier.height(16.dp))
            LevelLine(info.total)
            if (info.total > 0) Text(Levels.progress(info.total)?.replaceFirstChar { it.uppercase() } ?: Levels.topLine(info.total),
                fontSize = 17.sp, lineHeight = 23.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** The one or two buttons under the count. */
@Composable
private fun Actions(info: NumberInfo, actions: NumberActions, picked: KnownPerson?, room: Dp) {
    val last = info.calls.firstOrNull()
    // "Call back" when the last call was from them.
    val call = Pill(if (last != null && last.type != CallType.OUTGOING && last.type != CallType.OTHER) "Call back" else "Call", actions.call,
        icon = CallIcons.Phone, iconTint = MaterialTheme.colorScheme.tertiary)
    val buttons = when {
        info.blocked -> listOf(Pill("Unblock", actions.unblock, blue = true), call)
        info.takenOut -> listOf(call)
        info.mine -> listOf(Pill("Share in group", actions.share, blue = true, icon = Icons.Filled.Share), Pill("Invite friends", actions.invite))
        picked != null -> {
            val who = if (Naming.looksLikeNumber(picked.name)) picked.name.removePrefix("+91 ") else picked.name
            listOf(Pill("Ask $who", { actions.ask(picked) }, blue = true, short = { fits -> Circle.shortName(who) { fits("Ask $it") }?.let { "Ask $it" } }), call)
        }
        else -> listOf(call)
    }
    Pills(buttons, room, Modifier.padding(top = 18.dp, bottom = 20.dp))
}

/** A button's words, what it does and how it looks. [short]: its words in less room, or null when there are none. */
private class Pill(
    val text: String, val onClick: () -> Unit, val blue: Boolean = false, val icon: ImageVector? = null, val iconTint: Color = Color.Unspecified,
    val short: ((String) -> Boolean) -> String? = { null },
)

/**
 * One wide button, or two side by side: halves, as in the picture; when the first has a long name, it
 * takes the room the second doesn't need, and after that the name gets shorter. Large text: one under the other.
 */
@Composable
private fun Pills(pills: List<Pill>, all: Dp, modifier: Modifier = Modifier) {
    val first = pills[0]
    val second = pills.getOrNull(1)
    if (second == null) {
        PillButton(first.text, first.onClick, modifier.fillMaxWidth(), first.blue, first.icon, first.iconTint)
        return
    }
    val wide = rememberWidths(FontWeight.SemiBold)
    val letters = with(LocalDensity.current) { 17.sp.toDp().value }
    fun need(text: String, icon: ImageVector?): Dp = (wide(text) * letters + 36f + if (icon != null) 27f else 0f).dp
    val half = (all - GAP) / 2
    val theirs = need(second.text, second.icon)
    val room = maxOf(half, all - GAP - theirs)
    // In a narrow room the words stay whole and the symbol goes ("Share in group"); then a name gets shorter.
    val icon = first.icon?.takeIf { need(first.text, it) <= room }
    val words = if (need(first.text, icon) <= room) first.text else first.short { need(it, icon) <= room }
    if (theirs > all * 0.56f || (words == null && bigText())) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GAP)) {
            for (p in pills) PillButton(if (need(p.text, p.icon) <= all) p.text else p.short { need(it, p.icon) <= all } ?: p.text,
                p.onClick, Modifier.fillMaxWidth(), p.blue, p.icon, p.iconTint)
        }
    } else {
        val target = if (theirs > half) all - GAP - theirs else if (words != null && need(words, icon) <= half) half else room
        val width by animateDpAsState(target, spring(stiffness = 500f), label = "ask")
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            PillButton(words ?: first.text, first.onClick, Modifier.width(width), first.blue, icon, first.iconTint, lines = 1, changes = true)
            PillButton(second.text, second.onClick, Modifier.weight(1f), second.blue, second.icon, second.iconTint)
        }
    }
}

private val GAP = 10.dp

/**
 * A round button, 50 dp high: blue for the page's main action, grey for the others. It gives a little when
 * pressed. [changes]: its words can change while you look ("Ask Priya"), and do so softly.
 */
@Composable
internal fun PillButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, blue: Boolean = false, icon: ImageVector? = null, iconTint: Color = Color.Unspecified,
    lines: Int = 2, changes: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) 0.965f else 1f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "pressed")
    Surface(
        onClick = onClick,
        interactionSource = source,
        shape = RoundedCornerShape(25.dp),
        color = if (blue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (blue) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = modifier.heightIn(min = 50.dp).graphicsLayer { scaleX = size; scaleY = size }.semantics { role = Role.Button },
    ) {
        Row(Modifier.padding(horizontal = 17.dp, vertical = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = if (iconTint == Color.Unspecified) LocalContentColor.current else iconTint,
                    modifier = Modifier.size(symbol(20)))
                Spacer(Modifier.width(7.dp))
            }
            Text(text, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, maxLines = lines,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = if (changes) Modifier.comesInSoftly(text) else Modifier)
        }
    }
}

/** A symbol beside words: it grows with them, up to half as big again. */
@Composable
private fun symbol(size: Int): Dp = (size * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)).dp

/** New words come in softly; the first ones are simply there. */
@Composable
private fun Modifier.comesInSoftly(words: String): Modifier {
    val times = remember { intArrayOf(0) }
    val here = remember(words) { Animatable(if (times[0]++ == 0) 1f else 0f) }
    LaunchedEffect(here) { here.animateTo(1f, tween(220)) }
    return graphicsLayer { alpha = here.value }
}

private enum class Kind { GREY, BLUE, GREEN, GOLD }

/** A small word in a pill: "Not popular", "+3 today", "Their own name: Ravi". */
@Composable
private fun Tag(text: String, kind: Kind, modifier: Modifier = Modifier, big: Boolean = false, onClick: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val (back, ink) = when (kind) {
        Kind.GREY -> scheme.surfaceVariant to scheme.onSurface
        Kind.BLUE -> scheme.primaryContainer to scheme.onPrimaryContainer
        Kind.GREEN -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        Kind.GOLD -> if (dark) Color(0xFF3F3618) to Color(0xFFF0D58A) else Color(0xFFFFF0C2) to Color(0xFF6B4A00)
    }
    Text(text, fontSize = if (big) 15.sp else 13.sp, lineHeight = if (big) 20.sp else 17.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, color = ink,
        modifier = modifier.clip(RoundedCornerShape(if (big) 16.dp else 12.dp)).background(back)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "What does this mean?", onClick = onClick) else Modifier)
            .padding(horizontal = if (big) 14.dp else 11.dp, vertical = if (big) 6.dp else 3.dp))
}

/** A soft grey block for what belongs together. */
@Composable
private fun Block(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(18.dp), content: @Composable () -> Unit) {
    val back = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF242526) else Color(0xFFF4F6F9)
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(back).padding(padding)) { content() }
}

/** A contact who isn't on WhoHas yet: how many have their number, and a photo to send them. */
@Composable
private fun TellBlock(info: NumberInfo, actions: NumberActions) {
    val who = info.name.text
    Block(Modifier.padding(bottom = 20.dp)) {
        Text("$who isn't on WhoHas yet", fontSize = 17.sp, lineHeight = 23.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)
        Text(if (info.total > 0) "${theirNumberLine(info.total, info.lowerBound)}. Let them know."
            else "Tell them about WhoHas, so you can ask each other about unknown callers.",
            fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
        PillButton(if (info.told) "Told" else "Tell $who on WhatsApp", actions.tell, Modifier.fillMaxWidth(), blue = !info.told)
    }
}

/** Your own number: who joined with your link, your contacts who aren't on WhoHas, and what the next tag does. */
@Composable
private fun Growth(info: NumberInfo, actions: NumberActions) {
    val note = Levels.tagNote(info.total)
    if (info.joins.isEmpty() && info.reach <= 0 && note == null) return
    Block(Modifier.padding(bottom = 12.dp), PaddingValues(vertical = 8.dp)) {
        if (info.joins.isNotEmpty()) GrowRow(leading = { JoinFaces(info.joins) }, title = LinkJoins.title(info.joins.map { it.name }),
            line = LinkJoins.rowLine(info.joins.size, info.joins.count { it.hasYours }))
        if (info.reach > 0) GrowRow(leading = { IconAvatar(Icons.Filled.Person, accent = true) }, title = LinkJoins.reach(info.reach),
            line = LinkJoins.REACH_LINE, onClick = actions.invite)
        if (note != null) GrowRow(leading = { IconAvatar(Icons.Filled.Star, accent = true) }, title = "What ${Levels.step(info.total)!!.next.label} shows", line = note)
    }
}

/** Every call with this number, the newest first. */
@Composable
private fun Calls(info: NumberInfo) {
    if (info.calls.isEmpty() || info.mine) return
    var all by rememberSaveable(info.e164) { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(if (info.saved) "Your calls with ${info.name.text}" else "Your calls with this number", fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp,
        fontWeight = FontWeight.SemiBold, color = muted, modifier = Modifier.padding(bottom = 2.dp).semantics { heading() })
    Column(Modifier.animateContentSize()) {
        for (call in if (all) info.calls else info.calls.take(SHOWN_CALLS)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val (icon, tint) = callSymbol(call)
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(symbol(21)))
                Spacer(Modifier.width(13.dp))
                KindAndTime(Modifier.weight(1f)) {
                    Text(callKind(call), fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp)
                    Text(timesTogether(callWhen(call.at, longDay = true).replaceFirstChar { it.uppercase() } +
                        (call.duration.takeIf { it > 0 && call.type != CallType.MISSED }?.let { " · ${durationText(it)}" } ?: "")),
                        fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.sp, color = muted)
                }
            }
        }
    }
    if (!all && info.calls.size > SHOWN_CALLS) Text("See all ${info.calls.size}", fontSize = 15.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { all = true }.padding(vertical = 12.dp))
}

private const val SHOWN_CALLS = 5

/** The kind of call and its time at the two ends of one line; where both don't fit, the time goes under the kind. */
@Composable
private fun KindAndTime(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { parts, constraints ->
    val wide = constraints.maxWidth
    val oneLine = parts.sumOf { it.maxIntrinsicWidth(Constraints.Infinity) } + 10.dp.roundToPx() <= wide
    val (kind, time) = parts.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
    if (oneLine) {
        val tall = maxOf(kind.height, time.height)
        layout(wide, tall) {
            kind.placeRelative(0, (tall - kind.height) / 2)
            time.placeRelative(wide - time.width, (tall - time.height) / 2)
        }
    } else layout(wide, kind.height + time.height) {
        kind.placeRelative(0, 0)
        time.placeRelative(0, kind.height)
    }
}

/**
 * The people you know who have the number, in the order to ask them: from "You know 12 of them" and
 * from "+7" on the ring. [onAsk] is null on a contact's page and on your own.
 */
@Composable
internal fun PeopleList(info: NumberInfo, onAsk: ((KnownPerson) -> Unit)?, onOpen: (String) -> Unit) {
    val palette = circleColours().faces.size
    val colours = remember(info.people) { Circle.colours(info.people.map { it.first.id }, palette) }
    LazyColumn(contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Text(HolderText.youKnowCount(info.known), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp).semantics { heading() })
        }
        itemsIndexed(info.people, key = { _, it -> it.first.id }) { i, (person, why) ->
            NumberRow(
                leading = { RingAvatar(person.name, colours[i], 44.dp) },
                name = ShownName(person.name, NameSource.CONTACT),
                // Someone who only had a call with the number says so here (2 Jan 2027): a spammer may have rung them too.
                line = (if (person.id in info.newPeople) "New · " else "") + why.hint + (if (person.saved == false) " · only had a call with it" else ""),
                trailing = onAsk?.let { ask ->
                    {
                        OutlinedButton(onClick = { ask(person) }, shape = RoundedCornerShape(22.dp), modifier = Modifier.heightIn(min = 44.dp)) { Text("Ask") }
                    }
                },
                onClick = person.e164?.let { { onOpen(it) } },
            )
        }
        val rest = info.total - info.known
        if (rest > 0) item {
            Text("+${HolderText.grouped(rest)}${if (info.lowerBound) "+" else ""} more ${if (rest == 1 && !info.lowerBound) "person" else "people"} you don't know",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}
