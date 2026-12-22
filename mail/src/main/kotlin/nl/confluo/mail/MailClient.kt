package nl.confluo.mail

import com.sun.mail.imap.IMAPFolder
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.util.Date
import java.util.Properties
import javax.activation.DataHandler
import javax.activation.FileDataSource
import javax.mail.Address
import javax.mail.FetchProfile
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.Store
import javax.mail.UIDFolder
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart
import javax.mail.internet.MimeUtility

enum class Security { TLS, STARTTLS, NONE }

data class ServerConfig(
    val imapHost: String,
    val imapPort: Int,
    val smtpHost: String,
    val smtpPort: Int,
    val user: String,
    /** Password or, when [oauth] is true, an access token. */
    val secret: String,
    val oauth: Boolean = false,
    /** NONE exists for tests against a local server only; [forPorts] never returns it. */
    val imapSecurity: Security = forPorts(imapPort),
    val smtpSecurity: Security = forPorts(smtpPort),
) {
    companion object {
        fun forPorts(port: Int) = if (port == 993 || port == 465 || port == 995) Security.TLS else Security.STARTTLS
    }
}

data class MailFolder(val name: String, val role: String)

data class MailSummary(
    val uid: Long,
    val fromName: String,
    val fromAddress: String,
    val to: String,
    val cc: String,
    val subject: String,
    val time: Long,
    val seen: Boolean,
    val flagged: Boolean,
    val messageId: String,
    val body: String,
    val html: String,
    val attachments: List<Attachment>,
)

data class Attachment(val index: Int, val name: String, val mime: String, val size: Int)

data class Outgoing(
    val from: String,
    val fromName: String = "",
    val to: String,
    val cc: String = "",
    val bcc: String = "",
    val subject: String,
    val body: String,
    val html: String = "",
    val attachments: List<File> = emptyList(),
    val inReplyTo: String = "",
)

class MailClient(private val config: ServerConfig) : Closeable {
    private var store: Store? = null

    private fun props(protocol: String, security: Security): Properties = Properties().apply {
        put("mail.$protocol.connectiontimeout", "20000")
        put("mail.$protocol.timeout", "40000")
        put("mail.$protocol.writetimeout", "40000")
        put("mail.$protocol.ssl.checkserveridentity", "true")
        when (security) {
            Security.TLS -> put("mail.$protocol.ssl.enable", "true")
            Security.STARTTLS -> {
                put("mail.$protocol.starttls.enable", "true")
                put("mail.$protocol.starttls.required", "true")
            }
            Security.NONE -> Unit
        }
        if (config.oauth) put("mail.$protocol.auth.mechanisms", "XOAUTH2")
    }

    private fun connected(): Store {
        store?.takeIf { it.isConnected }?.let { return it }
        val p = props("imap", config.imapSecurity).apply { put("mail.imap.partialfetch", "true"); put("mail.imap.peek", "true") }
        return Session.getInstance(p).getStore("imap").also {
            it.connect(config.imapHost, config.imapPort, config.user, config.secret)
            store = it
        }
    }

    fun folders(): List<MailFolder> = connected().defaultFolder.list("*")
        .filter { it.type and Folder.HOLDS_MESSAGES != 0 }
        .map { MailFolder(it.fullName, role(it.fullName, (it as? IMAPFolder)?.attributes.orEmpty())) }

    private fun role(name: String, attributes: Array<out String>): String {
        val attrs = attributes.map { it.lowercase() }
        val leaf = name.substringAfterLast('/').substringAfterLast('.').lowercase()
        return when {
            name.equals("INBOX", true) -> "inbox"
            "\\sent" in attrs || leaf in listOf("sent", "sent items", "sent messages", "verzonden") -> "sent"
            "\\drafts" in attrs || leaf in listOf("drafts", "draft", "concepten") -> "drafts"
            "\\trash" in attrs || leaf in listOf("trash", "deleted items", "deleted messages", "prullenbak") -> "trash"
            "\\junk" in attrs || leaf in listOf("spam", "junk", "junk email", "bulk mail") -> "spam"
            "\\archive" in attrs || "\\all" in attrs || leaf in listOf("archive", "archief") -> "archive"
            "\\flagged" in attrs -> "flagged"
            else -> ""
        }
    }

    private fun <T> withFolder(name: String, mode: Int = Folder.READ_ONLY, block: (IMAPFolder) -> T): T {
        val folder = connected().getFolder(name) as IMAPFolder
        folder.open(mode)
        try {
            return block(folder)
        } finally {
            if (folder.isOpen) folder.close(false)
        }
    }

    /** Newest [limit] messages; bodies are only downloaded for UIDs that are not in [known]. */
    fun fetch(folderName: String, limit: Int, known: Set<Long> = emptySet()): List<MailSummary> = withFolder(folderName) { f ->
        val count = f.messageCount
        if (count == 0) return@withFolder emptyList()
        val messages = f.getMessages(maxOf(1, count - limit + 1), count)
        f.fetch(messages, FetchProfile().apply { add(FetchProfile.Item.ENVELOPE); add(FetchProfile.Item.FLAGS); add(UIDFolder.FetchProfileItem.UID) })
        messages.map { m ->
            val uid = f.getUID(m)
            val content = Content()
            if (uid !in known) runCatching { content.walk(m) }
            val from = m.from?.firstOrNull() as? InternetAddress
            MailSummary(
                uid = uid,
                fromName = from?.personal ?: from?.address.orEmpty(),
                fromAddress = from?.address.orEmpty(),
                to = join(m.getRecipients(Message.RecipientType.TO)),
                cc = join(m.getRecipients(Message.RecipientType.CC)),
                subject = m.subject.orEmpty(),
                time = (m.receivedDate ?: m.sentDate ?: Date(0)).time,
                seen = m.isSet(Flags.Flag.SEEN),
                flagged = m.isSet(Flags.Flag.FLAGGED),
                messageId = (m as? MimeMessage)?.messageID.orEmpty(),
                body = content.text.ifBlank { htmlToText(content.html) }.take(MAX_BODY),
                html = content.html.take(MAX_HTML),
                attachments = content.attachments.mapIndexed { i, p -> Attachment(i, fileName(p), p.contentType.substringBefore(';').lowercase(), p.size) },
            )
        }
    }

    private class Content {
        var text = ""
        var html = ""
        val attachments = mutableListOf<Part>()

        fun walk(part: Part) {
            val disposition = part.disposition
            when {
                disposition.equals(Part.ATTACHMENT, true) || (part.fileName != null && !part.isMimeType("multipart/*")) -> attachments += part
                part.isMimeType("text/plain") && text.isEmpty() -> text = part.content?.toString().orEmpty()
                part.isMimeType("text/html") && html.isEmpty() -> html = part.content?.toString().orEmpty()
                part.isMimeType("multipart/*") -> (part.content as Multipart).let { mp -> for (i in 0 until mp.count) walk(mp.getBodyPart(i)) }
                part.isMimeType("message/rfc822") -> attachments += part
            }
        }
    }

    fun download(folderName: String, uid: Long, index: Int, out: OutputStream) = withFolder(folderName) { f ->
        val m = f.getMessageByUID(uid) ?: error("Bericht bestaat niet meer op de server")
        val content = Content().apply { walk(m) }
        content.attachments[index].inputStream.use { it.copyTo(out) }
        Unit
    }

    fun setSeen(folder: String, uid: Long, value: Boolean) = setFlag(folder, uid, Flags.Flag.SEEN, value)

    fun setFlagged(folder: String, uid: Long, value: Boolean) = setFlag(folder, uid, Flags.Flag.FLAGGED, value)

    private fun setFlag(folder: String, uid: Long, flag: Flags.Flag, value: Boolean) = withFolder(folder, Folder.READ_WRITE) { f ->
        f.getMessageByUID(uid)?.setFlag(flag, value)
        Unit
    }

    fun move(from: String, uid: Long, to: String) = withFolder(from, Folder.READ_WRITE) { f ->
        val m = f.getMessageByUID(uid) ?: return@withFolder
        f.copyMessages(arrayOf(m), connected().getFolder(to))
        m.setFlag(Flags.Flag.DELETED, true)
        f.expunge()
        Unit
    }

    fun createFolder(name: String): Boolean = connected().getFolder(name).create(Folder.HOLDS_MESSAGES)

    fun build(out: Outgoing, session: Session = Session.getInstance(Properties())): MimeMessage {
        val msg = MimeMessage(session)
        msg.setFrom(InternetAddress(out.from, out.fromName.ifBlank { null }, "UTF-8"))
        msg.setRecipients(Message.RecipientType.TO, parse(out.to))
        msg.setRecipients(Message.RecipientType.CC, parse(out.cc))
        msg.setRecipients(Message.RecipientType.BCC, parse(out.bcc))
        msg.setSubject(out.subject, "UTF-8")
        msg.sentDate = Date()
        if (out.inReplyTo.isNotEmpty()) {
            msg.setHeader("In-Reply-To", out.inReplyTo)
            msg.setHeader("References", out.inReplyTo)
        }
        val text = MimeBodyPart().apply { setText(out.body, "UTF-8") }
        val bodyPart = if (out.html.isEmpty()) {
            text
        } else {
            MimeBodyPart().apply {
                setContent(MimeMultipart("alternative").apply { addBodyPart(text); addBodyPart(MimeBodyPart().apply { setContent(out.html, "text/html; charset=UTF-8") }) })
            }
        }
        val mixed = MimeMultipart("mixed")
        mixed.addBodyPart(bodyPart)
        out.attachments.forEach { file ->
            mixed.addBodyPart(MimeBodyPart().apply {
                dataHandler = DataHandler(FileDataSource(file))
                fileName = MimeUtility.encodeText(file.name, "UTF-8", null)
                disposition = Part.ATTACHMENT
            })
        }
        msg.setContent(mixed)
        msg.saveChanges()
        return msg
    }

    fun send(out: Outgoing): MimeMessage {
        val p = props("smtp", config.smtpSecurity).apply { put("mail.smtp.auth", "true") }
        val session = Session.getInstance(p)
        val msg = build(out, session)
        val transport = session.getTransport("smtp")
        try {
            transport.connect(config.smtpHost, config.smtpPort, config.user, config.secret)
            transport.sendMessage(msg, msg.allRecipients)
        } finally {
            transport.close()
        }
        return msg
    }

    /** Stores a sent message or a draft in a server folder. */
    fun append(folderName: String, message: MimeMessage, draft: Boolean = false) {
        message.setFlag(if (draft) Flags.Flag.DRAFT else Flags.Flag.SEEN, true)
        connected().getFolder(folderName).appendMessages(arrayOf(message))
    }

    override fun close() {
        runCatching { store?.close() }
        store = null
    }

    private fun parse(list: String): Array<Address> =
        if (list.isBlank()) emptyArray() else InternetAddress.parse(list.replace(';', ','), true).map { it as Address }.toTypedArray()

    private fun join(addresses: Array<Address>?) =
        addresses.orEmpty().joinToString(", ") { (it as? InternetAddress)?.address ?: it.toString() }

    private fun fileName(p: Part) = runCatching { MimeUtility.decodeText(p.fileName ?: "bijlage") }.getOrDefault("bijlage")

    companion object {
        private const val MAX_BODY = 100_000
        private const val MAX_HTML = 400_000

        fun htmlToText(html: String): String = html
            .replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?i)<(br|/p|/div|/tr|/h[1-6])[^>]*>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n\\s*\\n+"), "\n\n")
            .trim()
    }
}
