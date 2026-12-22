package nl.confluo.sms

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import nl.confluo.core.ConfluoDb
import nl.confluo.core.Inbox
import nl.confluo.core.Message
import nl.confluo.core.Notifier
import nl.confluo.core.Source

private fun BroadcastReceiver.async(block: suspend () -> Unit) {
    val result = goAsync()
    CoroutineScope(Dispatchers.IO).launch {
        try {
            block()
        } catch (e: Exception) {
            android.util.Log.e("Confluo", "SMS handling failed", e)
        } finally {
            result.finish()
        }
    }
}

private suspend fun handle(context: Context, intent: Intent, storeInSystem: Boolean) {
    val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
    val first = parts.firstOrNull() ?: return
    val address = first.displayOriginatingAddress ?: return
    val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
    val sms = Sms(context)
    val now = System.currentTimeMillis()
    if (storeInSystem) sms.write(Telephony.Sms.Inbox.CONTENT_URI, address, body, now, read = false)
    val name = sms.contactName(address)
    val added = Inbox(context).add(
        Source.SMS, 0, sms.threadKey(address), name, address,
        Message(conversationId = 0, externalId = sms.externalId(now, body, false), sender = name, senderAddress = address, body = body, time = now),
    ) ?: return
    Notifier(context).show(added.conversation, name, body)
}

/** Delivered only while Confluo is the default SMS app, which makes it responsible for storing the message. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_DELIVER_ACTION) async { handle(context, intent, storeInSystem = true) }
    }
}

/** Keeps the inbox current while another app is the default SMS app. */
class SmsReceivedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION && !Sms(context).isDefault) {
            async { handle(context, intent, storeInSystem = false) }
        }
    }
}

/** MMS download is not implemented; the user is told so instead of losing the message silently. */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = async {
        val now = System.currentTimeMillis()
        val text = "Er is een mms ontvangen. Confluo kan mms nog niet downloaden; kies tijdelijk een andere standaard sms-app om het te bekijken."
        Inbox(context).add(
            Source.SMS, 0, "mms-notice", "MMS", "",
            Message(conversationId = 0, externalId = now.toString(), sender = "Confluo", body = text, time = now),
        )?.let { Notifier(context).show(it.conversation, "MMS ontvangen", text) }
    }
}

class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Notifier.EXTRA_CONVERSATION, 0)
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_REPLY)?.toString()?.trim()
        if (text.isNullOrEmpty()) return
        async {
            val store = ConfluoDb.get(context).store()
            val c = store.getConversation(id) ?: return@async
            Sms(context).send(c.address, text)
            store.clearUnread(id)
            Notifier(context).cancel(id)
        }
    }
}

class RespondService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val address = intent?.data?.schemeSpecificPart
        val text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (address.isNullOrBlank() || text.isNullOrBlank()) {
            stopSelf(startId)
        } else {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { Sms(this@RespondService).send(address, text) }
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }
}
