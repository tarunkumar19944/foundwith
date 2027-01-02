package app.foundwith.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The Circle at the top of a number's page (Y, 2 Jan 2027: "I want this"): the number in the middle, the
 * people you know who have it on a ring around it, and people you don't know as small grey figures
 * further out. Here is where everyone stands, in dp from the middle, on a phone 393 dp wide; the page
 * draws the whole picture smaller on smaller phones ([scale]).
 */
object Circle {
    const val WIDTH = 393f
    const val HEIGHT = 416f
    /** The middle of the blue circle, from the top of the picture. */
    const val MIDDLE_Y = 200f
    /** Half the blue circle's width, and how far from its middle the words in it may reach. */
    const val MIDDLE = 67f
    const val INSIDE = 60f
    /** How far from the middle the people you know stand. */
    const val RING = 134f
    /** Half a face's width. */
    const val FACE = 36f
    /** Everyone but the person the Ask button names is a little smaller. */
    const val SMALL = 0.875f
    const val NAME_HEIGHT = 21f
    /** How far out the grey figures stand, and half a figure's width. */
    const val OUTER = 181f
    const val FIGURE = 13f

    /** Places on the ring, and the most grey figures. The exact counts are in the words under the picture. */
    const val PLACES = 6
    const val FIGURES = 8

    data class Spot(val x: Float, val y: Float)

    /**
     * How many faces to show when you know [known] of the people and [listed] of them came with a name:
     * all of them up to six, else five and "+7" on the last place.
     */
    fun faces(listed: Int, known: Int): Int =
        if (known <= PLACES && listed >= known) known.coerceAtLeast(0) else minOf(listed, PLACES - 1).coerceAtLeast(0)

    /** [count] places on the ring, evenly, clockwise from the top. */
    fun places(count: Int): List<Spot> = List(count) { spot(360f / count * it - 90f, RING) }

    /** How wide a name under a face may be with [count] people on the ring: the fewer, the more room. */
    fun nameWidth(count: Int): Float = when {
        count <= 2 -> 170f
        count == 3 -> 138f
        count <= 5 -> 108f
        else -> 92f
    }

    /** Where the grey figures stand: never on a face, a name or each other. At most [FIGURES], fewer when there's no room. */
    fun figures(strangers: Int, places: Int): List<Spot> {
        val people = places(places)
        val names = nameWidth(places)
        val chosen = ArrayList<Spot>()
        for (angle in FIGURE_ANGLES) {
            if (chosen.size >= minOf(strangers, FIGURES)) break
            val here = spot(angle.toFloat(), OUTER)
            if (people.all { clear(here, it, names) } && chosen.all { hypot(here.x - it.x, here.y - it.y) >= 4 * FIGURE }) chosen += here
        }
        return chosen
    }

    /** The first ones as in the picture Y picked, then the gaps that are left; straight to the sides last, where the page ends. */
    private val FIGURE_ANGLES = listOf(210, 25, 155, 330, 90, 240, 300, 60, 120, 270, 45, 135, 75, 105, 225, 315, 255, 285,
        195, 345, 15, 165, 0, 180)

    private fun spot(degrees: Float, far: Float): Spot {
        val a = degrees * PI / 180
        return Spot((cos(a) * far).toFloat(), (sin(a) * far).toFloat())
    }

    private fun clear(figure: Spot, person: Spot, names: Float): Boolean {
        if (hypot(figure.x - person.x, figure.y - person.y) < FACE + FIGURE + 4f) return false
        val under = person.y + FACE                                          // the name stands right under the face
        val dx = (abs(figure.x - person.x) - names / 2).coerceAtLeast(0f)
        val dy = maxOf(under - figure.y, figure.y - (under + NAME_HEIGHT), 0f)
        return hypot(dx, dy) >= FIGURE + 3f
    }

    /**
     * How big the picture is drawn: as wide as the phone, and never so tall that the count and the two
     * buttons under it ([below] dp) fall off a short screen. [width] and [height]: the space under the top bar.
     */
    fun scale(width: Float, height: Float, below: Float): Float =
        minOf(width / WIDTH, (height - below) / HEIGHT).coerceIn(0.66f, 1.1f)

    /** The size of the names: they grow with the phone's text size only as far as they fit under a face. */
    fun nameSize(scale: Float, fontScale: Float): Float =
        (15f * (0.5f + 0.5f * scale) * fontScale.coerceIn(0.85f, 1.25f)).coerceIn(12f, maxOf(12f, 18f * scale))

    /**
     * How far place number [order] of [count] has come out of the middle when [done] (0 to 1) of the whole
     * movement is over: 0 in the middle, 1 on its place, a little beyond it on the way.
     */
    fun arrived(done: Float, order: Int, count: Int): Float {
        val wait = if (count <= 1) 0f else 0.45f * order / (count - 1)
        val t = ((done - wait) / 0.55f).coerceIn(0f, 1f) - 1f
        return 1f + t * t * (2.4f * t + 1.4f)
    }

    /** Each person's colour: their own, from their id, unless someone before them on the ring has it. */
    fun colours(ids: List<String>, colours: Int): List<Int> {
        val taken = HashSet<Int>()
        return ids.map { id ->
            var c = Math.floorMod(id.hashCode(), colours)
            if (taken.size < colours) while (c in taken) c = (c + 1) % colours
            c.also { taken += it }
        }
    }

    // ------------------------------------------------------------ the words

    /** A line in the blue circle. [wide]: its width at text size 1. [small]: the little number under a name, "Your number". */
    data class Line(val text: String, val wide: Float, val small: Boolean = false)

    /** The words in the middle: their size, the smallest they get, a [Line.small] line, and the room a line takes. */
    const val BIG = 27f
    const val LEAST = 11f
    const val LITTLE = 13f
    const val LINE = 1.16f

    /** Whether [lines], the big ones at [size], stay inside the blue circle. */
    fun fits(lines: List<Line>, size: Float): Boolean {
        var y = -lines.sumOf { height(it, size).toDouble() }.toFloat() / 2
        for (line in lines) {
            val tall = height(line, size)
            val text = if (line.small) LITTLE else size
            val far = abs(y + tall / 2) + 0.36f * text                       // the corner of the letters that is furthest out
            if (far >= INSIDE || line.wide * text / 2 > sqrt(INSIDE * INSIDE - far * far)) return false
            y += tall
        }
        return true
    }

    fun height(line: Line, size: Float): Float = LINE * if (line.small) LITTLE else size

    /** The first of [options] that fits at the biggest size, with that size; null when none fits even at [LEAST]. */
    fun best(options: List<List<Line>>): Pair<List<Line>, Float>? {
        var size = BIG
        while (size >= LEAST) {
            options.firstOrNull { fits(it, size) }?.let { return it to size }
            size -= 0.5f
        }
        return null
    }

    /** The number in the middle: "98450" over "77120", "1800 425" over "1234", "121" on one line. */
    fun numberLines(e164: String): List<String> {
        val shown = PhoneNumbers.display(e164).removePrefix("+91 ")
        val parts = shown.split(' ')
        return when {
            parts.size >= 3 -> listOf(parts.dropLast(1).joinToString(" "), parts.last())
            parts.size == 2 -> parts
            shown.length > 8 -> listOf(shown.take((shown.length + 1) / 2), shown.drop((shown.length + 1) / 2))
            else -> parts
        }
    }

    /** [name] on [lines] lines, broken between words so the longest line is as short as it can be; null with too few words. */
    fun nameLines(name: String, lines: Int): List<String>? {
        val words = name.trim().split(SPACES).filter { it.isNotEmpty() }
        if (words.size < lines || words.isEmpty()) return null
        if (lines == 1) return listOf(words.joinToString(" "))
        return (1..words.size - lines + 1).mapNotNull { first ->
            nameLines(words.drop(first).joinToString(" "), lines - 1)?.let { listOf(words.take(first).joinToString(" ")) + it }
        }.minByOrNull { option -> option.maxOf { it.length } }
    }

    /**
     * [name] as it fits a small place: whole, else without its last words ("Venkatesh" for "Venkatesh
     * Murthy"); null when no short form fits or makes sense ("Dr.", "Om"): then it is cut with "…".
     */
    fun shortName(name: String, fits: (String) -> Boolean): String? {
        val words = name.trim().split(SPACES)
        if (fits(words.joinToString(" "))) return words.joinToString(" ")
        for (n in words.size - 1 downTo 1) {
            if (words[n - 1].endsWith(".")) continue                         // "Dr." of "Dr. Anand Rao"
            val short = words.take(n).joinToString(" ").trimEnd { !it.isLetterOrDigit() && it != ')' }
            if (short.length >= 4 && fits(short)) return short
        }
        return null
    }

    /** The names under the faces: short where they don't fit, and whole again (to be cut with "…") where two would read the same. */
    fun shortNames(names: List<String>, fits: (String) -> Boolean): List<String> {
        val short = names.map { shortName(it, fits) ?: it }
        return names.mapIndexed { i, name ->
            if (short[i] != name && short.indices.any { it != i && short[it].equals(short[i], ignoreCase = true) }) name else short[i]
        }
    }

    private val SPACES = Regex("""\s+""")
}
