package nl.confluo.core

import android.content.Context

/** Single entry point through which every source adds messages to the unified inbox. */
class Inbox(context: Context) {
    private val app = context.applicationContext
    private val store = ConfluoDb.get(app).store()

    data class Added(val conversation: Conversation, val messageId: Long)

    /** Returns null when the message was already stored. */
    suspend fun add(
        source: Source,
        accountId: Long,
        threadKey: String,
        title: String,
        address: String,
        message: Message,
        isGroup: Boolean = false,
    ): Added? {
        val existing = store.findConversation(source, accountId, threadKey)
        val blocked = store.allBlocked().mapTo(HashSet()) { it.address }
        val spam = !message.outgoing && (existing == null) &&
            (Classifier.blockKey(source, address, title) in blocked ||
                Classifier.isSpam(if (source.bridged) title else message.senderAddress.ifEmpty { address.ifEmpty { title } }, message.subject + " " + message.body, blocked))
        val convo = existing ?: Conversation(
            source = source, accountId = accountId, threadKey = threadKey, title = title, address = address,
            spam = spam, isGroup = isGroup,
            category = Classifier.category(message.senderAddress, store.allAccounts().map { it.address }),
        ).let { it.copy(id = store.insertConversation(it)) }

        val id = store.insertMessage(message.copy(conversationId = convo.id, accountId = accountId))
        if (id == -1L) return null

        val newest = message.time >= convo.time
        val updated = convo.copy(
            preview = if (newest) preview(message) else convo.preview,
            time = maxOf(convo.time, message.time),
            unread = if (message.outgoing || message.read) convo.unread else convo.unread + 1,
            // A new incoming message brings an archived or deleted conversation back.
            archived = convo.archived && (message.outgoing || message.read || !newest),
            deletedAt = if (!message.outgoing && !message.read && newest) 0 else convo.deletedAt,
            title = if (!message.outgoing && title.isNotBlank()) title else convo.title,
        )
        store.update(updated)
        return Added(updated, id)
    }

    private fun preview(m: Message) =
        (if (m.outgoing) "Jij: " else "") + m.subject.let { if (it.isNotEmpty()) "$it — " else "" } + m.body.replace('\n', ' ').take(160)
}
