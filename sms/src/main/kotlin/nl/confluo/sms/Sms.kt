package nl.confluo.sms

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import nl.confluo.core.Classifier
import nl.confluo.core.ConfluoDb
import nl.confluo.core.Inbox
import nl.confluo.core.Message
import nl.confluo.core.Source

class Sms(context: Context) {
    private val app = context.applicationContext

    fun granted(permission: String) = ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED

    val isDefault: Boolean get() = Telephony.Sms.getDefaultSmsPackage(app) == app.packageName

    fun threadKey(address: String): String {
        val n = Classifier.normalize(address)
        // National and international spellings of one number must end up in one conversation.
        return if (n.count { it.isDigit() } >= 9) n.filter { it.isDigit() }.takeLast(9) else n
    }

    fun contactName(address: String): String {
        if (!granted(Manifest.permission.READ_CONTACTS) || address.isBlank()) return address
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
        return runCatching {
            app.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: address
    }

    /** Imports the newest messages from the system SMS database. Safe to run repeatedly. */
    suspend fun import(limit: Int = 2000): Int {
        if (!granted(Manifest.permission.READ_SMS)) return 0
        val inbox = Inbox(app)
        val store = ConfluoDb.get(app).store()
        var added = 0
        val columns = arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ)
        data class Row(val id: Long, val address: String, val body: String, val date: Long, val type: Int, val read: Boolean)
        val rows = mutableListOf<Row>()
        app.contentResolver.query(Telephony.Sms.CONTENT_URI, columns, null, null, "${Telephony.Sms.DATE} DESC")?.use { c ->
            while (c.moveToNext() && rows.size < limit) {
                rows += Row(c.getLong(0), c.getString(1) ?: continue, c.getString(2).orEmpty(), c.getLong(3), c.getInt(4), c.getInt(5) == 1)
            }
        }
        val names = HashMap<String, String>()
        for (r in rows.asReversed()) {
            if (r.type == Telephony.Sms.MESSAGE_TYPE_DRAFT) continue
            val name = names.getOrPut(r.address) { contactName(r.address) }
            val outgoing = r.type != Telephony.Sms.MESSAGE_TYPE_INBOX
            // The live receiver may already have stored this one with a slightly different timestamp.
            if (store.similarSms(threadKey(r.address), r.body, outgoing, r.date) > 0) continue
            val result = inbox.add(
                Source.SMS, 0, threadKey(r.address), name, r.address,
                Message(
                    conversationId = 0, externalId = externalId(r.date, r.body, outgoing), sender = if (outgoing) "Jij" else name,
                    senderAddress = if (outgoing) "" else r.address, body = r.body, time = r.date, outgoing = outgoing, read = r.read || outgoing,
                ),
            )
            if (result != null) added++
        }
        return added
    }

    /** Sends a text message. Throws when the permission is missing or the radio rejects it. */
    suspend fun send(address: String, body: String) {
        check(granted(Manifest.permission.SEND_SMS)) { "Geen toestemming om sms te versturen" }
        require(address.isNotBlank() && body.isNotBlank())
        val manager = if (android.os.Build.VERSION.SDK_INT >= 31) app.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
        val parts = manager.divideMessage(body)
        manager.sendMultipartTextMessage(address, null, parts, null, null)
        val now = System.currentTimeMillis()
        // Android only records it itself when another app is the default SMS app.
        if (isDefault) write(Telephony.Sms.Sent.CONTENT_URI, address, body, now, read = true)
        Inbox(app).add(
            Source.SMS, 0, threadKey(address), contactName(address), address,
            Message(conversationId = 0, externalId = externalId(now, body, true), sender = "Jij", body = body, time = now, outgoing = true, read = true),
        )
    }

    fun write(uri: Uri, address: String, body: String, time: Long, read: Boolean) {
        runCatching {
            app.contentResolver.insert(
                uri,
                ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, address)
                    put(Telephony.Sms.BODY, body)
                    put(Telephony.Sms.DATE, time)
                    put(Telephony.Sms.READ, if (read) 1 else 0)
                },
            )
        }
    }

    /** The provider stores its own timestamp, so identical text within the same ten seconds counts as one message. */
    fun externalId(time: Long, body: String, outgoing: Boolean) = "${time / 10_000}:${body.hashCode()}:$outgoing"
}
