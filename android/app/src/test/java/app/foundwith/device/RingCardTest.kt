package app.foundwith.device

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.foundwith.call.RingPopup
import app.foundwith.core.RingWords
import app.foundwith.core.Ringing
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The card over the ringing screen (22 Dec 2026: with the caller's name), drawn and read. Pictures in build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h800dp-xxhdpi")
class RingCardTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val number = "+917760934418"

    /** The cards under each other on a grey page, as wide as the phone; returns the first. */
    private fun draw(name: String, vararg cards: RingWords): View {
        val gap = (12 * context.resources.displayMetrics.density).toInt()
        val page = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(0x7A, 0x86, 0x90)); setPadding(0, 0, 0, gap) }
        for (words in cards) page.addView(RingPopup.card(context, number, words),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = gap })
        page.measure(View.MeasureSpec.makeMeasureSpec(context.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        page.layout(0, 0, page.measuredWidth, page.measuredHeight)
        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        page.draw(Canvas(bitmap))
        File("build/screens").apply { mkdirs() }.resolve("ring-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return page.getChildAt(0)
    }

    private fun View.said(tag: String): String? = findViewWithTag<TextView>(tag).takeIf { it.visibility == View.VISIBLE }
        ?.text?.toString()?.replace('\u00A0', ' ')

    private fun View.wholeName(): Boolean = findViewWithTag<TextView>("name").run { layout.getEllipsisCount(layout.lineCount - 1) == 0 }

    private val contact = Ringing.words("Dr. Anand (Work)", saved = true, ownerName = null, popularName = null, known = listOf("Priya"), total = 4)
    private val named = Ringing.words(null, saved = false, ownerName = "Ravi Kumar", popularName = null, known = listOf("Priya", "Meena"), total = 5)
    private val stranger = Ringing.words(null, saved = false, ownerName = "HDFC Bank", popularName = null, known = emptyList(), total = 2)
    private val noName = Ringing.words(null, saved = false, ownerName = null, popularName = null, known = listOf("Priya", "Meena"), total = 5)
    private val longName = Ringing.words(null, saved = false, ownerName = "Venkatasubramanian Krishnamoorthy Iyer", popularName = null,
        known = listOf("Lakshmi Aunty", "Dr. Anand (Work)"), total = 23)

    @Test
    fun theNameComesFirstThenWhoKnowsTheNumber() {
        draw("1-light", contact, named, stranger, noName).let {
            assertEquals("Dr. Anand (Work)", it.said("name"))
            assertEquals("WhoHas · +91 77609 34418", it.said("number"))
            assertEquals("Known to Priya and 3 more", it.said("title"))
        }
        draw("2-named", named).let {
            assertEquals("Ravi Kumar  their own name", it.said("name"))
            assertEquals("Known to Priya, Meena and 3 more", it.said("title"))
            assertEquals("5 people on WhoHas · Not popular", it.said("line"))
        }
        draw("3-typed-name-nobody-knows", stranger).let {
            assertEquals("HDFC Bank  their own name", it.said("name"))
            assertEquals(Ringing.NONE_OF_YOURS, it.said("title"))
            assertTrue(it.said("line")!!.endsWith(Ringing.CAREFUL))
        }
    }

    @Test
    fun withoutANameThereIsNoEmptyPlaceForIt() {
        val card = draw("4-no-name", noName)
        assertNull(card.said("name"))
        assertEquals("Known to Priya, Meena and 3 more", card.said("title"))
        assertTrue("shorter without a name", card.height < draw("4b-with-name", named).height)
    }

    @Test
    fun aLongNameWrapsAndKeepsItsTag() {
        val card = draw("5-long-name", longName)
        assertTrue("the tag was cut off", card.wholeName())
        assertTrue(card.said("name")!!.endsWith("their own name"))
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h800dp-night-xxhdpi")
    fun inDarkMode() {
        draw("6-dark", contact, named, stranger, noName)
    }

    @Test
    @Config(sdk = [34], application = Application::class, qualifiers = "w320dp-h800dp-xhdpi")
    fun withLargeTextOnASmallPhone() {
        RuntimeEnvironment.setFontScale(1.6f)
        val card = draw("7-large-text", longName, stranger)
        assertTrue("the tag was cut off", card.wholeName())
    }
}
