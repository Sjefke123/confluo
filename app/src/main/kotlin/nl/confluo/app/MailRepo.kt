package nl.confluo.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.confluo.core.Account
import nl.confluo.core.Classifier
import nl.confluo.core.ConfluoDb
import nl.confluo.core.Draft
import nl.confluo.core.Inbox
import nl.confluo.core.Message
import nl.confluo.core.Notifier
import nl.confluo.core.Source
import nl.confluo.core.Vault
import nl.confluo.mail.MailClient
import nl.confluo.mail.MailFolder
import nl.confluo.mail.MailSummary
import nl.confluo.mail.OAuth
import nl.confluo.mail.Outgoing
import nl.confluo.mail.ServerConfig
import org.json.JSONObject
import java.io.File

fun Account.folderList(): List<MailFolder> = folders.lines().filter { it.isNotBlank() }.map { MailFolder(it.substringBeforeLast('|'), it.substringAfterLast('|')) }

fun Account.folderFor(role: String): String? = if (role == "inbox") "INBOX" else folderList().firstOrNull { it.role == role }?.name

class MailRepo(context: Context) {
    private val app = context.applicationContext
    private val store = ConfluoDb.get(app).store()
    private val vault = Vault(app)

    private fun secretKey(accountId: Long) = "mail.$accountId"

    private fun secret(account: Account): String {
        val stored = vault.get(secretKey(account.id)) ?: error("Meld dit account opnieuw aan")
        if (account.auth != "oauth") return stored
        val tokens = JSONObject(stored)
        if (System.currentTimeMillis() < tokens.getLong("expires") - 60_000) return tokens.getString("access")
        val fresh = JSONObject(
            OAuth.token(
                OAuth.microsoft,
                mapOf("client_id" to account.oauthClientId, "grant_type" to "refresh_token", "refresh_token" to tokens.getString("refresh")),
            ),
        )
        saveTokens(account.id, fresh, tokens.getString("refresh"))
        return fresh.getString("access_token")
    }

    private fun saveTokens(accountId: Long, response: JSONObject, oldRefresh: String) {
        vault.put(
            secretKey(accountId),
            JSONObject()
                .put("access", response.getString("access_token"))
                .put("refresh", response.optString("refresh_token", oldRefresh))
                .put("expires", System.currentTimeMillis() + response.getLong("expires_in") * 1000)
                .toString(),
        )
    }

    private fun client(account: Account, secret: String = secret(account)) = MailClient(
        ServerConfig(account.imapHost, account.imapPort, account.smtpHost, account.smtpPort, account.address, secret, account.auth == "oauth"),
    )

    private suspend fun <T> server(accountId: Long, block: (Account, MailClient) -> T): T = withContext(Dispatchers.IO) {
        val account = store.account(accountId) ?: error("Account bestaat niet meer")
        client(account).use { block(account, it) }
    }

    /** Verifies the login before anything is saved. */
    suspend fun addWithPassword(account: Account, password: String): Long = withContext(Dispatchers.IO) {
        check(store.allAccounts().none { it.type == "email" && it.address.equals(account.address, true) }) { "Dit account is al toegevoegd" }
        val folders = client(account, password).use { it.folders() }
        val id = store.upsert(account.copy(folders = folders.joinToString("\n") { "${it.name}|${it.role}" }, isDefault = store.allAccounts().isEmpty()))
        vault.put(secretKey(id), password)
        id
    }

    suspend fun addWithOAuth(account: Account, response: String): Long = withContext(Dispatchers.IO) {
        val tokens = JSONObject(response)
        val folders = client(account, tokens.getString("access_token")).use { it.folders() }
        val existing = store.allAccounts().firstOrNull { it.type == "email" && it.address.equals(account.address, true) }
        val row = account.copy(id = existing?.id ?: 0, folders = folders.joinToString("\n") { "${it.name}|${it.role}" })
        val inserted = store.upsert(row)
        val id = existing?.id ?: inserted
        saveTokens(id, tokens, "")
        id
    }

    fun updatePassword(accountId: Long, password: String) = vault.put(secretKey(accountId), password)

    suspend fun remove(accountId: Long) {
        vault.remove(secretKey(accountId))
        store.allAccounts().firstOrNull { it.id == accountId } ?: return
        store.allConversations().filter { it.accountId == accountId }.forEach { store.removeMessages(it.id) }
        store.removeAccountMessages(accountId)
        store.removeAccountConversations(accountId)
        store.removeAccountDrafts(accountId)
        store.removeAccount(accountId)
    }

    suspend fun syncAll(notify: Boolean): String? {
        var error: String? = null
        store.allAccounts().filter { it.type == "email" }.forEach { a ->
            sync(a.id, listOf("INBOX"), notify)?.let { error = "${a.label}: $it" }
        }
        return error
    }

    /** Returns a readable error, or null on success. */
    suspend fun sync(accountId: Long, folders: List<String>, notify: Boolean = false): String? = lock.withLock {
        withContext(Dispatchers.IO) {
            val account = store.account(accountId) ?: return@withContext null
            try {
                val firstSync = account.lastSync == 0L
                client(account).use { client ->
                    for (folder in folders) {
                        val known = store.recentUids(accountId, folder).toHashSet()
                        val fetched = client.fetch(folder, FETCH_LIMIT, known)
                        fetched.forEach { ingest(account, folder, it, notify && !firstSync && folder == "INBOX") }
                        // Within the fetched window, anything no longer on the server was deleted or moved elsewhere.
                        val present = fetched.mapTo(HashSet()) { it.uid }
                        val oldest = if (fetched.size < FETCH_LIMIT) 0 else present.min()
                        known.filter { it >= oldest && it !in present }.forEach { uid ->
                            store.findMail(accountId, folder, uid)?.let { forget(it) }
                        }
                    }
                }
                store.account(accountId)?.let { store.upsert(it.copy(lastSync = System.currentTimeMillis(), error = "")) }
                null
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                store.account(accountId)?.let { store.upsert(it.copy(error = message)) }
                message
            }
        }
    }

    private suspend fun ingest(account: Account, folder: String, m: MailSummary, notify: Boolean) {
        val existing = store.findMail(account.id, folder, m.uid)
        if (existing != null) {
            if (existing.read != m.seen || existing.starred != m.flagged) store.update(existing.copy(read = m.seen, starred = m.flagged))
            return
        }
        val role = account.folderList().firstOrNull { it.name == folder }?.role
        val outgoing = m.fromAddress.equals(account.address, true) && role != "inbox"
        val other = if (outgoing) m.to.substringBefore(',').trim() else m.fromAddress
        val key = Classifier.threadSubject(m.subject) + "|" + other.lowercase()
        val added = Inbox(app).add(
            Source.EMAIL, account.id, key, if (outgoing) other else m.fromName, other,
            Message(
                conversationId = 0, externalId = "$folder:${m.uid}", folder = folder, uid = m.uid,
                sender = if (outgoing) "Jij" else m.fromName, senderAddress = m.fromAddress, recipients = m.to, cc = m.cc,
                subject = m.subject, body = m.body, html = m.html, time = m.time, outgoing = outgoing, read = m.seen || outgoing,
                starred = m.flagged, status = m.messageId,
                attachments = m.attachments.joinToString("\n") { "${it.index}|${it.size}|${it.mime}|${it.name.replace('\n', ' ').replace('|', '_')}" },
            ),
        ) ?: return
        var conversation = added.conversation
        if (role == "spam" && !conversation.spam) conversation = conversation.copy(spam = true).also { store.update(it) }
        if (role == "trash" && conversation.deletedAt == 0L) conversation = conversation.copy(deletedAt = m.time).also { store.update(it) }
        if (notify && !m.seen && !outgoing) Notifier(app).show(conversation, m.fromName, m.subject.ifBlank { m.body.take(120) }, account)
    }

    suspend fun markRead(message: Message, read: Boolean = true) {
        if (message.read == read) return
        store.update(message.copy(read = read))
        runCatching { server(message.accountId) { _, c -> c.setSeen(message.folder, message.uid, read) } }
    }

    suspend fun star(message: Message) {
        server(message.accountId) { _, c -> c.setFlagged(message.folder, message.uid, !message.starred) }
        store.update(message.copy(starred = !message.starred))
    }

    /** Moves on the server, then drops the local copy; the target folder picks it up on its next sync. */
    suspend fun move(message: Message, target: String) {
        server(message.accountId) { _, c -> c.move(message.folder, message.uid, target) }
        forget(message)
    }

    private suspend fun forget(message: Message) {
        store.removeMessage(message.id)
        if (store.messageCount(message.conversationId) == 0) store.removeConversation(message.conversationId)
    }

    suspend fun createFolder(accountId: Long, name: String) {
        val folders = server(accountId) { _, c ->
            check(c.createFolder(name)) { "De server weigerde deze map" }
            c.folders()
        }
        store.account(accountId)?.let { a -> store.upsert(a.copy(folders = folders.joinToString("\n") { "${it.name}|${it.role}" })) }
    }

    fun attachmentDir() = File(app.filesDir, "attachments").apply { mkdirs() }

    suspend fun download(message: Message, index: Int, name: String): File {
        val safe = name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").takeLast(100)
        val file = File(attachmentDir(), "${message.id}-$index-$safe")
        if (file.exists()) return file
        val part = File(file.path + ".part")
        server(message.accountId) { _, c -> part.outputStream().use { c.download(message.folder, message.uid, index, it) } }
        check(part.renameTo(file))
        return file
    }

    /** Copies a picked document into app storage so a draft or scheduled mail can still read it later. */
    suspend fun importAttachment(uri: Uri): File = withContext(Dispatchers.IO) {
        val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "bijlage"
        val dir = File(attachmentDir(), "out-${System.nanoTime()}").apply { mkdirs() }
        val file = File(dir, name.replace('/', '_').replace('\n', ' '))
        val input = app.contentResolver.openInputStream(uri) ?: error("Bestand kan niet worden gelezen")
        input.use { i -> file.outputStream().use { i.copyTo(it) } }
        check(file.length() <= 25L * 1024 * 1024) { file.delete(); "Bijlage is groter dan 25 MB" }
        file
    }

    suspend fun send(draft: Draft) {
        server(draft.accountId) { account, client ->
            val message = client.send(
                Outgoing(
                    from = account.address, fromName = account.label.takeIf { it != account.address }.orEmpty(),
                    to = draft.to, cc = draft.cc, bcc = draft.bcc, subject = draft.subject, body = draft.body,
                    attachments = draft.attachments.lines().filter { it.isNotBlank() }.map(::File).filter { it.exists() },
                    inReplyTo = draft.inReplyTo,
                ),
            )
            // Gmail and Outlook file sent mail themselves; a second copy would show up twice.
            if (account.provider != "gmail" && account.provider != "outlook") {
                account.folderFor("sent")?.let { runCatching { client.append(it, message) } }
            }
        }
        if (draft.id != 0L) store.removeDraft(draft.id)
    }

    private companion object {
        val lock = Mutex()
        const val FETCH_LIMIT = 50
    }
}
