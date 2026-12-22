package nl.confluo.app.ui

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import java.text.DateFormat
import java.util.Date

fun shortTime(time: Long): String = when {
    time <= 0 -> ""
    DateUtils.isToday(time) -> DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(time))
    System.currentTimeMillis() - time < 6 * DateUtils.DAY_IN_MILLIS -> java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(Date(time))
    else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(time))
}

fun fullTime(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))

/** Starts an external activity; returns false when no installed app can handle it. */
fun Ctx.open(intent: Intent): Boolean = runCatching { activity.startActivity(intent) }.isSuccess.also { if (!it) toast("Geen app gevonden om dit te openen") }

fun Ctx.openUrl(url: String) = open(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
