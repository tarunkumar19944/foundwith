package app.foundwith.ui

import android.graphics.Paint
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.foundwith.core.Circle
import app.foundwith.core.HolderText
import app.foundwith.core.Level
import app.foundwith.core.Naming
import kotlinx.coroutines.launch

/** Someone you know on the ring. */
internal data class RingFace(val id: String, val name: String, val isNew: Boolean = false)

/** What the Circle shows. Where everyone stands is in core/Circle. */
internal data class CircleView(
    val e164: String,
    /** A contact's name; null when the number isn't saved, and on your own number. */
    val name: String? = null,
    val mine: Boolean = false,
    val faces: List<RingFace> = emptyList(),
    /** People you know beyond the faces: "+7" on the last place. */
    val more: Int = 0,
    /** People who have it and aren't in your contacts: the small grey figures. */
    val strangers: Int = 0,
    val level: Level? = null,
    val checking: Boolean = false,
    /** Hidden by its owner, or blocked: the middle is grey. */
    val off: Boolean = false,
)

internal class CircleColours(
    val area: Color, val ring: Color, val outer: Color, val figure: Color, val onFigure: Color, val middle: Color, val more: Color,
    val faces: List<Pair<Color, Color>>,
)

/** As in the picture Y picked; every face's letters are at 5.7:1 or better. */
private val CircleLight = CircleColours(
    area = Color(0xFFF1F7FF), ring = Color(0xFFBCD7FF), outer = Color(0xFFD9E8FF), figure = Color(0xFFDCE3EC), onFigure = Color(0xFF65676B),
    middle = Color(0xFF0862F5), more = Color(0xFFDCEBFF),
    faces = listOf(
        Color(0xFFE9E3FF) to Color(0xFF4B36B0), Color(0xFFFFE6D6) to Color(0xFF9A3F0A), Color(0xFFD8F3F0) to Color(0xFF0B5F5C),
        Color(0xFFE0F3D8) to Color(0xFF2A6417), Color(0xFFFFE0EC) to Color(0xFF99265C), Color(0xFFFFF0C2) to Color(0xFF6B4A00),
    ),
)
private val CircleDark = CircleColours(
    area = Color(0xFF1B2533), ring = Color(0xFF3B5D8C), outer = Color(0xFF2F4563), figure = Color(0xFF3A3F47), onFigure = Color(0xFFB0B3B8),
    middle = Color(0xFF0862F5), more = Color(0xFF2B4468),
    faces = listOf(
        Color(0xFF342B57) to Color(0xFFCDC2FF), Color(0xFF47301F) to Color(0xFFFFC7A3), Color(0xFF1A3F3C) to Color(0xFF9ADFD8),
        Color(0xFF28411C) to Color(0xFFB7E2A5), Color(0xFF4A2434) to Color(0xFFFFB0CF), Color(0xFF3F3618) to Color(0xFFF0D58A),
    ),
)

@Composable
internal fun circleColours(): CircleColours =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) CircleDark else CircleLight

/** Lines exactly as high as said, also a line on its own (Android would use the font's own height there). */
internal val EvenLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** Someone's face in the Circle's colours: on the ring, and in the list of people, where they keep their colour. */
@Composable
internal fun RingAvatar(name: String, colour: Int, size: Dp) {
    val (tint, ink) = circleColours().faces[colour]
    Box(Modifier.size(size).background(tint, CircleShape), contentAlignment = Alignment.Center) { FaceMark(name, ink, size.value / (2 * Circle.FACE)) }
}

/** The letters of a name, or a phone for someone without one. */
@Composable
private fun FaceMark(name: String, ink: Color, scale: Float) {
    if (Naming.looksLikeNumber(name)) Icon(CallIcons.Phone, contentDescription = null, tint = ink, modifier = Modifier.size((26 * scale).dp))
    else FaceLetters(HolderText.initials(name), ink, scale)
}

/** A text size that follows the picture, not the phone's text size: what stands in a circle always fits it. */
@Composable
private fun drawn(size: Float): TextUnit = with(LocalDensity.current) { size.dp.toSp() }

/**
 * The Circle (Y, 2 Jan 2027). The number is there at once. The first time the page opens, the middle then
 * swells a little and the people come out of it one after the other; that is not repeated when you come
 * back to the page. With the phone's animations off, everyone is simply there.
 *  - [go]: the rest of the page is ready, so nothing holds up the movement.
 *  - [onFace]: a tap on someone. [picked] is who the Ask button names, a little bigger than the others;
 *    null where nobody is asked (a contact's page, your own).
 */
@Composable
internal fun NumberCircle(
    view: CircleView,
    scale: Float,
    picked: String?,
    onFace: ((RingFace) -> Unit)?,
    onMore: () -> Unit,
    onMiddle: () -> Unit,
    modifier: Modifier = Modifier,
    go: Boolean = true,
) {
    val colours = circleColours()
    val places = view.faces.size + if (view.more > 0) 1 else 0
    val spots = remember(places) { Circle.places(places) }
    val figures = remember(view.strangers, places) { Circle.figures(view.strangers, places) }
    val tints = remember(view.faces) { Circle.colours(view.faces.map { it.id }, colours.faces.size) }

    var came by rememberSaveable(view.e164) { mutableStateOf(false) }
    val grown = remember(view.e164) { Animatable(if (came) 1f else 0f) }
    val out = remember(view.e164) { Animatable(if (came) 1f else 0f) }
    val someone = places > 0 || figures.isNotEmpty()
    LaunchedEffect(view.e164, go) { if (go) grown.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 320f)) }
    LaunchedEffect(view.e164, go && someone) {
        if (!go || !someone) return@LaunchedEffect
        came = true
        out.animateTo(1f, tween(durationMillis = 900, easing = LinearEasing))
    }

    Box(modifier.fillMaxWidth().height((Circle.HEIGHT * scale).dp).then(if (picked != null) Modifier.selectableGroup() else Modifier)) {
        Rings(colours, scale, view.checking, appeared = { grown.value })
        if (figures.isNotEmpty()) Figures(figures, colours, scale, appeared = { out.value })
        val names = ringNames(view.faces.map { it.name }, places, scale)
        for ((i, face) in view.faces.withIndex()) key(face.id) {
            val (tint, ink) = colours.faces[tints[i]]
            RingPlace(
                spots[i], i, places, scale, colours, tint,
                appeared = { out.value },
                big = picked == face.id,
                label = names[i],
                spoken = face.name + if (face.isNew) ", new" else "",
                isNew = face.isNew,
                selected = if (picked != null) picked == face.id else null,
                onClick = onFace?.let { tap -> { tap(face) } },
            ) { FaceMark(face.name, ink, scale) }
        }
        if (view.more > 0) key("more") {
            RingPlace(
                spots.last(), places - 1, places, scale, colours, colours.more,
                appeared = { out.value }, label = "more", spoken = "${view.more} more people you know", onClick = onMore,
            ) { FaceLetters("+${HolderText.grouped(view.more)}", MaterialTheme.colorScheme.onPrimaryContainer, scale) }
        }
        // Last, so everyone comes out from behind it.
        Middle(view, scale, colours, appeared = { grown.value }, onClick = onMiddle)
    }
}

/** [top]: the upper edge, from the middle of the blue circle. */
private fun BoxScope.place(x: Float, top: Float, scale: Float): Modifier =
    Modifier.align(Alignment.TopCenter).absoluteOffset(x = (x * scale).dp, y = ((Circle.MIDDLE_Y + top) * scale).dp)

/** The people you don't know: small grey figures, drawn together in one go (one by one they made the page slow to open). */
@Composable
private fun Figures(spots: List<Circle.Spot>, colours: CircleColours, scale: Float, appeared: () -> Float) {
    val person = remember { PathParser().parsePathString(CallIcons.SOMEONE).toPath() }
    Canvas(Modifier.fillMaxSize()) {
        val one = scale.dp.toPx()
        for ((i, spot) in spots.withIndex()) {
            val here = ((appeared() - 0.5f - 0.04f * i) / 0.22f).coerceIn(0f, 1f)
            if (here <= 0f) continue
            val at = Offset(size.width / 2 + spot.x * one, (Circle.MIDDLE_Y + spot.y) * one)
            val big = 0.5f + 0.5f * here
            drawCircle(colours.figure, Circle.FIGURE * one * big, at, alpha = here)
            val line = 15f / 24f * one * big                                // the drawing is 24 wide and stands 15 wide
            withTransform({ translate(at.x - 12 * line, at.y - 12 * line); scale(line, line, Offset.Zero) }) {
                drawPath(person, colours.onFigure, alpha = here, style = Stroke(2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
private fun Rings(colours: CircleColours, scale: Float, checking: Boolean, appeared: () -> Float) {
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = (0.35f + 0.65f * appeared()).coerceIn(0f, 1f) }) {
        val middle = Offset(size.width / 2, (Circle.MIDDLE_Y * scale).dp.toPx())
        drawCircle(colours.ring, (Circle.RING * scale).dp.toPx(), middle, style = Stroke(1.5.dp.toPx()))
        drawCircle(colours.outer, (Circle.OUTER * scale).dp.toPx(), middle, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 7.dp.toPx()))))
    }
    // While WhoHas looks the number up, a light runs around the ring.
    AnimatedVisibility(checking, enter = fadeIn(tween(200)), exit = fadeOut(tween(300))) {
        val blue = MaterialTheme.colorScheme.primary
        val turn by rememberInfiniteTransition(label = "checking").animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "turn")
        Canvas(Modifier.fillMaxSize()) {
            val middle = Offset(size.width / 2, (Circle.MIDDLE_Y * scale).dp.toPx())
            val far = (Circle.RING * scale).dp.toPx()
            rotate(turn, middle) {
                drawArc(Brush.sweepGradient(0f to blue.copy(alpha = 0f), 0.28f to blue, center = middle), startAngle = 0f, sweepAngle = 100f,
                    useCenter = false, topLeft = middle - Offset(far, far), size = Size(2 * far, 2 * far), style = Stroke(4.dp.toPx()))
                drawCircle(blue, 5.dp.toPx(), middle + Offset(far * COS_100, far * SIN_100))
            }
        }
    }
}

private val COS_100 = kotlin.math.cos(Math.toRadians(100.0)).toFloat()
private val SIN_100 = kotlin.math.sin(Math.toRadians(100.0)).toFloat()

/** One place on the ring: a face (or "+7") and the name under it. */
@Composable
private fun BoxScope.RingPlace(
    spot: Circle.Spot, order: Int, count: Int, scale: Float, colours: CircleColours, tint: Color,
    appeared: () -> Float,
    label: String,
    spoken: String,
    big: Boolean = false,
    isNew: Boolean = false,
    selected: Boolean? = null,
    onClick: (() -> Unit)?,
    face: @Composable () -> Unit,
) {
    // When one more person has the number, everyone moves over to their new place.
    val x by animateFloatAsState(spot.x, spring(dampingRatio = 0.85f, stiffness = 260f), label = "x")
    val y by animateFloatAsState(spot.y, spring(dampingRatio = 0.85f, stiffness = 260f), label = "y")
    val size by animateFloatAsState(if (big) 1f else Circle.SMALL, spring(dampingRatio = 0.55f, stiffness = 420f), label = "size")
    val tapped = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val source = remember { MutableInteractionSource() }
    val view = LocalView.current
    val tap = onClick?.let { go ->
        {
            // A tiny tick under the finger, where the phone has touch feedback on.
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            scope.launch { tapped.snapTo(0.08f); tapped.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 500f)) }
            go()
        }
    }
    Column(
        Modifier.align(Alignment.TopCenter)
            .absoluteOffset { IntOffset((x * scale).dp.roundToPx(), ((Circle.MIDDLE_Y + y - Circle.FACE) * scale).dp.roundToPx()) }
            .graphicsLayer {
                val here = Circle.arrived(appeared(), order, count)
                translationX = -(x * scale).dp.toPx() * (1 - here)
                translationY = -(y * scale).dp.toPx() * (1 - here)
                transformOrigin = TransformOrigin(0.5f, if (this.size.height > 0) (Circle.FACE * scale).dp.toPx() / this.size.height else 0.5f)
                scaleX = 0.35f + 0.65f * here
                scaleY = scaleX
                alpha = (here * 2f).coerceIn(0f, 1f)
            }
            .then(
                when {
                    tap == null -> Modifier
                    selected != null -> Modifier.selectable(selected, source, indication = null, role = Role.RadioButton, onClick = tap)
                    else -> Modifier.clickable(source, indication = null, role = Role.Button, onClick = tap)
                }
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size((2 * Circle.FACE * scale).dp).graphicsLayer { scaleX = size + tapped.value; scaleY = scaleX }) {
            // The edge in the page's colour: the ring stops just before the face.
            Box(Modifier.fillMaxSize().background(colours.area, CircleShape).padding((3 * scale).dp).clip(CircleShape).background(tint)
                .indication(source, ripple()), contentAlignment = Alignment.Center) { face() }
            if (isNew) Box(Modifier.align(Alignment.TopEnd).absoluteOffset((-2 * scale).dp, (2 * scale).dp).size((17 * scale).dp)
                .background(colours.area, CircleShape).padding((2.5f * scale).dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        }
        val letters = Circle.nameSize(scale, LocalDensity.current.fontScale)
        Text(
            label, fontSize = drawn(letters), lineHeight = drawn(letters * 1.32f), letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier
                .graphicsLayer { translationY = (1f - (1 - size) * Circle.FACE).dp.toPx() * scale }
                .widthIn(max = (Circle.nameWidth(count) * scale).dp)
                // So no ring runs through the letters.
                .drawBehind {
                    val beside = 7.dp.toPx() * scale
                    drawRoundRect(colours.area, Offset(-beside, 0f), Size(this.size.width + 2 * beside, this.size.height), CornerRadius(8.dp.toPx()))
                }
                .semantics { if (spoken != label) contentDescription = spoken },
        )
    }
}

/** The letters in a face; read out as the name under it, not letter by letter. */
@Composable
private fun FaceLetters(letters: String, ink: Color, scale: Float) {
    val size = (if (letters.length > 3) 20f else 26f) * scale
    Text(letters, color = ink, fontSize = drawn(size), lineHeight = drawn(size * 1.2f), letterSpacing = 0.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        softWrap = false, modifier = Modifier.clearAndSetSemantics { })
}

/** The names under the faces, short where there's no room ("Venkatesh" for "Venkatesh Murthy"). */
@Composable
private fun ringNames(names: List<String>, places: Int, scale: Float): List<String> {
    val wide = rememberWidths(FontWeight.SemiBold)
    val letters = Circle.nameSize(scale, LocalDensity.current.fontScale)
    return remember(names, places, letters, scale) {
        val room = Circle.nameWidth(places) * scale
        Circle.shortNames(names.map { if (Naming.looksLikeNumber(it)) it.removePrefix("+91 ") else it }) { wide(it) * letters <= room }
    }
}

/** How wide a text is, for each dp of text size. Asks the font itself: laying each text out first made the page slow to open. */
@Composable
internal fun rememberWidths(weight: FontWeight): (String) -> Float {
    val family = MaterialTheme.typography.bodyLarge.fontFamily
    val features = MaterialTheme.typography.bodyLarge.fontFeatureSettings
    val fonts = LocalFontFamilyResolver.current
    return remember(family, features, fonts, weight) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = fonts.resolve(family, weight).value as? Typeface
            fontFeatureSettings = features
            textSize = 100f
        };
        { text: String -> paint.measureText(text) / 100f * 1.005f }
    }
}

/** The blue circle: the number, or a contact's name over it. A tap copies the number. */
@Composable
private fun BoxScope.Middle(view: CircleView, scale: Float, colours: CircleColours, appeared: () -> Float, onClick: () -> Unit) {
    val bold = rememberWidths(FontWeight.Bold)
    val semi = rememberWidths(FontWeight.SemiBold)
    val (lines, size) = remember(view.e164, view.name, view.mine, bold, semi) {
        fun big(text: String) = Circle.Line(text, bold(text))
        fun small(text: String) = Circle.Line(text, semi(text), small = true)
        val number = Circle.numberLines(view.e164)
        val options = when {
            view.mine -> listOf(listOf(small("Your number")) + number.map(::big))
            view.name == null -> listOf(number.map(::big))
            else -> (1..3).mapNotNull { n -> Circle.nameLines(view.name, n)?.map(::big)?.plus(small(number.joinToString(" "))) }
                .ifEmpty { listOf(number.map(::big)) }
        }
        Circle.best(options) ?: (options.last() to Circle.LEAST)
    }
    val ink = if (view.off) MaterialTheme.colorScheme.onSurface else Color.White
    val edge = when {
        view.off -> null
        view.level == Level.POPULAR -> Color(0xFF9CC3FF)
        view.level == Level.HIGHLY_POPULAR -> LevelGold
        else -> null
    }
    val around: Dp = (4 * scale).dp
    Box(
        place(0f, -Circle.MIDDLE, scale).size((2 * Circle.MIDDLE * scale).dp)
            .graphicsLayer {
                scaleX = 0.88f + 0.12f * appeared()
                scaleY = scaleX
            }
            .clip(CircleShape).background(if (view.off) colours.figure else colours.middle)
            .then(if (edge != null) Modifier.border(around, edge, CircleShape) else Modifier)
            .clickable(onClickLabel = "Copy number", onClick = onClick)
            .semantics { contentDescription = listOfNotNull(if (view.mine) "Your number" else view.name, shown(view.e164)).joinToString(", ") },
        contentAlignment = Alignment.Center,
    ) {
        @Composable
        fun words(text: String, letters: Float, weight: FontWeight, lines: Int = 1) = Text(
            text, color = ink, fontSize = drawn(letters), lineHeight = drawn(letters * Circle.LINE), letterSpacing = 0.sp, fontWeight = weight,
            // With "…" and no wrapping, Android shows one line only: the lines that fit are drawn as they are.
            maxLines = lines, softWrap = false, overflow = if (lines > 1) TextOverflow.Visible else TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = LocalTextStyle.current.copy(lineHeightStyle = EvenLines), modifier = Modifier.widthIn(max = (1.98f * Circle.INSIDE * scale).dp),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val (small, big) = lines.partition { it.small }
            if (view.mine) for (line in small) words(line.text, Circle.LITTLE * scale, FontWeight.SemiBold)
            // One text, so the lines stand as close as in the picture; on their own where each has to be cut with "…".
            if (Circle.fits(lines, size)) words(big.joinToString("\n") { it.text }, size * scale, FontWeight.Bold, big.size)
            else for (line in big) words(line.text, size * scale, FontWeight.Bold)
            if (!view.mine) for (line in small) words(line.text, Circle.LITTLE * scale, FontWeight.SemiBold)
        }
    }
}
