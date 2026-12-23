package app.foundwith.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.withTranslation
import app.foundwith.R
import app.foundwith.core.PhotoWords
import java.io.File
import java.text.BreakIterator
import java.util.UUID

/**
 * Draws the photo that goes to one person with Ask and Tell (Y, 23 Dec 2026), the same in light and
 * dark: the wordmark, a big headline, and a white card with the number and who knows it. Tell has a
 * blue band under that with what WhoHas does; Ask goes to someone who is on it, so it is square and
 * has none. A long name or count gets smaller, then takes a second line; nothing runs out of the
 * picture. The words are [PhotoWords]; this only draws them.
 */
object PersonPhoto {
    const val WIDTH = 1080
    const val HEIGHT = 1080
    const val HEIGHT_WITH_BAND = 1350

    /** One line of text where it was drawn, for the tests. */
    internal class Drawn(val text: String, val box: RectF, val size: Float)

    private const val SIDE = 80f
    private const val INSIDE = WIDTH - 2 * SIDE            // the width of the headline and the card
    private const val CARD_SIDE = 54f
    private const val CIRCLE = 68f
    private const val GAP = 20f
    private const val BAND = 222f

    private val SHORT_LINES = setOf(Character.UnicodeScript.LATIN, Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED)

    private val PAGE = Color.rgb(0xF0, 0xF2, 0xF5)
    private val INK = Color.rgb(0x05, 0x05, 0x05)
    private val BLUE = Color.rgb(0x08, 0x62, 0xF5)

    /** Material's Person and Group signs, on a 24 by 24 square. */
    private const val PERSON = "M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z"
    private const val CROWD = "M16,11c1.66,0 2.99,-1.34 2.99,-3S17.66,5 16,5c-1.66,0 -3,1.34 -3,3s1.34,3 3,3zM8,11c1.66,0 2.99,-1.34 2.99,-3S9.66,5 8,5C6.34,5 5,6.34 5,8s1.34,3 3,3zM8,13c-2.33,0 -7,1.17 -7,3.5L1,19h14v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5zM16,13c-0.29,0 -0.62,0.02 -0.97,0.05 1.16,0.84 1.97,1.97 1.97,3.45L17,19h6v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5z"

    /** The photo as a new file in the cache, for another app to read. Takes a moment: not on the main thread. */
    fun file(context: Context, words: PhotoWords): File {
        val photo = draw(context, words)
        val dir = folder(context)
        clean(dir)
        // A new name each time (an app still reading the last one keeps it), and never the number in it.
        val out = File(dir, "photo-${UUID.randomUUID()}.png")
        out.outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }
        photo.recycle()
        return out
    }

    /** Pictures on their way to another app (res/xml/file_paths.xml shares this folder). */
    fun folder(context: Context): File = File(context.cacheDir, "shared").apply { mkdirs() }

    /** Photos from before today's are done with: they hold someone's number. */
    private fun clean(dir: File, now: Long = System.currentTimeMillis()) {
        dir.listFiles { f -> f.name.startsWith("photo-") && now - f.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
    }

    fun draw(context: Context, words: PhotoWords): Bitmap = draw(context, words, null)

    internal fun draw(context: Context, words: PhotoWords, drawn: MutableList<Drawn>?): Bitmap {
        val bold = ResourcesCompat.getFont(context, R.font.atkinson_hyperlegible_next_bold) ?: Typeface.DEFAULT_BOLD
        val regular = ResourcesCompat.getFont(context, R.font.atkinson_hyperlegible_next_regular) ?: Typeface.DEFAULT
        val height = if (words.band) HEIGHT_WITH_BAND else HEIGHT
        val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
        val page = Page(Canvas(bitmap), drawn)
        page.canvas.drawColor(PAGE)

        val mark = pen(bold, 62f, INK, -0.01f)
        page.line("Who", SIDE, 72f, 62f, mark)
        page.line("Has", SIDE + mark.measureText("Who"), 72f, 62f, pen(bold, 62f, BLUE, -0.01f))

        // The band at the bottom: what WhoHas does.
        val bottom = if (words.band) height - BAND else height.toFloat()
        if (words.band) {
            page.canvas.drawRect(0f, bottom, WIDTH.toFloat(), height.toFloat(), Paint().apply { color = BLUE })
            page.line("Unknown number calling?", SIDE, bottom + 46f, 65f, pen(bold, 58f, Color.WHITE))
            page.line("WhoHas shows who knows it.", SIDE, bottom + 119f, 53f, pen(regular, 46f, Color.WHITE))
        }

        // The headline and the card, in the middle of what is left.
        val big = headline(words.headline, pen(bold, 138f, INK, -0.03f))
        val number = fit(words.number, pen(bold, 92f, INK, -0.01f), INSIDE - 2 * CARD_SIDE, 92f, 48f, 1)
        val known = known(words.known, pen(bold, 48f, BLUE))
        val headLine = big.size * tall(big.lines, 1f)
        val headHeight = headLine * big.lines.size
        val knownLine = known.size * tall(known.lines, 1.1f)
        val rowHeight = maxOf(CIRCLE, knownLine * known.lines.size)
        val cardHeight = 50f + 92f + 32f + rowHeight + 48f
        val top = 134f
        var y = top + (bottom - top - headHeight - 58f - cardHeight) / 2

        big.lines.forEachIndexed { i, text ->
            page.line(text, SIDE, y, headLine, pen(bold, big.size, if (i == 0 && words.blueFirst) BLUE else INK, -0.03f))
            y += headLine
        }
        y += 58f
        page.canvas.drawRoundRect(SIDE, y, WIDTH - SIDE, y + cardHeight, 40f, 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        page.line(number.lines.first(), SIDE + CARD_SIDE, y + 50f, 92f, pen(bold, number.size, INK, -0.01f))
        y += 50f + 92f + 32f
        circle(page, SIDE + CARD_SIDE, y + (rowHeight - CIRCLE) / 2, words, bold)
        var lineTop = y + (rowHeight - knownLine * known.lines.size) / 2
        for (text in known.lines) {
            page.line(text, SIDE + CARD_SIDE + CIRCLE + GAP, lineTop, knownLine, pen(bold, known.size, BLUE))
            lineTop += knownLine
        }
        return bitmap
    }

    /** The headline: each part starts a new line, all in one size; a long name may take up to three. */
    private fun headline(parts: List<String>, pen: TextPaint): Fitted {
        var size = 138f
        while (true) {
            val each = parts.map { fit(it, pen, INSIDE, size, size, 3) }
            val lines = each.flatMap { it.lines }
            val whole = each.none { it.cut } && lines.size <= 4 && lines.size * size * tall(lines, 1f) <= 420f
            if (whole || size <= 72f) return Fitted(lines, size, !whole)
            size -= 3f
        }
    }

    /** Who knows the number: on one line if it can be, else on two. */
    private fun known(text: String, pen: TextPaint): Fitted {
        val width = INSIDE - 2 * CARD_SIDE - CIRCLE - GAP
        return fit(text, pen, width, 48f, 40f, 1).takeUnless { it.cut } ?: fit(text, pen, width, 46f, 32f, 2)
    }

    private class Fitted(val lines: List<String>, val size: Float, val cut: Boolean)

    /** The largest size, from [largest] down to [smallest], at which [text] fits; at the smallest its end may be cut. */
    private fun fit(text: String, pen: TextPaint, width: Float, largest: Float, smallest: Float, maxLines: Int): Fitted {
        var size = largest
        while (true) {
            pen.textSize = size
            val lines = wrap(text, pen, width)
            if (lines.size <= maxLines && lines.all { pen.measureText(it) <= width }) return Fitted(lines, size, false)
            if (size <= smallest) {
                val kept = if (lines.size <= maxLines) lines else lines.take(maxLines - 1) + lines.drop(maxLines - 1).joinToString(" ")
                return Fitted(kept.map { cut(it, pen, width) }, size, true)
            }
            size = maxOf(smallest, size - 1f)
        }
    }

    /** [text], its end left out if it is wider than [width]: whole letters only, with their signs. */
    private fun cut(text: String, pen: TextPaint, width: Float): String {
        if (pen.measureText(text) <= width) return text
        val letters = BreakIterator.getCharacterInstance().apply { setText(text) }
        var end = letters.last()
        while (end > 0) {
            end = letters.previous()
            val shorter = text.substring(0, end).trimEnd() + "…"
            if (pen.measureText(shorter) <= width) return shorter
        }
        return "…"
    }

    private fun wrap(text: String, pen: TextPaint, width: Float): List<String> {
        val lines = ArrayList<String>()
        for (word in text.split(' ').filter { it.isNotEmpty() }) {
            val longer = lines.lastOrNull()?.let { "$it $word" }
            if (longer != null && pen.measureText(longer) <= width) lines[lines.lastIndex] = longer else lines += word
        }
        return lines.ifEmpty { listOf("") }
    }

    /** Names in Indian scripts have signs above and below the letters: they need taller lines than [latin]. */
    private fun tall(lines: List<String>, latin: Float): Float =
        if (lines.all { line -> line.codePoints().allMatch { Character.UnicodeScript.of(it) in SHORT_LINES } }) latin else 1.3f

    private fun circle(page: Page, left: Float, top: Float, words: PhotoWords, bold: Typeface) {
        val half = CIRCLE / 2
        page.canvas.drawCircle(left + half, top + half, half, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLUE })
        val letters = words.initials
        if (letters != null) {
            val pen = pen(bold, 27f, Color.WHITE)
            page.line(letters, left + half - pen.measureText(letters) / 2, top, CIRCLE, pen)
            return
        }
        val sign = PathParser().parsePathString(if (words.crowd) CROWD else PERSON).toPath().asAndroidPath()
        page.canvas.withTranslation(left + half - 21f, top + half - 21f) {
            scale(42f / 24, 42f / 24)
            drawPath(sign, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        }
    }

    private fun pen(face: Typeface, size: Float, ink: Int, spacing: Float = 0f) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = face
        textSize = size
        color = ink
        letterSpacing = spacing
        fontFeatureSettings = "tnum"                       // figures of one width, as in the app
    }

    private class Page(val canvas: Canvas, val drawn: MutableList<Drawn>?) {
        /** [text] in the middle of a line [height] tall that starts at [top]. */
        fun line(text: String, left: Float, top: Float, height: Float, pen: TextPaint) {
            val font = pen.fontMetrics
            val base = top + (height - (font.descent - font.ascent)) / 2 - font.ascent
            canvas.drawText(text, left, base, pen)
            drawn?.add(Drawn(text, RectF(left, top, left + pen.measureText(text), top + height), pen.textSize))
        }
    }
}
