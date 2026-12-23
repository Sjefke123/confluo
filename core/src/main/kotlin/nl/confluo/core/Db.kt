package nl.confluo.core

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface Store {
    @Query("SELECT * FROM conversations ORDER BY pinned DESC, time DESC") fun conversations(): Flow<List<Conversation>>
    @Query("SELECT * FROM conversations") suspend fun allConversations(): List<Conversation>
    @Query("SELECT * FROM conversations WHERE id = :id") fun conversation(id: Long): Flow<Conversation?>
    @Query("SELECT * FROM conversations WHERE id = :id") suspend fun getConversation(id: Long): Conversation?
    @Query("SELECT * FROM conversations WHERE source = :source AND accountId = :accountId AND threadKey = :key")
    suspend fun findConversation(source: Source, accountId: Long, key: String): Conversation?
    @Insert suspend fun insertConversation(c: Conversation): Long
    @Update suspend fun update(c: Conversation)
    @Query("UPDATE conversations SET unread = 0 WHERE id = :id") suspend fun clearUnread(id: Long)
    @Query("UPDATE messages SET read = 1 WHERE read = 0 AND conversationId IN (SELECT id FROM conversations WHERE source = :source AND address = :address)")
    suspend fun markMessagesRead(source: Source, address: String)
    @Query("UPDATE conversations SET unread = 0 WHERE unread > 0 AND source = :source AND address = :address")
    suspend fun clearAllUnread(source: Source, address: String)
    @Transaction suspend fun markAllRead(source: Source, address: String) {
        markMessagesRead(source, address)
        clearAllUnread(source, address)
    }
    @Query("DELETE FROM conversations WHERE id = :id") suspend fun removeConversation(id: Long)

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY time") fun messages(id: Long): Flow<List<Message>>
    @Query("SELECT * FROM messages") suspend fun allMessages(): List<Message>
    @Query("SELECT COUNT(*) FROM messages WHERE conversationId = :id") suspend fun messageCount(id: Long): Int
    @Query(
        "SELECT COUNT(*) FROM messages JOIN conversations ON messages.conversationId = conversations.id " +
            "WHERE conversations.source = 'SMS' AND conversations.threadKey = :key AND messages.body = :body " +
            "AND messages.outgoing = :outgoing AND ABS(messages.time - :time) < 60000",
    )
    suspend fun similarSms(key: String, body: String, outgoing: Boolean, time: Long): Int
    @Query("SELECT * FROM messages WHERE id = :id") fun message(id: Long): Flow<Message?>
    @Query("SELECT * FROM messages WHERE id = :id") suspend fun getMessage(id: Long): Message?
    @Query("SELECT * FROM messages WHERE accountId = :account AND folder = :folder AND uid = :uid")
    suspend fun findMail(account: Long, folder: String, uid: Long): Message?
    @Query("SELECT * FROM messages WHERE accountId IN (:accounts) AND folder IN (:folders) ORDER BY time DESC LIMIT 500")
    fun mail(accounts: List<Long>, folders: List<String>): Flow<List<Message>>
    @Query("SELECT * FROM messages WHERE accountId IN (:accounts) AND starred = 1 ORDER BY time DESC LIMIT 500")
    fun starredMail(accounts: List<Long>): Flow<List<Message>>
    @Query("SELECT uid FROM messages WHERE accountId = :account AND folder = :folder ORDER BY uid DESC LIMIT 200")
    suspend fun recentUids(account: Long, folder: String): List<Long>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertMessage(m: Message): Long
    @Update suspend fun update(m: Message)
    @Query("DELETE FROM messages WHERE id = :id") suspend fun removeMessage(id: Long)
    @Query("DELETE FROM messages WHERE conversationId = :id") suspend fun removeMessages(id: Long)
    @Query("UPDATE messages SET read = 1 WHERE conversationId = :id") suspend fun markRead(id: Long)

    @Query(
        "SELECT DISTINCT conversationId FROM messages WHERE body LIKE '%' || :q || '%' OR subject LIKE '%' || :q || '%' " +
            "OR sender LIKE '%' || :q || '%' OR senderAddress LIKE '%' || :q || '%'",
    )
    suspend fun search(q: String): List<Long>

    @Query("SELECT * FROM accounts ORDER BY id") fun accounts(): Flow<List<Account>>
    @Query("SELECT * FROM accounts ORDER BY id") suspend fun allAccounts(): List<Account>
    @Query("SELECT * FROM accounts WHERE id = :id") suspend fun account(id: Long): Account?
    @Upsert suspend fun upsert(a: Account): Long
    @Query("DELETE FROM accounts WHERE id = :id") suspend fun removeAccount(id: Long)
    @Query("DELETE FROM messages WHERE accountId = :id") suspend fun removeAccountMessages(id: Long)
    @Query("DELETE FROM conversations WHERE accountId = :id") suspend fun removeAccountConversations(id: Long)
    @Query("DELETE FROM drafts WHERE accountId = :id") suspend fun removeAccountDrafts(id: Long)

    @Query("SELECT * FROM drafts ORDER BY updated DESC") fun drafts(): Flow<List<Draft>>
    @Query("SELECT * FROM drafts") suspend fun allDrafts(): List<Draft>
    @Query("SELECT * FROM drafts WHERE id = :id") suspend fun draft(id: Long): Draft?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(d: Draft): Long
    @Query("DELETE FROM drafts WHERE id = :id") suspend fun removeDraft(id: Long)

    @Query("SELECT * FROM blocked") fun blocked(): Flow<List<Blocked>>
    @Query("SELECT * FROM blocked") suspend fun allBlocked(): List<Blocked>
    @Upsert suspend fun block(b: Blocked)
    @Delete suspend fun unblock(b: Blocked)

    @Query("SELECT * FROM contact_marks") fun contactMarks(): Flow<List<ContactMark>>
    @Query("SELECT * FROM contact_marks") suspend fun allContactMarks(): List<ContactMark>
    @Upsert suspend fun upsert(m: ContactMark)
}

@Database(
    entities = [Account::class, Conversation::class, Message::class, Draft::class, Blocked::class, ContactMark::class],
    version = 1,
    exportSchema = false,
)
abstract class ConfluoDb : RoomDatabase() {
    abstract fun store(): Store

    companion object {
        @Volatile private var instance: ConfluoDb? = null

        fun get(context: Context): ConfluoDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ConfluoDb::class.java, "confluo.db").build().also { instance = it }
        }
    }
}
