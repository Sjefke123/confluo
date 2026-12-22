package nl.confluo.core

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Every communication source Confluo knows. [bridgePackages] are apps read through Android's notification access. */
enum class Source(val label: String, val color: Long, val bridgePackages: List<String> = emptyList()) {
    SMS("SMS", 0xFF10B981),
    EMAIL("E-mail", 0xFF3B82F6),
    WHATSAPP("WhatsApp", 0xFF22C55E, listOf("com.whatsapp", "com.whatsapp.w4b")),
    TELEGRAM("Telegram", 0xFF0EA5E9, listOf("org.telegram.messenger", "org.telegram.messenger.web")),
    SIGNAL("Signal", 0xFF6366F1, listOf("org.thoughtcrime.securesms")),
    DISCORD("Discord", 0xFF8B5CF6, listOf("com.discord")),
    MESSENGER("Messenger", 0xFFD946EF, listOf("com.facebook.orca")),
    INSTAGRAM("Instagram", 0xFFEC4899, listOf("com.instagram.android")),
    SLACK("Slack", 0xFFF59E0B, listOf("com.Slack")),
    TEAMS("Teams", 0xFF7C3AED, listOf("com.microsoft.teams"));

    val bridged: Boolean get() = bridgePackages.isNotEmpty()

    companion object {
        fun fromPackage(pkg: String) = entries.firstOrNull { pkg in it.bridgePackages }
    }
}

enum class Category(val label: String) { NONE("Geen"), PRIVATE("Privé"), WORK("Werk"), FAMILY("Familie"), FRIENDS("Vrienden") }

@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val label: String,
    val address: String,
    val provider: String = "custom",
    val imapHost: String = "",
    val imapPort: Int = 993,
    val smtpHost: String = "",
    val smtpPort: Int = 465,
    val auth: String = "password",
    val oauthClientId: String = "",
    val signature: String = "",
    val notify: Boolean = true,
    val isDefault: Boolean = false,
    /** Newline separated server folder names, with optional role: "name|role". */
    val folders: String = "",
    val lastSync: Long = 0,
    val error: String = "",
)

@Entity(tableName = "conversations", indices = [Index(value = ["source", "accountId", "threadKey"], unique = true), Index("time")])
data class Conversation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: Source,
    val accountId: Long = 0,
    val threadKey: String,
    val title: String,
    val address: String = "",
    val preview: String = "",
    val time: Long = 0,
    val unread: Int = 0,
    val pinned: Boolean = false,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val deletedAt: Long = 0,
    val important: Boolean = false,
    val category: Category = Category.NONE,
    val muted: Boolean = false,
    val hidden: Boolean = false,
    val spam: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isGroup: Boolean = false,
)

@Entity(
    tableName = "messages",
    indices = [Index(value = ["conversationId", "externalId"], unique = true), Index(value = ["accountId", "folder"]), Index("time")],
)
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val accountId: Long = 0,
    val externalId: String,
    val folder: String = "",
    val uid: Long = 0,
    val sender: String,
    val senderAddress: String = "",
    val recipients: String = "",
    val cc: String = "",
    val subject: String = "",
    val body: String = "",
    val html: String = "",
    val time: Long,
    val outgoing: Boolean = false,
    val read: Boolean = false,
    val starred: Boolean = false,
    /** Newline separated "partIndex|size|mime|name". */
    val attachments: String = "",
    val status: String = "",
    val loaded: Boolean = true,
)

@Entity(tableName = "drafts")
data class Draft(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long,
    val to: String = "",
    val cc: String = "",
    val bcc: String = "",
    val subject: String = "",
    val body: String = "",
    /** Newline separated absolute paths of files copied into app storage. */
    val attachments: String = "",
    val inReplyTo: String = "",
    val scheduledAt: Long = 0,
    val updated: Long = 0,
    val error: String = "",
)

@Entity(tableName = "blocked")
data class Blocked(@PrimaryKey val address: String)

@Entity(tableName = "contact_marks")
data class ContactMark(@PrimaryKey val contactKey: String, val favorite: Boolean = false, val groups: String = "", val synced: Boolean = true)
