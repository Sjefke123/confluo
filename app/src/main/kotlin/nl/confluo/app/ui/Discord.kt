package nl.confluo.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.confluo.core.Account
import nl.confluo.design.Avatar
import nl.confluo.design.Section
import nl.confluo.design.SettingRow
import nl.confluo.discord.DiscordApi
import nl.confluo.discord.Guild
import nl.confluo.mail.OAuth
import org.json.JSONObject

suspend fun saveDiscordAccount(ctx: Ctx, clientId: String, tokens: JSONObject) {
    val token = tokens.getString("access_token")
    val user = withContext(Dispatchers.IO) { DiscordApi.me(token) }
    val existing = ctx.store.allAccounts().firstOrNull { it.type == "discord" && it.address == user.id }
    val inserted = ctx.store.upsert(Account(existing?.id ?: 0, "discord", user.displayName, user.id, "discord", oauthClientId = clientId))
    ctx.vault.put("discord.${existing?.id ?: inserted}", token)
}

@Composable
fun DiscordScreen(ctx: Ctx) {
    val accounts by remember { ctx.store.accounts() }.collectAsState(initial = emptyList())
    val discord = accounts.filter { it.type == "discord" }
    var selected by rememberSaveable { mutableStateOf(0L) }
    var guilds by remember { mutableStateOf<List<Guild>>(emptyList()) }
    var clientId by rememberSaveable { mutableStateOf("") }
    val active = discord.firstOrNull { it.id == selected } ?: discord.firstOrNull()

    LaunchedEffect(active?.id) {
        guilds = emptyList()
        val account = active ?: return@LaunchedEffect
        ctx.run {
            val token = ctx.vault.get("discord.${account.id}") ?: error("Koppel dit account opnieuw")
            guilds = withContext(Dispatchers.IO) { DiscordApi.guilds(token) }
        }
    }

    Page("Discord", back = ctx.nav::back) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState())) {
            Section("Wat kan wel en niet") {
                Text(
                    "Via OAuth2 ziet Confluo je profiel en servers. Discord staat apps van derden niet toe je DM's of kanalen te lezen of namens jou te sturen. " +
                        "Nieuwe berichten komen wel in de inbox via de berichtenbrug (Koppelingen), en je beantwoordt ze via de melding van Discord zelf.",
                    modifier = Modifier.padding(16.dp),
                )
            }
            if (discord.isNotEmpty()) {
                Section("Accounts") {
                    discord.forEach { a ->
                        SettingRow(a.label, if (a.id == active?.id) "Actief" else "Tik om te wisselen", onClick = { selected = a.id }) {
                            TextButton(onClick = { ctx.vault.remove("discord.${a.id}"); ctx.run { ctx.store.removeAccount(a.id) } }) { Text("Ontkoppelen") }
                        }
                    }
                }
            }
            if (guilds.isNotEmpty()) {
                Section("Servers (${guilds.size})") {
                    guilds.forEach { g ->
                        SettingRow(
                            g.name, (if (g.owner) "Eigenaar · " else "") + g.permissions.joinToString().ifEmpty { "Lid" },
                            onClick = { ctx.openUrl("https://discord.com/channels/${g.id}") },
                        ) { Avatar(g.name, 36) }
                    }
                }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Koppelen: maak gratis een applicatie in de Discord Developer Portal, zet onder OAuth2 \"Public Client\" aan, voeg de redirect confluo://oauth toe en plak de Client-ID.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { ctx.openUrl("https://discord.com/developers/applications") }) { Text("Developer Portal openen") }
                Input("Client-ID", clientId, { clientId = it })
                Button(enabled = clientId.trim().length >= 17, onClick = { ctx.startOAuth("discord", OAuth.discord, clientId.trim()) }) { Text("Discord-account koppelen") }
            }
        }
    }
}
