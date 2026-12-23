package nl.confluo.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Settings(
    val theme: String = "system", // system, light, dark, amoled
    val accent: String = "emerald",
    val fontScale: Float = 1f,
    val compact: Boolean = false,
    val bubbles: String = "rounded",
    val animations: Boolean = true,
    val haptics: Boolean = true,
    val appLock: Boolean = false,
    val screenSecurity: Boolean = false,
    val privateNotifications: Boolean = false,
    val blockRemoteContent: Boolean = true,
    val notifications: Boolean = true,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    val quietEnabled: Boolean = false,
    val quietStart: Int = 22 * 60,
    val quietEnd: Int = 7 * 60,
    val silenceBridgedWhenMuted: Boolean = false,
    val bridged: Set<String> = emptySet(),
    val syncMinutes: Int = 15,
    val autoDownload: Boolean = false,
    val aiEnabled: Boolean = false,
    val aiModel: String = "claude-opus-5-6",
    /** Id of the on-device model in use; empty means the Claude API. */
    val localModel: String = "",
    val onboarded: Boolean = false,
    /** Looks once a day whether a newer version of Confluo is on GitHub. */
    val updateCheck: Boolean = true,
    val defaultAccount: Long = 0,
    /** Contact groups; membership is stored per contact and never leaves the device. */
    val teams: Set<String> = setOf("Familie", "Vrienden", "Werk"),
    /** Contacts picked one by one in Lite, as "name<tab>number or address". */
    val picked: Set<String> = emptySet(),
)

class Prefs private constructor(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val flow: StateFlow<Settings> = state
    val current: Settings get() = state.value

    fun update(change: (Settings) -> Settings) {
        synchronized(this) {
            val next = change(state.value)
            write(next)
            state.value = next
        }
    }

    fun export(): Map<String, Any?> = sp.all

    fun import(values: Map<String, Any?>) {
        val e = sp.edit().clear()
        values.forEach { (k, v) ->
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> if (k == "fontScale") e.putFloat(k, v.toFloat()) else if (k == "defaultAccount") e.putLong(k, v.toLong()) else e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is Double -> e.putFloat(k, v.toFloat())
                is String -> e.putString(k, v)
                is Collection<*> -> e.putStringSet(k, v.map { it.toString() }.toSet())
            }
        }
        e.commit()
        state.value = read()
    }

    private fun read() = Settings().let { d ->
        Settings(
            theme = sp.getString("theme", d.theme)!!,
            accent = sp.getString("accent", d.accent)!!,
            fontScale = sp.getFloat("fontScale", d.fontScale),
            compact = sp.getBoolean("compact", d.compact),
            bubbles = sp.getString("bubbles", d.bubbles)!!,
            animations = sp.getBoolean("animations", d.animations),
            haptics = sp.getBoolean("haptics", d.haptics),
            appLock = sp.getBoolean("appLock", d.appLock),
            screenSecurity = sp.getBoolean("screenSecurity", d.screenSecurity),
            privateNotifications = sp.getBoolean("privateNotifications", d.privateNotifications),
            blockRemoteContent = sp.getBoolean("blockRemoteContent", d.blockRemoteContent),
            notifications = sp.getBoolean("notifications", d.notifications),
            sound = sp.getBoolean("sound", d.sound),
            vibrate = sp.getBoolean("vibrate", d.vibrate),
            quietEnabled = sp.getBoolean("quietEnabled", d.quietEnabled),
            quietStart = sp.getInt("quietStart", d.quietStart),
            quietEnd = sp.getInt("quietEnd", d.quietEnd),
            silenceBridgedWhenMuted = sp.getBoolean("silenceBridgedWhenMuted", d.silenceBridgedWhenMuted),
            bridged = sp.getStringSet("bridged", d.bridged)!!.toSet(),
            syncMinutes = sp.getInt("syncMinutes", d.syncMinutes),
            autoDownload = sp.getBoolean("autoDownload", d.autoDownload),
            aiEnabled = sp.getBoolean("aiEnabled", d.aiEnabled),
            aiModel = sp.getString("aiModel", d.aiModel)!!,
            localModel = sp.getString("localModel", d.localModel)!!,
            updateCheck = sp.getBoolean("updateCheck", d.updateCheck),
            onboarded = sp.getBoolean("onboarded", d.onboarded),
            defaultAccount = sp.getLong("defaultAccount", d.defaultAccount),
            teams = sp.getStringSet("teams", d.teams)!!.toSet(),
            picked = sp.getStringSet("picked", d.picked)!!.toSet(),
        )
    }

    private fun write(s: Settings) {
        sp.edit()
            .putString("theme", s.theme).putString("accent", s.accent).putFloat("fontScale", s.fontScale)
            .putBoolean("compact", s.compact).putString("bubbles", s.bubbles).putBoolean("animations", s.animations)
            .putBoolean("haptics", s.haptics).putBoolean("appLock", s.appLock).putBoolean("screenSecurity", s.screenSecurity)
            .putBoolean("privateNotifications", s.privateNotifications).putBoolean("blockRemoteContent", s.blockRemoteContent)
            .putBoolean("notifications", s.notifications).putBoolean("sound", s.sound).putBoolean("vibrate", s.vibrate)
            .putBoolean("quietEnabled", s.quietEnabled).putInt("quietStart", s.quietStart).putInt("quietEnd", s.quietEnd)
            .putBoolean("silenceBridgedWhenMuted", s.silenceBridgedWhenMuted).putStringSet("bridged", s.bridged)
            .putInt("syncMinutes", s.syncMinutes).putBoolean("autoDownload", s.autoDownload).putBoolean("aiEnabled", s.aiEnabled)
            .putString("aiModel", s.aiModel).putString("localModel", s.localModel).putBoolean("onboarded", s.onboarded).putBoolean("updateCheck", s.updateCheck).putLong("defaultAccount", s.defaultAccount)
            .putStringSet("teams", s.teams).putStringSet("picked", s.picked)
            .apply()
    }

    companion object {
        @Volatile private var instance: Prefs? = null
        fun get(context: Context) = instance ?: synchronized(this) { instance ?: Prefs(context.applicationContext).also { instance = it } }
    }
}
