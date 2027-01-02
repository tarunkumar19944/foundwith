package app.foundwith.device

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import app.foundwith.core.AskOrder
import app.foundwith.core.CallEvent
import app.foundwith.core.CallType
import app.foundwith.core.KnownPerson
import app.foundwith.core.NameSource
import app.foundwith.core.ShownName
import app.foundwith.data.Card
import app.foundwith.ui.FoundWithTheme
import app.foundwith.ui.IST
import app.foundwith.ui.LinkJoin
import app.foundwith.ui.Meaning
import app.foundwith.ui.NumberActions
import app.foundwith.ui.NumberInfo
import app.foundwith.ui.NumberPage
import app.foundwith.ui.PeopleList
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The texts on the page that are cut off: with "…", or without their last line. */
private fun cutTexts(compose: androidx.compose.ui.test.junit4.ComposeTestRule): List<String> =
    compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val layout = results.firstOrNull() ?: return@mapNotNull null
        val text = layout.layoutInput.text.text
        text.takeIf { layout.lineCount < text.count { c -> c == '\n' } + 1 || (0 until layout.lineCount).any(layout::isLineEllipsized) }
    }

/**
 * The number's page with the Circle (Y, 2 Jan 2027: "I want this"), drawn in every case it can be in:
 * the words are there, the faces answer to a tap, and circle-*.png show how it looks.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w393dp-h831dp-xxhdpi")
class NumberPageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val number = "+919845077120"
    private fun at(daysAgo: Long, h: Int, m: Int) = ZonedDateTime.of(LocalDate.now(IST).minusDays(daysAgo), LocalTime.of(h, m), IST).toInstant().toEpochMilli()

    private fun people(vararg names: String): List<KnownPerson> = names.mapIndexed { i, name ->
        KnownPerson(id = "p$i-$name", name = name, e164 = "+9198450000%02d".format(i), inContacts = true, starred = i == 0)
    }

    private val five = people("Kiran Sir", "Arjun", "Meena", "Priya", "Ravi")

    private fun info(known: List<KnownPerson> = five, strangers: Int = 2, calls: List<CallEvent> = missed(2)): NumberInfo {
        val total = known.size + strangers
        return NumberInfo(e164 = number, name = ShownName("+91 98450 77120", NameSource.NUMBER),
            card = Card("r", total = total, knownCount = known.size), people = AskOrder.order(known), calls = calls)
    }

    private fun missed(n: Int) = List(n) { i -> CallEvent(i.toLong(), "9845077120", CallType.MISSED, at = if (i == 0) at(0, 0, 1) else at(4L + i, 16, 5)) }

    private fun contact(name: String, known: List<KnownPerson>, strangers: Int, canTell: Boolean = false) =
        info(known, strangers, emptyList()).copy(name = ShownName(name, NameSource.CONTACT), saved = true, canTell = canTell)

    /** Draws the page; nothing on it may be cut off but [cut]. */
    private fun page(name: String, dark: Boolean = false, cut: List<String> = emptyList(), content: @Composable () -> Unit) {
        compose.setContent {
            FoundWithTheme(dark = dark) { Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) { content() } }
        }
        compose.waitForIdle()
        draw(name)
        assertEquals("cut off on $name", cut, cutTexts(compose))
    }

    private fun draw(name: String) {
        val root: View = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "circle-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val dots: @Composable () -> Unit = { IconButton(onClick = {}) { Icon(Icons.Filled.MoreVert, contentDescription = "More") } }

    private fun shows(text: String) = assertTrue("'$text' isn't there", compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    private fun never(text: String) = compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).assertCountEquals(0)

    /** The picture Y picked: five people you know around the number, two you don't, Ask and Call back. */
    @Test
    fun thePictureYPicked() {
        var asked: KnownPerson? = null
        var called = 0
        var copied = 0
        page("01-stranger") { NumberPage(info(), NumberActions(ask = { asked = it }, call = { called++ }, copy = { copied++ }), dots) }
        for (text in listOf("98450\n77120", "Kiran Sir", "Arjun", "Meena", "Priya", "Ravi", "7 people have this number", "You know 5 of them", "Not popular",
            "Ask Kiran Sir", "Call back", "Your calls with this number", "What does this mean?")) shows(text)
        compose.onAllNodesWithText("Missed call").assertCountEquals(2)
        compose.onNodeWithText("Ask Kiran Sir").assertIsDisplayed().performClick()
        assertEquals("Kiran Sir", asked?.name)
        // A tap on another face: the button asks that person instead.
        compose.onNodeWithText("Priya").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Priya").assertIsSelected()
        draw("02-another-face")
        compose.onNodeWithText("Ask Priya").performClick()
        assertEquals("Priya", asked?.name)
        compose.onNodeWithText("Call back").performClick()
        assertEquals(1, called)
        compose.onNodeWithContentDescription("Copy number").performClick()
        compose.onNodeWithContentDescription("+91 98450 77120").performClick()          // the number in the middle
        assertEquals(2, copied)
    }

    /** People come out of the number one after the other: in the middle at first, all there at the end. */
    @Test
    fun theyComeOutOfTheNumber() {
        compose.mainClock.autoAdvance = false
        compose.setContent { FoundWithTheme(dark = false) { Surface(Modifier.fillMaxSize()) { NumberPage(info(), NumberActions(), dots) } } }
        for ((i, step) in listOf(16L, 48L, 128L, 128L, 160L, 200L, 240L, 400L).withIndex()) {
            compose.mainClock.advanceTimeBy(step)
            draw("03-opening-${i + 1}")
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Ravi").assertIsDisplayed()
    }

    @Test
    fun whenNobodyHasIt() {
        page("04-nobody") { NumberPage(info(emptyList(), 0, missed(1)), NumberActions(), dots) }
        shows("No one on WhoHas has this number yet"); shows("When someone who has it joins, it shows here."); shows("Call back")
        never("Ask"); never("You know"); never("Not popular")
    }

    @Test
    fun whenYouKnowNoneOfThem() {
        page("05-strangers-only") { NumberPage(info(emptyList(), 14, emptyList()).copy(up = "+3 today"), NumberActions(), dots) }
        shows("14 people have this number"); shows("You don't know any of them"); shows("Popular"); shows("+3 today"); shows("Call")
        never("Ask"); never("Your calls")
    }

    @Test
    fun onePersonYouKnow() {
        page("06-one-person") { NumberPage(info(people("BalaTest"), 0, missed(1)).copy(newPeople = setOf("p0-BalaTest"), news = "Now known to BalaTest · 10:42 am"), NumberActions(), dots) }
        shows("1 person has this number"); shows("You know 1 of them"); shows("Ask BalaTest"); shows("Now known to BalaTest · 10:42\u00A0am")
        compose.onNodeWithContentDescription("BalaTest, new", useUnmergedTree = true).assertExists()
    }

    /** More people than the ring has places: five of them and "+7", which opens the list, as the line does. */
    @Test
    fun moreThanSixPeople() {
        val twelve = people("Amma", "Deepa Nair", "Farhan", "Gopal Krishnan", "Harish", "Imran", "Jyothi", "Kavya", "Lokesh", "Manju", "Naveen", "Om")
        var opened = 0
        val many = info(twelve, 52, missed(17)).copy(name = ShownName("Mahesh Electricals", NameSource.POPULAR), card = Card("r", total = 64, knownCount = 12, popularName = "Mahesh Electricals", popularNamePeople = 5))
        page("07-many") { NumberPage(many, NumberActions(people = { opened++ }), dots) }
        compose.onNodeWithContentDescription("7 more people you know", useUnmergedTree = true).assertExists()
        shows("more"); shows("64 people have this number"); shows("You know 12 of them"); shows("Highly popular")
        shows("5 people know it as “Mahesh Electricals”"); shows("See all 17")
        compose.onNodeWithText("more").performClick()
        compose.onNodeWithText("You know 12 of them").performClick()
        assertEquals(2, opened)
        never("98450 77120")
        compose.onNodeWithText("See all 17").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Missed call").assertCountEquals(17)
        compose.onNodeWithText("What does this mean?").performScrollTo()
        compose.waitForIdle()
        draw("08-many-scrolled")                                                        // the number now stands in the bar
        compose.onAllNodesWithText("98450 77120").assertCountEquals(1)
    }

    @Test
    fun theListOfPeople() {
        var asked = ""
        page("09-people-list", cut = listOf("Vijaya Lakshmi Narasimhamurthy")) { PeopleList(info(people("Amma", "Deepa Nair", "Farhan", "Vijaya Lakshmi Narasimhamurthy"), 52), onAsk = { asked = it.name }, onOpen = {}) }
        shows("You know 4 of them"); shows("In your contacts · favourite"); shows("+52 more people you don't know")
        compose.onAllNodesWithText("Ask").onFirst().performClick()
        assertEquals("Amma", asked)
    }

    /** A contact: their name in the middle; who else has the number; Tell when they aren't on WhoHas. */
    @Test
    fun aContact() {
        var opened = ""
        var told by mutableStateOf(false)
        page("10-contact") { NumberPage(contact("Raju Plumber", people("Priya Sharma", "Venkatesh Murthy"), 12, canTell = true).copy(told = told),
            NumberActions(open = { opened = it }, tell = { told = true }), dots) }
        for (text in listOf("Raju\nPlumber", "98450 77120", "14 people have this number", "You know 2 of them", "Popular", "Call", "Raju Plumber isn't on WhoHas yet",
            "Their number is with 14 people on WhoHas. Let them know.", "Tell Raju Plumber on WhatsApp")) shows(text)
        never("Ask")
        compose.onNodeWithText("Priya Sharma").performClick()                            // nobody to ask here: her own page
        assertEquals("+919845000000", opened)
        compose.onNodeWithText("Tell Raju Plumber on WhatsApp").performScrollTo().performClick()
        compose.waitForIdle()
        shows("Told")
    }

    @Test
    fun aContactOnlyYouHave() {
        page("11-contact-nobody-else") { NumberPage(contact("Vijaya Lakshmi Narasimhamurthy", emptyList(), 0, canTell = true), NumberActions(), dots) }
        shows("No one else on WhoHas has it yet"); shows("Vijaya Lakshmi\nNarasimhamurthy"); shows("Tell Vijaya Lakshmi Narasimhamurthy on WhatsApp")
    }

    @Test
    fun yourOwnNumber() {
        var shared = 0
        val mine = info(people("Priya Sharma", "Kiran Sir", "Meena"), 20, emptyList()).copy(mine = true, name = ShownName("Your number", NameSource.CONTACT), up = "+5 this week",
            joins = listOf(LinkJoin("r1", "+919845011111", "Ravi Kumar", true, 1L)), reach = 130)
        page("12-your-number") { NumberPage(mine, NumberActions(share = { shared++ })) }
        for (text in listOf("Your number", "23 people have your number", "You know 3 of them", "+5 this week", "27 more people and you’re Highly popular", "Share in group", "Invite friends")) shows(text)
        never("Call"); never("Your calls")
        compose.onNodeWithText("Share in group").performClick()
        assertEquals(1, shared)
    }

    /** Before anyone has your number: how far Popular is, never "no one" (Y, 30 Nov 2026). */
    @Test
    fun yourOwnNumberOnTheFirstDay() {
        page("13-your-number-first-day") { NumberPage(info(emptyList(), 0, emptyList()).copy(mine = true, name = ShownName("Your number", NameSource.CONTACT), reach = 130), NumberActions()) }
        shows("10 more people and you’re Popular"); shows("Share WhoHas so people you know can find you."); shows("Share in group")
        never("No one")
    }

    /** Nobody is said not to be on WhoHas before the answer is in. */
    @Test
    fun aContactWhileChecking() {
        page("24-contact-checking") { NumberPage(contact("Raju Plumber", emptyList(), 0, canTell = true).copy(card = null, checking = true), NumberActions(), dots) }
        shows("Checking…"); never("isn't on WhoHas"); never("Tell ")
    }

    /** While WhoHas looks, and when it couldn't: never that no one has the number. */
    @Test
    fun checkingThenTheAnswer() {
        var now by mutableStateOf(info(emptyList(), 0, missed(1)).copy(card = null, checking = true))
        page("14-checking") { NumberPage(now, NumberActions(), dots) }
        shows("Checking…"); never("No one"); shows("Call back")
        now = now.copy(checking = false, problem = "No internet. Connect and try again.", canCheckAgain = true)
        compose.waitForIdle()
        draw("15-could-not-check")
        shows("Couldn't check this number"); shows("No internet. Connect and try again."); shows("Check again"); never("No one")
        now = info(calls = missed(1))
        compose.waitForIdle()
        shows("7 people have this number"); never("Check again")
        now = now.copy(searchedAt = at(0, 0, 1), calls = emptyList(), name = ShownName("Ravi Kumar", NameSource.THEIR_OWN))
        compose.waitForIdle()
        draw("16-searched")
        shows("Searched 12:01\u00A0am"); shows("Check again"); shows("Their own name: Ravi Kumar")
    }

    @Test
    fun hiddenAndBlocked() {
        var unblocked = 0
        var now by mutableStateOf(info().copy(card = null, people = emptyList(), takenOut = true))
        page("17-hidden") { NumberPage(now, NumberActions(unblock = { unblocked++ })) }
        shows("Hidden by the owner"); shows("They removed this number from WhoHas."); never("Ask"); never("people have")
        now = contact("Ravi Kumar", five, 2).copy(blocked = true)
        compose.waitForIdle()
        draw("18-blocked")
        shows("Blocked"); shows("You don't see each other on WhoHas."); never("people have"); never("Kiran Sir")
        compose.onNodeWithText("Unblock").performClick()
        assertEquals(1, unblocked)
    }

    @Test
    fun inDarkMode() {
        page("19-dark", dark = true) { NumberPage(info().copy(news = "3 more people have this number · now 7 · 10:42 am"), NumberActions(), dots) }
        shows("Ask Kiran Sir")
    }

    @Test
    fun inDarkModeAContact() {
        page("20-dark-contact", dark = true) { NumberPage(contact("Meena", people("Amma", "Farhan", "Harish", "Kavya", "Lokesh", "Manju"), 64, canTell = true), NumberActions(), dots) }
        shows("70 people have this number"); shows("Manju")
    }

    /** What each page explains, with how popular the number is beside yours. */
    @Test
    fun theMeaningSheet() {
        page("21-meaning") { Meaning(info().card, info().name, mine = false, mineTotal = 23, onDone = {}, compare = true) }
        shows("7 people have this number."); shows("You know 5 of them."); shows("Your number is ahead of this one."); shows("OK")
    }

    /** Long names: short on the ring and on the button, whole for who reads the screen aloud. */
    @Test
    fun longNames() {
        val long = people("Vijaya Lakshmi Narasimhamurthy", "Dr. Venkateshwaralu Reddy", "Priya Ramakrishnan", "Priya Venkataraman", "Raju Plumber Koramangala", "Lakshminarasimhan")
        page("22-long-names", cut = listOf("Dr. Venkateshwaralu Reddy", "Lakshminarasimhan", "Priya Ramakrishnan", "Priya Venkataraman")) { NumberPage(info(long, 8).copy(e164 = "+9118004251234", name = ShownName("1800 425 1234", NameSource.NUMBER)), NumberActions(), dots) }
        shows("Ask Vijaya Lakshmi"); shows("1800 425\n1234"); shows("Raju"); shows("Vijaya")
        compose.onNodeWithContentDescription("Vijaya Lakshmi Narasimhamurthy", useUnmergedTree = true).assertExists()
    }

    @Test
    fun peopleWithoutANameAndOtherCountries() {
        val some = people("Amma", "+91 98450 11111")
        page("23-no-name") { NumberPage(info(some, 1).copy(e164 = "+971501234567"), NumberActions(), dots) }
        shows("98450 11111"); shows("Ask Amma"); shows("+971501\n234567")
        compose.onNodeWithText("98450 11111").performClick()
        compose.waitForIdle()
        shows("Ask 98450 11111")
    }
}

/** The same page on other phones: nothing is cut off, overlaps or falls out of sight. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class NumberPageOnOtherPhonesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun info(vararg names: String, strangers: Int = 2): NumberInfo {
        val known = names.mapIndexed { i, n -> KnownPerson(id = "q$i-$n", name = n, e164 = "+9198450000%02d".format(i), inContacts = true, starred = i == 0) }
        return NumberInfo(e164 = "+919845077120", name = ShownName("+91 98450 77120", NameSource.NUMBER), card = Card("r", total = known.size + strangers, knownCount = known.size),
            people = AskOrder.order(known), calls = listOf(CallEvent(1, "9845077120", CallType.MISSED, at = System.currentTimeMillis()),
                CallEvent(2, "9845077120", CallType.OUTGOING, at = System.currentTimeMillis() - 3 * 86_400_000L), CallEvent(3, "9845077120", CallType.ANSWERED, at = System.currentTimeMillis() - 4 * 86_400_000L, duration = 754)))
    }

    private fun draw(name: String, text: Float, page: NumberInfo) {
        RuntimeEnvironment.setFontScale(text)
        compose.setContent { FoundWithTheme(dark = false) { Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) { NumberPage(page, NumberActions()) } } }
        compose.waitForIdle()
        val root: View = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/screens").mkdirs()
        File("build/screens/circle-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals("cut off on $name", emptyList<String>(), cutTexts(compose))
    }

    private val buttons = hasClickAction() and SemanticsMatcher("has words") { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text.startsWith("Ask ") || t.text == "Call back" } == true }

    /** Most phones in India, and a short one with Android's three buttons: both buttons in sight without scrolling. */
    @Config(qualifiers = "w360dp-h760dp-xhdpi")
    @Test fun aPhone360Wide() { draw("30-360x760", 1f, info("Kiran Sir", "Arjun", "Meena", "Priya Sharma", "Ravi")); inSight() }

    /** 360 x 640 with Android's three buttons and its status bar. */
    /** Your own number on a narrow phone: "Share in group" on one line, without its symbol. */
    @Config(qualifiers = "w360dp-h760dp-xhdpi")
    @Test fun yourNumberOnANarrowPhone() {
        draw("36-your-number-360", 1f, info("Priya Sharma", strangers = 2).copy(mine = true, calls = emptyList(), name = ShownName("Your number", NameSource.CONTACT), reach = 4))
        val share = compose.onNodeWithText("Share in group").fetchSemanticsNode().size.height
        val invite = compose.onNodeWithText("Invite friends").fetchSemanticsNode().size.height
        assertEquals("one line each", invite, share)
    }

    @Config(qualifiers = "w360dp-h568dp-xhdpi")
    @Test fun aShortPhone() { draw("31-360x568", 1f, info("Kiran Sir", "Arjun", "Meena", "Priya Sharma", "Ravi", "Venkatesh Murthy", strangers = 9)); inSight() }

    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun aSmallPhone() { draw("32-320x568", 1f, info("Kiran Sir", "Arjun", "Meena", "Priya Sharma", "Ravi")); inSight() }

    @Config(qualifiers = "w393dp-h1100dp-xhdpi")
    @Test fun largeText() { draw("33-text-130", 1.3f, info("Kiran Sir", "Arjun", "Meena", "Priya Sharma", "Ravi")); both() }

    @Config(qualifiers = "w320dp-h1300dp-xhdpi")
    @Test fun largestTextOnASmallPhone() { draw("34-text-200-small", 2f, info("Vijaya Lakshmi Narasimhamurthy", "Arjun", "Meena", "Priya Sharma", "Ravi")); both() }

    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    @Test fun sideways() { draw("35-sideways", 1f, info("Kiran Sir", "Arjun", "Meena", "Priya Sharma", "Ravi")); both() }

    private fun inSight() {
        val shown = compose.onAllNodes(buttons)
        shown.assertCountEquals(2)
        val root = compose.activity.window.decorView.height
        for (node in shown.fetchSemanticsNodes()) {
            val ends = node.positionInRoot.y + node.size.height                        // also what the screen cuts off
            assertTrue("a button ends at $ends of $root", ends <= root)
        }
    }

    private fun both() {
        compose.onAllNodes(buttons).assertCountEquals(2)
        compose.onNodeWithText("What does this mean?").performScrollTo().assertIsDisplayed()
        compose.onAllNodes(hasText("Arjun")).onFirst().assertExists()
    }
}
