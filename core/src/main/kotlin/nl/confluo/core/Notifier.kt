package nl.confluo.core

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import java.util.Calendar

class Notifier(context: Context) {
    private val app = context.applicationContext

    fun show(conversation: Conversation, sender: String, text: String, account: Account? = null) {
        val s = Prefs.get(app).current
        if (!s.notifications || conversation.muted || conversation.spam || conversation.hidden) return
        if (account != null && !account.notify) return
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33
        ) {
            return
        }
        val priority = conversation.important || conversation.favorite
        val quiet = s.quietEnabled && !priority && Classifier.inQuietHours(minuteOfDay(), s.quietStart, s.quietEnd)
        val channel = channel(conversation.source, account, priority, quiet, s)

        val open = app.packageManager.getLaunchIntentForPackage(app.packageName)!!
            .putExtra(EXTRA_CONVERSATION, conversation.id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val content = PendingIntent.getActivity(app, conversation.id.toInt(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val builder = NotificationCompat.Builder(app, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (s.privateNotifications) "Nieuw bericht" else sender)
            .setContentText(if (s.privateNotifications) conversation.source.label else text)
            .setSubText(account?.label ?: conversation.source.label)
            .setContentIntent(content)
            .setAutoCancel(true)
            .setGroup("confluo.${conversation.source.name}")
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        if (!s.privateNotifications) builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))

        if (conversation.source == Source.SMS) {
            val reply = Intent(ACTION_REPLY).setPackage(app.packageName).putExtra(EXTRA_CONVERSATION, conversation.id)
            val pending = PendingIntent.getBroadcast(app, conversation.id.toInt(), reply, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            builder.addAction(
                NotificationCompat.Action.Builder(0, "Antwoorden", pending)
                    .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Antwoord").build())
                    .build(),
            )
        }
        runCatching { NotificationManagerCompat.from(app).notify(conversation.id.toInt(), builder.build()) }
    }

    fun cancel(conversationId: Long) = NotificationManagerCompat.from(app).cancel(conversationId.toInt())

    private fun channel(source: Source, account: Account?, priority: Boolean, quiet: Boolean, s: Settings): String {
        val kind = if (quiet) "quiet" else if (priority) "priority" else "normal"
        val id = "${source.name}.${account?.id ?: 0}.$kind.${s.sound}.${s.vibrate}"
        val name = buildString {
            append(account?.label ?: source.label)
            if (priority) append(" · prioriteit")
            if (quiet) append(" · stil")
        }
        val importance = if (quiet) NotificationManager.IMPORTANCE_LOW else if (priority) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
        val channel = NotificationChannel(id, name, importance)
        if (!s.sound) channel.setSound(null, null)
        channel.enableVibration(s.vibrate && !quiet)
        app.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        return id
    }

    private fun minuteOfDay() = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

    companion object {
        const val EXTRA_CONVERSATION = "conversationId"
        const val ACTION_REPLY = "nl.confluo.REPLY"
        const val KEY_REPLY = "reply"
    }
}
