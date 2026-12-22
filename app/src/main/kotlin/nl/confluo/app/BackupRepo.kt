package nl.confluo.app

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.confluo.backup.BackupCrypto
import nl.confluo.core.Account
import nl.confluo.core.Blocked
import nl.confluo.core.Category
import nl.confluo.core.ConfluoDb
import nl.confluo.core.ContactMark
import nl.confluo.core.Conversation
import nl.confluo.core.Draft
import nl.confluo.core.Message
import nl.confluo.core.Prefs
import nl.confluo.core.Source
import org.json.JSONArray
import org.json.JSONObject

/** Encrypted export and restore of settings, account configuration and history. Passwords and tokens are never included. */
class BackupRepo(context: Context) {
    private val app = context.applicationContext
    private val db = ConfluoDb.get(app)
    private val store = db.store()

    suspend fun export(uri: Uri, passphrase: CharArray) = withContext(Dispatchers.IO) {
        val root = JSONObject()
            .put("version", 1)
            .put("settings", JSONObject(Prefs.get(app).export().mapValues { (_, v) -> if (v is Set<*>) JSONArray(v.toList()) else v }))
            .put("accounts", array(store.allAccounts()) { a ->
                JSONObject().put("id", a.id).put("type", a.type).put("label", a.label).put("address", a.address).put("provider", a.provider)
                    .put("imapHost", a.imapHost).put("imapPort", a.imapPort).put("smtpHost", a.smtpHost).put("smtpPort", a.smtpPort)
                    .put("auth", a.auth).put("clientId", a.oauthClientId).put("signature", a.signature).put("notify", a.notify)
                    .put("isDefault", a.isDefault).put("folders", a.folders)
            })
            .put("conversations", array(store.allConversations()) { c ->
                JSONObject().put("id", c.id).put("source", c.source.name).put("accountId", c.accountId).put("key", c.threadKey).put("title", c.title)
                    .put("address", c.address).put("preview", c.preview).put("time", c.time).put("unread", c.unread).put("pinned", c.pinned)
                    .put("favorite", c.favorite).put("archived", c.archived).put("deletedAt", c.deletedAt).put("important", c.important)
                    .put("category", c.category.name).put("muted", c.muted).put("hidden", c.hidden).put("spam", c.spam).put("isGroup", c.isGroup)
            })
            .put("messages", array(store.allMessages()) { m ->
                JSONObject().put("conversationId", m.conversationId).put("accountId", m.accountId).put("externalId", m.externalId).put("folder", m.folder)
                    .put("uid", m.uid).put("sender", m.sender).put("senderAddress", m.senderAddress).put("recipients", m.recipients).put("cc", m.cc)
                    .put("subject", m.subject).put("body", m.body).put("html", m.html).put("time", m.time).put("outgoing", m.outgoing)
                    .put("read", m.read).put("starred", m.starred).put("attachments", m.attachments).put("status", m.status)
            })
            .put("drafts", array(store.allDrafts()) { d ->
                JSONObject().put("accountId", d.accountId).put("to", d.to).put("cc", d.cc).put("bcc", d.bcc).put("subject", d.subject).put("body", d.body)
            })
            .put("contactMarks", array(store.allContactMarks()) { m ->
                JSONObject().put("key", m.contactKey).put("favorite", m.favorite).put("teams", m.groups).put("synced", m.synced)
            })
            .put("blocked", JSONArray(store.allBlocked().map { it.address }))
        val bytes = BackupCrypto.encrypt(root.toString().toByteArray(), passphrase)
        (app.contentResolver.openOutputStream(uri, "wt") ?: error("Kan niet schrijven")).use { it.write(bytes) }
    }

    suspend fun restore(uri: Uri, passphrase: CharArray) = withContext(Dispatchers.IO) {
        val bytes = (app.contentResolver.openInputStream(uri) ?: error("Kan niet lezen")).use { it.readBytes() }
        val root = JSONObject(String(BackupCrypto.decrypt(bytes, passphrase)))
        check(root.getInt("version") == 1) { "Onbekende back-upversie" }
        db.clearAllTables()
        root.objects("accounts").forEach { a ->
            store.upsert(
                Account(
                    a.getLong("id"), a.getString("type"), a.getString("label"), a.getString("address"), a.getString("provider"),
                    a.getString("imapHost"), a.getInt("imapPort"), a.getString("smtpHost"), a.getInt("smtpPort"), a.getString("auth"),
                    a.getString("clientId"), a.getString("signature"), a.getBoolean("notify"), a.getBoolean("isDefault"), a.getString("folders"),
                    error = "Meld dit account opnieuw aan",
                ),
            )
        }
        root.objects("conversations").forEach { c ->
            store.insertConversation(
                Conversation(
                    c.getLong("id"), Source.valueOf(c.getString("source")), c.getLong("accountId"), c.getString("key"), c.getString("title"),
                    c.getString("address"), c.getString("preview"), c.getLong("time"), c.getInt("unread"), c.getBoolean("pinned"),
                    c.getBoolean("favorite"), c.getBoolean("archived"), c.getLong("deletedAt"), c.getBoolean("important"),
                    Category.valueOf(c.getString("category")), c.getBoolean("muted"), c.getBoolean("hidden"), c.getBoolean("spam"), c.getBoolean("isGroup"),
                ),
            )
        }
        root.objects("messages").forEach { m ->
            store.insertMessage(
                Message(
                    0, m.getLong("conversationId"), m.getLong("accountId"), m.getString("externalId"), m.getString("folder"), m.getLong("uid"),
                    m.getString("sender"), m.getString("senderAddress"), m.getString("recipients"), m.getString("cc"), m.getString("subject"),
                    m.getString("body"), m.getString("html"), m.getLong("time"), m.getBoolean("outgoing"), m.getBoolean("read"),
                    m.getBoolean("starred"), m.getString("attachments"), m.getString("status"),
                ),
            )
        }
        root.objects("drafts").forEach { d ->
            store.save(
                Draft(
                    accountId = d.getLong("accountId"), to = d.getString("to"), cc = d.getString("cc"), bcc = d.getString("bcc"),
                    subject = d.getString("subject"), body = d.getString("body"), updated = System.currentTimeMillis(),
                ),
            )
        }
        root.objects("contactMarks").forEach { m ->
            store.upsert(ContactMark(m.getString("key"), m.getBoolean("favorite"), m.getString("teams"), m.getBoolean("synced")))
        }
        val blocked = root.getJSONArray("blocked")
        for (i in 0 until blocked.length()) store.block(Blocked(blocked.getString(i)))
        val settings = root.getJSONObject("settings")
        Prefs.get(app).import(
            settings.keys().asSequence().associateWith { k ->
                val v = settings.get(k)
                if (v is JSONArray) (0 until v.length()).map { v.getString(it) } else v
            },
        )
    }

    private fun <T> array(items: List<T>, map: (T) -> JSONObject) = JSONArray(items.map(map))

    private fun JSONObject.objects(name: String) = getJSONArray(name).let { a -> (0 until a.length()).map(a::getJSONObject) }
}
