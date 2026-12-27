package app.foundwith.device

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import app.foundwith.core.DataNotice
import app.foundwith.data.AppState
import app.foundwith.data.CachedCards
import app.foundwith.data.Card
import app.foundwith.ui.AllowCard
import app.foundwith.ui.FoundWithTheme
import app.foundwith.ui.HeroBefore
import app.foundwith.ui.InvitedCard
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The first screen on a 360 x 800 phone with Android's three buttons (OPPO A79, 28 Dec 2026): Allow contacts and Not now
 * stood behind those buttons, and a tap opened the recent apps. Between the search box and those buttons there are 579 dp.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class FirstScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun endsAt(name: String, scale: Float, invited: Boolean = false): Float {
        RuntimeEnvironment.setFontScale(scale)
        val state = AppState(cards = CachedCards(savedAt = 0, totalCards = 0, mine = Card("me", total = 7), cards = emptyList()), loaded = true)
        compose.setContent {
            FoundWithTheme(dark = false) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    Column {
                        if (invited) InvitedCard(listOf("Ravi Kumar"), 1, 7)
                        else HeroBefore(state, "Allow contacts to see who they are.", level = false)
                        AllowCard(onAllow = {}, onHowItWorks = {}, short = true, onNotNow = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // What is sent and who sees it stay on the card, whatever is left off.
        compose.onNodeWithText(DataNotice.CONTACTS_SENT).assertExists()
        compose.onNodeWithText(DataNotice.CONTACTS_SEEN).assertExists()
        val allow = compose.onNodeWithText("Allow contacts").getUnclippedBoundsInRoot().bottom
        val notNow = compose.onNodeWithText("Not now").getUnclippedBoundsInRoot().bottom
        println("first screen at $scale: Allow contacts ends at $allow, Not now at $notNow")
        return maxOf(allow, notNow).value
    }

    @Test
    fun bothButtonsStandAboveAndroidsOwn() {
        val end = endsAt("10-allow-short-phone", 1f)
        assertTrue("the buttons end at $end dp", end < 571.dp.value)
    }

    /** Someone who was invited: their card says how many have the number, so the Your number card isn't shown as well. */
    @Test
    fun withAnInviteToo() {
        val end = endsAt("10-allow-invited", 1f, invited = true)
        assertTrue("the buttons end at $end dp", end < 571.dp.value)
    }

    /** One step larger, they are a short scroll away: 683 dp. The page then ends above Android's buttons, so nothing hides behind them. */
    @Test
    fun withLargerTextTheyAreAShortScrollAway() {
        val end = endsAt("10-allow-short-phone-115", 1.15f)
        assertTrue("the buttons end at $end dp", end < 720.dp.value)
    }
}
