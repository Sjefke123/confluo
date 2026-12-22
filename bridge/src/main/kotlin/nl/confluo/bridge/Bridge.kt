package nl.confluo.bridge

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.confluo.core.ConfluoDb
import nl.confluo.core.Inbox
import nl.confluo.core.Message
import nl.confluo.core.Prefs
import nl.confluo.core.Source
import java.util.concurrent.ConcurrentHashMap

/**
 * Reply and open actions offered by the original apps' own notifications. They live only in memory:
 * after a restart a conversation can be answered again once a new message arrives.
 */
object Bridge {
    private data class Actions(val reply: Notification.Action?, val open: PendingIntent?)

    private val actions = ConcurrentHashMap<Long, Actions>()

    internal fun remember(conversationId: Long, reply: Notification.Action?, open: PendingIntent?) {
        val old = actions[conversationId]
        actions[conversationId] = Actions(reply ?: old?.reply, open ?: old?.open)
    }

    fun hasAccess(context: Context) = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    fun canReply(conversationId: Long) = actions[conversationId]?.reply != null

    /** Hands the text to the original app's reply action; that app does the actual sending. */
    suspend fun reply(context: Context, conversationId: Long, text: String) {
        val action = actions[conversationId]?.reply ?: error("Antwoorden kan pas weer na een nieuwe melding van deze chat")
        val inputs = action.remoteInputs ?: error("Deze melding ondersteunt geen antwoord")
        val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
        val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, intent, results)
        action.actionIntent.send(context, 0, intent)
        val c = ConfluoDb.get(context).store().getConversation(conversationId) ?: return
        val now = System.currentTimeMillis()
        Inbox(context).add(
            c.source, c.accountId, c.threadKey, c.title, c.address,
            Message(conversationId = 0, externalId = "out:$now", sender = "Jij", body = text, time = now, outgoing = true, read = true),
        )
    }

    /** Opens the chat in the original app. Returns false when only the app itself can be launched or it is missing. */
    fun open(context: Context, conversationId: Long, source: Source): Boolean {
        actions[conversationId]?.open?.let { pending ->
            val options = if (android.os.Build.VERSION.SDK_INT >= 34) {
                android.app.ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    .toBundle()
            } else null
            if (runCatching { pending.send(context, 0, null, null, null, null, options) }.isSuccess) return true
        }
        val launch = source.bridgePackages.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) } ?: return false
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}

class BridgeService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    override fun onListenerConnected() {
        runCatching { activeNotifications?.forEach(::handle) }
    }

    override fun onListenerDisconnected() {
        requestRebind(ComponentName(this, BridgeService::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun handle(sbn: StatusBarNotification) {
        val source = Source.fromPackage(sbn.packageName) ?: return
        val settings = Prefs.get(this).current
        if (source.name !in settings.bridged) return
        val n = sbn.notification
        if (n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return
        if (n.category in listOf(Notification.CATEGORY_CALL, Notification.CATEGORY_SERVICE, Notification.CATEGORY_PROGRESS)) return

        val extras = n.extras
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val title = (style?.conversationTitle ?: extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()
        data class Line(val sender: String, val text: String, val time: Long, val mine: Boolean)
        val lines = style?.messages?.mapNotNull { m ->
            val text = m.text?.toString() ?: return@mapNotNull null
            Line(m.person?.name?.toString() ?: style.user.name.toString(), text, m.timestamp, m.person == null)
        }?.takeIf { it.isNotEmpty() } ?: run {
            val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
            if (text.isNullOrBlank()) return
            listOf(Line(title, text, if (n.`when` > 0) n.`when` else sbn.postTime, false))
        }
        val name = title.ifEmpty { lines.last().sender }
        val key = n.shortcutId?.takeIf { it.isNotBlank() } ?: name
        val reply = n.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }

        scope.launch {
            lock.withLock {
                val inbox = Inbox(this@BridgeService)
                val store = ConfluoDb.get(this@BridgeService).store()
                var muted = false
                for (line in lines) {
                    // Echoes of replies sent from Confluo are already stored.
                    if (line.mine) continue
                    val added = inbox.add(
                        source, 0, key, name, sbn.packageName,
                        Message(
                            conversationId = 0, externalId = "${line.time}:${line.text.hashCode()}", sender = line.sender,
                            body = line.text, time = line.time,
                        ),
                        isGroup = style?.isGroupConversation == true,
                    )
                    added?.let { muted = it.conversation.muted }
                }
                store.findConversation(source, 0, key)?.let { Bridge.remember(it.id, reply, n.contentIntent) }
                if (muted && settings.silenceBridgedWhenMuted) cancelNotification(sbn.key)
            }
        }
    }
}
