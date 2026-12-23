package app.foundwith.device

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import app.foundwith.core.PhotoWords
import app.foundwith.core.Photos
import app.foundwith.ui.PersonPhoto
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The photos that go with Ask and Tell (23 Dec 2026), drawn as the phone draws them. Pictures in build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h800dp-xxhdpi")
class PersonPhotoTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val page = Color.rgb(0xF0, 0xF2, 0xF5)

    /** Draws [words], keeps the picture, and checks that nothing runs out of its place. */
    private fun draw(name: String, words: PhotoWords): List<PersonPhoto.Drawn> {
        val texts = mutableListOf<PersonPhoto.Drawn>()
        val photo = PersonPhoto.draw(context, words, texts)
        File("build/screens").apply { mkdirs() }.resolve("photo-$name.png").outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(1080, photo.width)
        assertEquals(if (words.band) 1350 else 1080, photo.height)
        // The page's edges, the line under the wordmark and the line above the band (or the picture's end) stay empty.
        val end = if (words.band) 1128 else 1080
        for (y in 0 until end) for (x in listOf(4, 40, 76, 1004, 1040, 1076)) assertEquals("$name at $x,$y", page, photo.getPixel(x, y))
        for (y in listOf(142, 150, end - 18, end - 8)) for (x in 80 until 1000) assertEquals("$name at $x,$y", page, photo.getPixel(x, y))
        for (text in texts) {
            val inCard = text.box.left > 81f && text.text != "Has"
            assertTrue("$name: '${text.text}' ends at ${text.box.right}", text.box.right <= if (inCard) 946.5f else 1000.5f)
        }
        // From the top down, no line over another (the letters in the circle stand beside their line).
        val lines = texts.filter { it.text != "Has" && it.text != words.initials }.sortedBy { it.box.top }
        for ((above, below) in lines.zipWithNext()) assertTrue("$name: '${above.text}' over '${below.text}'", above.box.bottom <= below.box.top + 0.5f)
        return texts
    }

    private fun List<PersonPhoto.Drawn>.said(): List<String> = map { it.text }
    private fun List<PersonPhoto.Drawn>.size(text: String): Float = first { it.text == text }.size

    @Test
    fun askLooksAsAgreed() {
        val photo = draw("1-ask", Photos.ask("+919000000072", null, "Kiran Sharma", askedSaved = true, total = 5))
        assertEquals(listOf("Who", "Has", "Whose number", "is this?", "+91 90000 00072", "KS", "Known to you and 4 more"), photo.said())
        assertEquals(138f, photo.size("Whose number"), 0f)
        assertEquals(92f, photo.size("+91 90000 00072"), 0f)
        assertEquals(48f, photo.size("Known to you and 4 more"), 0f)
    }

    @Test
    fun joinLooksAsAgreed() {
        val photo = draw("2-join", Photos.join("+919000000081", others = 64, senderName = "Tarun"))
        assertEquals(listOf("Who", "Has", "Unknown number calling?", "WhoHas shows who knows it.", "65 people", "have your", "number",
            "+91 90000 00081", "T", "Known to Tarun and 64 more"), photo.said())
        assertEquals(138f, photo.size("65 people"), 0f)
        assertEquals(48f, photo.size("Known to Tarun and 64 more"), 0f)
    }

    @Test
    fun theOtherWords() {
        draw("3-ask-not-saved", Photos.ask("+919000000072", null, "Priya", askedSaved = false, total = 5))
        draw("4-ask-only-you", Photos.ask("+919000000072", null, null, askedSaved = true, total = 1))
        draw("5-ask-by-name", Photos.ask("+919000000072", "Raju Sharma", "Priya", askedSaved = true, total = 5))
        draw("6-join-two", Photos.join("+919000000081", others = 1, senderName = "Tarun Kumar"))
        draw("7-join-no-name", Photos.join("+919000000081", others = 64))
        draw("8-join-capped", Photos.join("+919000000081", others = 10_000, lowerBound = true, senderName = "Tarun Kumar"))
    }

    @Test
    fun longNamesAndNumbersFitWithoutBeingCut() {
        val names = listOf("Venkatasubramanian Krishnamoorthy", "Dr. Anand (Work)", "Sri Lakshmi Venkateshwara Traders and Co", "HDFC Bank Relationship Manager Bengaluru",
            "ತರುಣ್ ಕುಮಾರ್", "वेंकटेश्वर राव कृष्णमूर्ति", "طارق محمود", "Lakshmi Aunty 😊", "O’Brien")
        names.forEachIndexed { i, name ->
            for ((kind, photo) in listOf(
                "ask" to draw("9-long-ask-$i", Photos.ask("+919000000072", name, name, askedSaved = true, total = 1_20_000)),
                "join" to draw("9-long-join-$i", Photos.join("+919000000081", others = 1_20_000, senderName = name)))) {
                assertFalse("$kind: $name was cut", photo.any { "…" in it.text })
                assertEquals("$kind: $name", true, photo.joinToString(" ") { it.text }.contains(name))
            }
        }
        // Another country's longest number, a toll-free one and a short one.
        for (number in listOf("+123456789012345", "+971501234567", "+9118004251234", "+91121")) {
            val photo = draw("9-number-${number.length}", Photos.ask(number, null, null, askedSaved = true, total = 3))
            assertFalse("$number was cut", photo.any { "…" in it.text })
        }
    }

    /** Forty wide letters without a space: the end may go, the picture stays whole. */
    @Test
    fun aNameThatCannotFitIsCutInsideTheCard() {
        for ((name, words) in listOf(
            "9-widest" to Photos.join("+919000000081", others = 64, senderName = "W".repeat(40)),
            "9-widest-ask" to Photos.ask("+919000000081", "W".repeat(40), null, askedSaved = true, total = 3))) {
            val cut = draw(name, words).single { it.text.startsWith("WWWWWWWWWW") }.text
            assertTrue("$name: $cut", cut.endsWith("W…"))
        }
    }

    @Test
    fun eachPhotoIsANewFileAndOldOnesGo() {
        val words = Photos.join("+919000000081", others = 64, senderName = "Tarun")
        val first = PersonPhoto.file(context, words)
        val second = PersonPhoto.file(context, words)
        assertNotEquals(first.name, second.name)
        assertTrue("the last one may still be read", first.exists() && second.exists())
        assertFalse("no number in its name", "81" in first.name.replace(Regex("photo-[0-9a-f-]{36}.png"), ""))
        first.setLastModified(System.currentTimeMillis() - 25 * 3600_000L)
        val third = PersonPhoto.file(context, words)
        assertFalse("yesterday's is deleted", first.exists())
        assertTrue(second.exists() && third.exists())
    }
}
