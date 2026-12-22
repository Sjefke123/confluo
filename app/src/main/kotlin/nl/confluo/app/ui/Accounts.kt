package nl.confluo.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.confluo.core.Account
import nl.confluo.design.Section
import nl.confluo.design.SettingRow
import nl.confluo.design.SwitchRow
import nl.confluo.mail.OAuth
import nl.confluo.mail.Provider
import nl.confluo.mail.Providers
import org.json.JSONObject

@Composable
fun Input(label: String, value: String, onChange: (String) -> Unit, secret: Boolean = false, type: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else type, autoCorrectEnabled = false),
    )
}

/** State of an OAuth login that is waiting for the browser; kept encrypted because Android may stop the app meanwhile. */
fun Ctx.startOAuth(kind: String, endpoint: OAuth.Endpoint, clientId: String, extra: JSONObject = JSONObject()) {
    val state = OAuth.randomString()
    val verifier = OAuth.randomString()
    vault.put("oauth.pending", extra.put("kind", kind).put("state", state).put("verifier", verifier).put("clientId", clientId).toString())
    openTab(OAuth.authorizeUrl(endpoint, clientId, state, verifier))
}

@Composable
fun OAuthHandler(ctx: Ctx) {
    LaunchedEffect(ctx.activity.oauthResult) {
        val uri = ctx.activity.oauthResult ?: return@LaunchedEffect
        ctx.activity.oauthResult = null
        val pending = ctx.vault.get("oauth.pending")?.let(::JSONObject) ?: return@LaunchedEffect
        if (uri.getQueryParameter("state") != pending.getString("state")) return@LaunchedEffect
        ctx.vault.remove("oauth.pending")
        val code = uri.getQueryParameter("code")
        if (code == null) return@LaunchedEffect ctx.toast("Aanmelden geannuleerd")
        ctx.run("Account gekoppeld") {
            val discord = pending.getString("kind") == "discord"
            val endpoint = if (discord) OAuth.discord else OAuth.microsoft
            val params = mapOf(
                "client_id" to pending.getString("clientId"), "grant_type" to "authorization_code", "code" to code,
                "redirect_uri" to OAuth.REDIRECT, "code_verifier" to pending.getString("verifier"),
            )
            val response = withContext(Dispatchers.IO) { OAuth.token(endpoint, params) }
            if (discord) {
                saveDiscordAccount(ctx, pending.getString("clientId"), JSONObject(response))
                ctx.nav.go(Screen.Discord)
            } else {
                val p = Providers.byId("outlook")
                val address = pending.getString("address")
                ctx.mail.addWithOAuth(
                    Account(
                        type = "email", label = pending.getString("label"), address = address, provider = p.id, imapHost = p.imapHost,
                        imapPort = p.imapPort, smtpHost = p.smtpHost, smtpPort = p.smtpPort, auth = "oauth", oauthClientId = pending.getString("clientId"),
                    ),
                    response,
                )
                ctx.nav.tab(Screen.Mail)
            }
        }
    }
}

@Composable
fun AddAccountScreen(ctx: Ctx) {
    var providerId by rememberSaveable { mutableStateOf("gmail") }
    var label by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var imap by rememberSaveable { mutableStateOf("") }
    var imapPort by rememberSaveable { mutableStateOf("993") }
    var smtp by rememberSaveable { mutableStateOf("") }
    var smtpPort by rememberSaveable { mutableStateOf("465") }
    var clientId by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val p: Provider = Providers.byId(providerId)
    val custom = providerId == "custom"

    Page("Account toevoegen", back = ctx.nav::back) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Providers.all.forEach { FilterChip(providerId == it.id, { providerId = it.id }, { Text(it.name) }) }
            }
            Text(p.help, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (p.helpUrl.isNotEmpty()) TextButton(onClick = { ctx.openUrl(p.helpUrl) }) { Text("Openen in browser") }
            Input("Naam, bijvoorbeeld \"Werk\"", label, { label = it })
            Input("E-mailadres", address, { address = it }, type = KeyboardType.Email)
            if (p.oauth) Input("Client-ID van je app-registratie", clientId, { clientId = it })
            else Input(if (custom) "Wachtwoord of app-wachtwoord" else "App-wachtwoord", password, { password = it }, secret = true)
            if (custom) {
                Input("IMAP-server", imap, { imap = it })
                Input("IMAP-poort (993 = TLS, anders STARTTLS)", imapPort, { imapPort = it }, type = KeyboardType.Number)
                Input("SMTP-server", smtp, { smtp = it })
                Input("SMTP-poort (465 = TLS, anders STARTTLS)", smtpPort, { smtpPort = it }, type = KeyboardType.Number)
            }
            Button(
                enabled = !busy && address.contains('@') && (if (p.oauth) clientId.isNotBlank() else password.isNotBlank()) &&
                    (!custom || imap.isNotBlank() && smtp.isNotBlank()),
                onClick = {
                    val name = label.trim().ifEmpty { address.trim() }
                    if (p.oauth) {
                        ctx.startOAuth("outlook", OAuth.microsoft, clientId.trim(), JSONObject().put("label", name).put("address", address.trim()))
                    } else {
                        busy = true
                        ctx.run {
                            try {
                                ctx.mail.addWithPassword(
                                    Account(
                                        type = "email", label = name, address = address.trim(), provider = p.id,
                                        imapHost = if (custom) imap.trim() else p.imapHost, imapPort = if (custom) imapPort.toInt() else p.imapPort,
                                        smtpHost = if (custom) smtp.trim() else p.smtpHost, smtpPort = if (custom) smtpPort.toInt() else p.smtpPort,
                                    ),
                                    // Google shows app passwords in groups of four with spaces.
                                    if (providerId == "gmail") password.replace(" ", "") else password,
                                )
                                ctx.nav.tab(Screen.Mail)
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            ) { Text(if (busy) "Verbinding testen…" else if (p.oauth) "Aanmelden bij Microsoft" else "Verbinden") }
            Text(
                "Proton Mail: Proton biedt IMAP alleen via Proton Mail Bridge op een computer, niet op Android. Daarom kan Confluo Proton niet koppelen.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun EditAccountScreen(ctx: Ctx, id: Long) {
    val accounts by remember { ctx.store.accounts() }.collectAsState(initial = emptyList())
    var confirm by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    val a = accounts.firstOrNull { it.id == id } ?: return
    var label by rememberSaveable(id) { mutableStateOf(a.label) }
    var signature by rememberSaveable(id) { mutableStateOf(a.signature) }
    Page(a.label, back = ctx.nav::back) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState())) {
            Section("Account") {
                SettingRow(a.address, if (a.error.isEmpty()) "Verbonden · laatste synchronisatie ${if (a.lastSync == 0L) "nog niet" else fullTime(a.lastSync)}" else a.error)
                SwitchRow("Meldingen", a.notify) { ctx.run { ctx.store.upsert(a.copy(notify = it)) } }
                SwitchRow("Standaard afzender", ctx.settings.defaultAccount == a.id) { on -> ctx.prefs.update { it.copy(defaultAccount = if (on) a.id else 0) } }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Input("Naam", label, { label = it })
                OutlinedTextField(signature, { signature = it }, Modifier.fillMaxWidth(), label = { Text("Handtekening") }, minLines = 3)
                Button(onClick = { ctx.run("Opgeslagen") { ctx.store.upsert(a.copy(label = label.ifBlank { a.address }, signature = signature)) } }) { Text("Opslaan") }
                if (a.auth == "password") {
                    Input("Nieuw (app-)wachtwoord", password, { password = it }, secret = true)
                    TextButton(enabled = password.isNotBlank(), onClick = {
                        ctx.mail.updatePassword(a.id, if (a.provider == "gmail") password.replace(" ", "") else password)
                        password = ""
                        ctx.run { ctx.toast(ctx.mail.sync(a.id, listOf("INBOX")) ?: "Verbinding hersteld") }
                    }) { Text("Verbinding herstellen") }
                } else {
                    TextButton(onClick = {
                        ctx.startOAuth("outlook", OAuth.microsoft, a.oauthClientId, JSONObject().put("label", a.label).put("address", a.address))
                    }) { Text("Opnieuw aanmelden") }
                }
                TextButton(onClick = { confirm = true }) { Text("Account verwijderen", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Account verwijderen?") },
            text = { Text("Lokale berichten en concepten van ${a.address} worden gewist. Op de server verandert niets.") },
            confirmButton = { TextButton(onClick = { confirm = false; ctx.nav.back(); ctx.run { ctx.mail.remove(a.id) } }) { Text("Verwijderen") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annuleren") } },
        )
    }
}
