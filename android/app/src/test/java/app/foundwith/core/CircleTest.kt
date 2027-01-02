package app.foundwith.core

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CircleTest {
    private class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        fun far(x: Float, y: Float): Float = hypot(maxOf(left - x, x - right, 0f), maxOf(top - y, y - bottom, 0f))
        fun meets(o: Box) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
    }

    private fun name(p: Circle.Spot, count: Int) =
        Box(p.x - Circle.nameWidth(count) / 2, p.y + Circle.FACE, p.x + Circle.nameWidth(count) / 2, p.y + Circle.FACE + Circle.NAME_HEIGHT)

    /** Every number of people you know with every number of strangers: nobody stands on anybody, or outside the picture. */
    @Test
    fun nobodyOverlaps() {
        for (count in 0..Circle.PLACES) for (strangers in 0..Circle.FIGURES) {
            val at = "$count people, $strangers strangers"
            val people = Circle.places(count)
            val figures = Circle.figures(strangers, count)
            for ((i, p) in people.withIndex()) {
                assertTrue("$at: a face on the number", hypot(p.x, p.y) - Circle.FACE > Circle.MIDDLE + 5)
                assertTrue("$at: a name on the number", name(p, count).far(0f, 0f) > Circle.MIDDLE + 3)
                assertTrue("$at: a name outside", name(p, count).left > -Circle.WIDTH / 2 && name(p, count).right < Circle.WIDTH / 2)
                assertTrue("$at: a name under the picture", Circle.MIDDLE_Y + name(p, count).bottom < Circle.HEIGHT)
                for ((j, q) in people.withIndex()) if (i != j) {
                    assertTrue("$at: two faces", hypot(p.x - q.x, p.y - q.y) > 2 * Circle.FACE + 8)
                    assertTrue("$at: a name on a face", name(p, count).far(q.x, q.y) > Circle.FACE)
                    assertTrue("$at: two names", !name(p, count).meets(name(q, count)))
                }
            }
            for ((i, f) in figures.withIndex()) {
                assertTrue("$at: a figure outside", abs(f.x) + Circle.FIGURE <= Circle.WIDTH / 2)
                assertTrue("$at: a figure above", Circle.MIDDLE_Y + f.y - Circle.FIGURE >= 0)
                for (p in people) {
                    assertTrue("$at: a figure on a face", hypot(f.x - p.x, f.y - p.y) > Circle.FACE + Circle.FIGURE)
                    assertTrue("$at: a figure on a name", name(p, count).far(f.x, f.y) > Circle.FIGURE)
                }
                for ((j, g) in figures.withIndex()) if (i != j) assertTrue("$at: two figures", hypot(f.x - g.x, f.y - g.y) > 2 * Circle.FIGURE)
            }
            // Up to four strangers are always all there.
            assertTrue("$at: only ${figures.size} figures", figures.size == strangers || figures.size >= 4)
        }
    }

    /** The picture Y picked: five people you know, two strangers, upper left and lower right. */
    @Test
    fun thePictureYPicked() {
        val people = Circle.places(5)
        assertEquals(0f, people[0].x, 0.01f); assertEquals(-Circle.RING, people[0].y, 0.01f)
        assertTrue("the second stands on the right", people[1].x > 100 && people[1].y < 0)
        val (a, b) = Circle.figures(2, 5)
        assertTrue(a.x < -140 && a.y < -60)
        assertTrue(b.x > 140 && b.y > 60)
    }

    @Test
    fun upToSixFacesThenAPlus() {
        assertEquals(0, Circle.faces(0, 0))
        assertEquals(5, Circle.faces(5, 5))
        assertEquals(6, Circle.faces(6, 6))
        assertEquals(5, Circle.faces(7, 7))        // and "+2"
        assertEquals(5, Circle.faces(100, 140))    // the server names at most 100
        assertEquals(1, Circle.faces(1, 3))        // two came without a name: "+2"
        assertEquals(0, Circle.faces(0, 2))
    }

    /** The picture never pushes the count and the buttons off a phone, and never gets too small to read. */
    @Test
    fun thePictureFitsThePhone() {
        assertEquals(1f, Circle.scale(393f, 745f, 165f), 0.001f)           // Y's phone
        assertEquals(360 / 393f, Circle.scale(360f, 680f, 165f), 0.001f)   // most phones in India
        val short = Circle.scale(360f, 520f, 165f)                         // 360 x 640 with Android's three buttons
        assertTrue(short * Circle.HEIGHT + 165 <= 520.5f)
        assertEquals(0.66f, Circle.scale(320f, 300f, 165f), 0.001f)
        assertEquals(1.1f, Circle.scale(640f, 1200f, 165f), 0.001f)        // a tablet
    }

    /** Names keep clear of the blue circle at every size of phone and text. */
    @Test
    fun namesFitAtEveryTextSize() {
        for (scale in listOf(0.66f, 0.72f, 0.814f, 0.916f, 1f, 1.1f)) for (text in listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f, 2f)) {
            val size = Circle.nameSize(scale, text)
            val room = (Circle.RING - Circle.FACE - Circle.MIDDLE - 5f) * scale
            assertTrue("$size dp names at $scale and $text text need ${size * 1.3f}, room $room", size * 1.3f <= room + 1.5f)
            assertTrue(size >= 12f)
        }
    }

    @Test
    fun theyComeOutOneAfterTheOther() {
        assertEquals(0f, Circle.arrived(0f, 0, 5), 0.001f)
        assertEquals(1f, Circle.arrived(1f, 4, 5), 0.001f)
        assertTrue(Circle.arrived(0.4f, 0, 5) > Circle.arrived(0.4f, 2, 5))
        assertEquals(0f, Circle.arrived(0.4f, 4, 5), 0.001f)
        var most = 0f
        for (i in 0..100) most = maxOf(most, Circle.arrived(i / 100f, 0, 1))
        assertTrue("a soft overshoot: $most", most > 1.01f && most < 1.12f)
    }

    @Test
    fun theNumberInTheMiddle() {
        assertEquals(listOf("98450", "77120"), Circle.numberLines("+919845077120"))
        assertEquals(listOf("1800 425", "1234"), Circle.numberLines("+9118004251234"))
        assertEquals(listOf("121"), Circle.numberLines("+91121"))
        assertEquals(listOf("56161"), Circle.numberLines("+9156161"))
        assertEquals(listOf("+971501", "234567"), Circle.numberLines("+971501234567"))
    }

    /** About how wide the app's bold letters are, at text size 1. */
    private fun wide(text: String) = text.sumOf { if (it in " .-'lIi1()") 0.33 else if (it in "mwMW") 0.85 else 0.58 }.toFloat()
    private fun line(text: String, small: Boolean = false) = Circle.Line(text, wide(text), small)

    /** What stands in the blue circle always stays inside it, as big as it can be. */
    @Test
    fun theWordsInTheMiddleFit() {
        fun number(e164: String) = Circle.best(listOf(Circle.numberLines(e164).map { line(it) }))!!.second
        assertEquals(27f, number("+919845077120"), 0.01f)                   // as in the picture
        assertEquals(27f, number("+91121"), 0.01f)
        assertTrue(number("+9118004251234") in 20f..26f)
        assertTrue(number("+971501234567") in 20f..27f)
        fun contact(name: String) = Circle.best((1..3).mapNotNull { n -> Circle.nameLines(name, n)?.map { line(it) } }.map { it + line("98450 77120", small = true) })
        assertEquals(27f, contact("Priya")!!.second, 0.01f)
        assertEquals(listOf("Raju", "Plumber", "98450 77120"), contact("Raju Plumber")!!.first.map { it.text })
        assertTrue(contact("Raju Plumber")!!.second >= 22f)
        assertEquals("Vijaya Lakshmi", contact("Vijaya Lakshmi Narasimhamurthy")!!.first[0].text)
        assertTrue(contact("Vijaya Lakshmi Narasimhamurthy")!!.second >= 11f)
        assertNull(contact("Venkatanarasimharajuvaripeta Venkatanarasimharaju"))    // cut with "…" then
        for (size in listOf(14f, 20f, 27f)) assertTrue(!Circle.fits(listOf(line("a line that is far too long")), size))
    }

    @Test
    fun namesAreShortenedByWholeWords() {
        val room = { text: String -> text.length <= 12 }
        assertEquals("Priya Sharma", Circle.shortName("Priya  Sharma ", room))
        assertEquals("Venkatesh", Circle.shortName("Venkatesh Murthy", room))
        assertEquals("Raju Plumber", Circle.shortName("Raju Plumber Koramangala", room))
        assertEquals("Anand", Circle.shortName("Anand - Head Office", { it.length <= 6 }))
        assertNull(Circle.shortName("Dr. Venkateshwaralu", room))              // never only "Dr."
        assertNull(Circle.shortName("Om Prakashnarayan", room))                // nor two letters
        assertNull(Circle.shortName("Lakshminarasimhan", room))
        // Two people who would both read "Priya" keep their whole names, to be cut by the page.
        assertEquals(listOf("Priya Ramakrishnan", "Priya Venkataraman", "Meena Kumari"),
            Circle.shortNames(listOf("Priya Ramakrishnan", "Priya Venkataraman", "Meena Kumari Rao"), room))
    }

    @Test
    fun everyoneOnTheRingHasTheirOwnColour() {
        val ids = (1..6).map { "person-$it" }
        assertEquals(6, Circle.colours(ids, 6).toSet().size)
        assertEquals(Circle.colours(ids.take(3), 6), Circle.colours(ids, 6).take(3))
        assertEquals(Math.floorMod("person-1".hashCode(), 6), Circle.colours(ids, 6)[0])
        assertEquals(8, Circle.colours((1..8).map { "p$it" }, 6).size)
    }

    @Test
    fun namesBreakBetweenWords() {
        assertEquals(listOf("Raju", "Plumber"), Circle.nameLines("Raju Plumber", 2))
        assertEquals(listOf("Dr. Anand", "(Work)"), Circle.nameLines("Dr. Anand (Work)", 2))
        assertEquals(listOf("Vijaya", "Lakshmi", "Narasimhamurthy"), Circle.nameLines("Vijaya Lakshmi Narasimhamurthy", 3))
        assertEquals(listOf("Priya"), Circle.nameLines("  Priya ", 1))
        assertNull(Circle.nameLines("Priya", 2))
        assertNull(Circle.nameLines("", 1))
    }
}
