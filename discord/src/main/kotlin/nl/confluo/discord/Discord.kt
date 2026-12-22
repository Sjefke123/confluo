package nl.confluo.discord

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class DiscordUser(val id: String, val username: String, val displayName: String, val avatarUrl: String?)

data class Guild(val id: String, val name: String, val iconUrl: String?, val owner: Boolean, val permissions: List<String>)

/**
 * The part of Discord's REST API that a user's OAuth2 token may use (scopes identify and guilds).
 * Discord does not let third party apps read or send a user's DMs or channel messages, and self-bots are forbidden.
 */
object DiscordApi {
    private val permissionBits = listOf(
        3 to "Beheerder", 5 to "Server beheren", 4 to "Kanalen beheren", 28 to "Rollen beheren",
        1 to "Leden verwijderen", 2 to "Leden bannen", 13 to "Berichten beheren", 11 to "Berichten sturen",
    )

    fun me(token: String): DiscordUser = parseUser(get("/users/@me", token))

    fun guilds(token: String): List<Guild> = parseGuilds(get("/users/@me/guilds", token))

    fun parseUser(json: String): DiscordUser {
        val o = JSONObject(json)
        val id = o.getString("id")
        val avatar = o.optString("avatar").takeIf { it.isNotEmpty() && it != "null" }
        return DiscordUser(
            id, o.getString("username"),
            o.optString("global_name").takeIf { it.isNotEmpty() && it != "null" } ?: o.getString("username"),
            avatar?.let { "https://cdn.discordapp.com/avatars/$id/$it.png?size=128" },
        )
    }

    fun parseGuilds(json: String): List<Guild> {
        val array = JSONArray(json)
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val id = o.getString("id")
            val icon = o.optString("icon").takeIf { it.isNotEmpty() && it != "null" }
            val bits = o.optString("permissions", "0").toBigIntegerOrNull() ?: java.math.BigInteger.ZERO
            Guild(
                id, o.getString("name"), icon?.let { "https://cdn.discordapp.com/icons/$id/$it.png?size=128" },
                o.optBoolean("owner"), permissionBits.filter { bits.testBit(it.first) }.map { it.second },
            )
        }
    }

    private fun get(path: String, token: String): String {
        val c = URL("https://discord.com/api/v10$path").openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("User-Agent", "DiscordBot (https://confluo.app, 1.0)")
        val code = c.responseCode
        check(code != 401) { "Discord-sessie verlopen; koppel opnieuw" }
        check(code != 429) { "Discord vraagt even te wachten (rate limit)" }
        check(code in 200..299) { "Discord-fout $code" }
        return c.inputStream.bufferedReader().readText()
    }
}
