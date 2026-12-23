package app.foundwith.device

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import app.foundwith.core.KnownPerson
import app.foundwith.core.Messages
import app.foundwith.data.Card
import app.foundwith.data.Holder
import app.foundwith.ui.PersonPhoto
import app.foundwith.ui.askPerson
import app.foundwith.ui.tellPerson
import java.io.File
import java.lang.reflect.Modifier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Where Ask and Tell go (23 Dec 2026): WhatsApp with a photo for one person, else a text message. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h800dp-xxhdpi")
class SendPhotoTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val link = "https://whohas-app.web.app/i/A7KQ2M"
    private val number = "+919000000072"
    private val kiran = KnownPerson("h1", "Kiran Sir", "+919845011111", inContacts = true, ownName = "Kiran Sharma", saved = true)
    private val card = Card("r1", total = 5, known = listOf(Holder("h1", "Kiran Sharma", known = true, saved = true)), knownCount = 1)

    /** Starting an app that isn't installed fails, as on a phone. */
    @Before
    fun likeAPhone() {
        shadowOf(context).checkActivities(true)
        // Every test has a new cache folder, but FileProvider keeps the folders of the first one for good.
        FileProvider::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && Map::class.java.isAssignableFrom(it.type) }
            .forEach { it.isAccessible = true; (it.get(null) as MutableMap<*, *>).clear() }
    }

    private fun install(app: String, filter: IntentFilter) {
        val packages = shadowOf(context.packageManager)
        packages.installPackage(PackageInfo().apply { packageName = app; applicationInfo = ApplicationInfo().apply { packageName = app } })
        val screen = ComponentName(app, "$app.Open")
        packages.addActivityIfNotPresent(screen)
        packages.addIntentFilterForActivity(screen, filter.apply { addCategory(Intent.CATEGORY_DEFAULT) })
    }

    private fun installWhatsApp(app: String = "com.whatsapp") = install(app, IntentFilter(Intent.ACTION_SEND).apply { addDataType("image/*") })
    private fun installMessages() = install("com.android.messages", IntentFilter(Intent.ACTION_SENDTO).apply { addDataScheme("smsto") })
    private fun started(): Intent = shadowOf(context).nextStartedActivity ?: throw AssertionError("nothing opened")

    /** What WhatsApp gets: the right person, the text, and a picture it may read. Returns the picture's file. */
    private fun toWhatsApp(sent: Intent, app: String, person: String?, text: String): File {
        assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals(app, sent.`package`)
        assertEquals("image/png", sent.type)
        assertEquals(person?.let { "$it@s.whatsapp.net" }, sent.getStringExtra("jid"))
        assertEquals(text, sent.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue("WhatsApp may not read the picture", sent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        @Suppress("DEPRECATION") val uri = sent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("${context.packageName}.files", uri.authority)
        assertEquals(uri, sent.clipData!!.getItemAt(0).uri)
        val file = File(PersonPhoto.folder(context), uri.lastPathSegment!!)
        assertTrue("no picture at $uri", file.exists())
        return file
    }

    private fun size(file: File): Pair<Int, Int> = BitmapFactory.decodeFile(file.path).let { it.width to it.height }

    @Test
    fun askGoesToThatPersonOnWhatsAppWithAPhoto() = runBlocking {
        installWhatsApp()
        context.askPerson(number, kiran, card)
        val photo = toWhatsApp(started(), "com.whatsapp", "919845011111", "Hi, do you know whose number this is?\n+91 90000 00072")
        assertEquals(1080 to 1080, size(photo))
        assertNull("only one thing opens", shadowOf(context).nextStartedActivity)
    }

    @Test
    fun askWithoutThePersonsNumberLetsYouPickThem() = runBlocking {
        installWhatsApp()
        context.askPerson(number, kiran.copy(e164 = null), card)
        toWhatsApp(started(), "com.whatsapp", null, Messages.ask(number))
        Unit
    }

    @Test
    fun tellGoesWithAPhotoAndTheLink() = runBlocking {
        installWhatsApp()
        context.tellPerson("+919000000081", 64, false, link, "Tarun")
        val photo = toWhatsApp(started(), "com.whatsapp", "919000000081",
            "65 people have your number. One is me. See which ones you know:\n$link")
        assertEquals(1080 to 1350, size(photo))
    }

    @Test
    fun tellSomeoneNobodyElseHasGivesTheWhoHasPicture() = runBlocking {
        installWhatsApp()
        context.tellPerson("+919000000081", 0, false, link, "Tarun")
        val picture = toWhatsApp(started(), "com.whatsapp", "919000000081", Messages.invite(0, link))
        assertEquals("whohas.png", picture.name)
        assertEquals(1080 to 1698, size(picture))
    }

    @Test
    fun whatsAppBusinessWhenItIsTheOnlyOne() = runBlocking {
        installWhatsApp("com.whatsapp.w4b")
        context.tellPerson("+919000000081", 64, false, link, null)
        toWhatsApp(started(), "com.whatsapp.w4b", "919000000081", Messages.join(64, link))
        Unit
    }

    /** No photo there, so the text says what WhoHas is, as before. */
    @Test
    fun withoutWhatsAppATextMessage() = runBlocking {
        installMessages()
        context.tellPerson("+919000000081", 64, false, link, "Tarun")
        started().let {
            assertEquals(Intent.ACTION_SENDTO, it.action)
            assertEquals("smsto:+919000000081", it.dataString)
            assertEquals(Messages.invite(64, link), it.getStringExtra("sms_body"))
        }
        context.askPerson(number, kiran, card)
        started().let {
            assertEquals("smsto:+919845011111", it.dataString)
            assertEquals(Messages.ask(number), it.getStringExtra("sms_body"))
        }
    }

    @Test
    fun askAgainWorks() = runBlocking {
        installWhatsApp()
        repeat(3) {
            context.askPerson(number, kiran, card)
            toWhatsApp(started(), "com.whatsapp", "919845011111", Messages.ask(number))
        }
    }
}
