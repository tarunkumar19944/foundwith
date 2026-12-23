package app.foundwith.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import app.foundwith.R
import app.foundwith.core.KnownPerson
import app.foundwith.core.Messages
import app.foundwith.core.Photos
import app.foundwith.data.Card
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Ask: [asked], who has [e164], gets a photo of the number that says they know it, and the question. */
suspend fun Context.askPerson(e164: String, asked: KnownPerson, card: Card?) =
    sendPicture(asked.e164, Messages.ask(e164, card?.name, card?.popularName)) {
        PersonPhoto.file(this, Photos.ask(e164, card?.name, asked.ownName, asked.saved, card?.total ?: 1, card?.totalIsLowerBound == true))
    }

/**
 * Tell: a contact who isn't on WhoHas gets a photo with how many people have their number and the
 * invite link; the WhoHas picture when nobody else has it yet. [others]: the count on the sender's card.
 */
suspend fun Context.tellPerson(e164: String, others: Int, lowerBound: Boolean, link: String, senderName: String?) =
    if (others > 0) {
        sendPicture(e164, Messages.join(others, link, lowerBound), withoutPhoto = Messages.invite(others, link, lowerBound)) {
            PersonPhoto.file(this, Photos.join(e164, others, lowerBound, senderName))
        }
    } else {
        sendPicture(e164, Messages.invite(0, link)) { pictureFile(R.drawable.share_whohas) }
    }

/** One at a time: a second tap while the photo is being drawn does nothing. */
private val sending = AtomicBoolean(false)

/**
 * Opens WhatsApp with a picture for one person and [text] typed under it, for the sender to send.
 * Their chat opens by itself when the two have chatted before ("jid", which WhatsApp reads but doesn't
 * document); otherwise WhatsApp shows its own list to pick them from. Without WhatsApp, or if the
 * picture can't be made: a message with [withoutPhoto], as [messagePerson] sends it.
 */
private suspend fun Context.sendPicture(e164: String?, text: String, withoutPhoto: String = text, picture: () -> File) {
    if (!sending.compareAndSet(false, true)) return
    try {
        val send = withContext(Dispatchers.IO) {
            runCatching { pictureToSend(picture(), text) }.onFailure { Log.w("WhoHas", "No photo", it) }.getOrNull()
        }
        if (send == null || !openWhatsApp(send, e164)) messagePerson(e164, withoutPhoto)
    } finally {
        sending.set(false)
    }
}

private fun Context.openWhatsApp(send: Intent, e164: String?): Boolean {
    if (e164 != null) send.putExtra("jid", e164.trimStart('+') + "@s.whatsapp.net")
    for (app in WHATSAPP) {
        try {
            startActivity(Intent(send).setPackage(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (e: ActivityNotFoundException) {
            continue
        }
    }
    return false
}
