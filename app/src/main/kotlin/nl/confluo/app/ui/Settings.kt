package nl.confluo.app.ui

import nl.confluo.app.BuildConfig
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.provider.Telephony
import android.app.role.RoleManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import nl.confluo.ai.Assistant
import nl.confluo.app.BackupRepo
import nl.confluo.app.SyncWorker
import nl.confluo.bridge.Bridge
import nl.confluo.core.Source
import nl.confluo.design.EmptyState
import nl.confluo.design.Section
import nl.confluo.design.SettingRow
import nl.confluo.design.SwitchRow
import nl.confluo.design.accents
import nl.confluo.sms.Sms

@Composable
private fun Choice(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Column(Modifier.padding(16.dp)) {
        Text(title)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (id, label) -> FilterChip(selected == id, { onSelect(id) }, { Text(label) }) }
        }
    }
}

@Composable
private fun SettingsPage(ctx: Ctx, title: String, content: @Composable () -> Unit) {
    Page(title, back = ctx.nav::back) { modifier -> Column(modifier.verticalScroll(rememberScrollState())) { content() } }
}

/** Changes whenever the user returns from a system settings screen, so permission states are re-read. */
@Composable
private fun resumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return tick
}

/** Lite may not look up which apps are installed, so it simply tries them. */
fun openApp(ctx: Ctx, label: String, intents: List<Intent>) {
    for (intent in intents) {
        try {
            return ctx.activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }
    ctx.toast("$label is niet geïnstalleerd")
}

/** Turns on every installed chat app and opens the one switch that Android only lets the user flip. */
private fun linkInstalledChats(ctx: Ctx): Boolean {
    val installed = Source.entries.filter { s -> s.bridged && s.bridgePackages.any { ctx.activity.packageManager.getLaunchIntentForPackage(it) != null } }
    if (installed.isEmpty()) return false
    ctx.prefs.update { it.copy(bridged = it.bridged + installed.map { s -> s.name }) }
    if (!Bridge.hasAccess(ctx.activity)) ctx.open(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    return true
}

@Composable
fun Onboarding(ctx: Ctx) {
    val setUpAll = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val sms = Sms(ctx.activity)
        if (BuildConfig.FULL && sms.granted(Manifest.permission.READ_SMS)) ctx.run { ctx.toast("${sms.import()} sms-berichten geïmporteerd") }
        ctx.prefs.update { it.copy(onboarded = true) }
        ctx.nav.go(Screen.Connections)
        if (BuildConfig.FULL) linkInstalledChats(ctx)
    }
    val linkAll = rememberLinkAll(ctx) { ctx.prefs.update { it.copy(onboarded = true) } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        EmptyState(Icons.Rounded.Forum, "Welkom bij Confluo", "Al je berichten in één rustige inbox. Jij kiest wat je koppelt; alles blijft op dit toestel.")
        Section {
            if (BuildConfig.FULL) SettingRow("Sms", "Lees en verstuur sms-berichten", Icons.Rounded.Forum)
            SettingRow("E-mail", "Gmail, Yahoo, iCloud, Outlook en IMAP", Icons.Rounded.Mail)
            SettingRow("Chatapps", if (BuildConfig.FULL) "WhatsApp, Telegram, Signal, Discord en meer via hun meldingen" else "WhatsApp, Discord, Telegram, Instagram en Messenger", Icons.Rounded.Link)
            SettingRow("Privacy", "Geen advertenties, geen tracking, geen Confluo-server", Icons.Rounded.Shield)
        }
        Section("Kies je teams (later aan te passen bij Contacten)") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Familie", "Vrienden", "Werk", "Gaming", "Sport", "School").forEach { team ->
                    val chosen = team in ctx.settings.teams
                    FilterChip(chosen, { ctx.prefs.update { it.copy(teams = if (chosen) it.teams - team else it.teams + team) } }, { Text(team) })
                }
            }
        }
        Button(
            onClick = {
                if (!BuildConfig.FULL) {
                    linkAll()
                    return@Button
                }
                val base = smsPermissions.toList()
                val notify = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
                setUpAll.launch((base + notify).distinct().toTypedArray())
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        ) { Text(if (BuildConfig.FULL) "Alles instellen" else "Alles koppelen") }
        Text(
            if (BuildConfig.FULL) "Vraagt toegang tot sms, contacten en meldingen en zet je geïnstalleerde chatapps aan. Zet daarna \"Confluo berichtenbrug\" aan in het scherm dat opent."
            else "Vraagt microfoon, camera en meldingen om te kunnen bellen, en opent daarna elke app één keer om in te loggen. Lite leest geen sms, geen andere meldingen en niet je adresboek.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 24.dp),
        )
        TextButton(onClick = { ctx.prefs.update { it.copy(onboarded = true) }; ctx.nav.go(Screen.Connections) }, modifier = Modifier.fillMaxWidth()) { Text("Zelf kiezen") }
        TextButton(onClick = { ctx.prefs.update { it.copy(onboarded = true) } }, modifier = Modifier.fillMaxWidth()) { Text("Later") }
    }
}

@Composable
fun SettingsScreen(ctx: Ctx) {
    val accounts by remember { ctx.store.accounts() }.collectAsState(initial = emptyList())
    Page("Instellingen") { modifier ->
        Column(modifier.verticalScroll(rememberScrollState())) {
            Section("Accounts") {
                accounts.filter { it.type == "email" }.forEach { a ->
                    SettingRow(a.label, if (a.error.isEmpty()) a.address else a.error, Icons.Rounded.Mail, { ctx.nav.go(Screen.EditAccount(a.id)) })
                }
                SettingRow("Mailaccount toevoegen", icon = Icons.Rounded.Mail, onClick = { ctx.nav.go(Screen.AddAccount) })
                SettingRow("Koppelingen en status", if (BuildConfig.FULL) "Sms, chatapps, Discord" else "Chatapps, Discord en e-mail", Icons.Rounded.Link, { ctx.nav.go(Screen.Connections) })
            }
            Section("App") {
                SettingRow("Weergave", "Thema, kleur, lettergrootte, chatbubbels", Icons.Rounded.Palette, { ctx.nav.go(Screen.Appearance) })
                SettingRow("Privacy en beveiliging", "App-vergrendeling, tracking, gegevens wissen", Icons.Rounded.Shield, { ctx.nav.go(Screen.Privacy) })
                SettingRow("Meldingen en synchronisatie", "Geluid, stille uren, interval", Icons.Rounded.Notifications, { ctx.nav.go(Screen.Notifications) })
                SettingRow("AI-assistent", if (ctx.settings.aiEnabled) "Aan" else "Uit (optioneel)", Icons.Rounded.AutoAwesome, { ctx.nav.go(Screen.Ai) })
                SettingRow("Back-up en export", "Versleuteld bestand", Icons.Rounded.Backup, { ctx.nav.go(Screen.Backup) })
                UpdateRow(ctx)
                SwitchRow("Zelf naar updates zoeken", ctx.settings.updateCheck, "Kijkt één keer per dag op GitHub. Installeren gebeurt pas als je tikt") { on -> ctx.prefs.update { it.copy(updateCheck = on) } }
            }
        }
    }
}

@Composable
fun AppearanceScreen(ctx: Ctx) = SettingsPage(ctx, "Weergave") {
    val s = ctx.settings
    Section {
        Choice("Thema", listOf("system" to "Systeem", "light" to "Licht", "dark" to "Donker", "amoled" to "AMOLED"), s.theme) { v -> ctx.prefs.update { it.copy(theme = v) } }
        Choice("Accentkleur", accents.map { it.id to it.label }, s.accent) { v -> ctx.prefs.update { it.copy(accent = v) } }
        Choice("Chatbubbels", listOf("rounded" to "Rond", "tail" to "Met punt", "square" to "Strak"), s.bubbles) { v -> ctx.prefs.update { it.copy(bubbles = v) } }
        Column(Modifier.padding(16.dp)) {
            Text("Lettergrootte ${(s.fontScale * 100).toInt()}%")
            Slider(s.fontScale, { v -> ctx.prefs.update { it.copy(fontScale = v) } }, valueRange = 0.85f..1.3f, steps = 8)
        }
        SwitchRow("Compacte weergave", s.compact) { v -> ctx.prefs.update { it.copy(compact = v) } }
        SwitchRow("Animaties", s.animations) { v -> ctx.prefs.update { it.copy(animations = v) } }
        SwitchRow("Haptische feedback", s.haptics) { v -> ctx.prefs.update { it.copy(haptics = v) } }
    }
}

@Composable
fun PrivacyScreen(ctx: Ctx) = SettingsPage(ctx, "Privacy en beveiliging") {
    val s = ctx.settings
    var wipe by remember { mutableStateOf(false) }
    Section {
        SwitchRow("App-vergrendeling", s.appLock, "Vingerafdruk, gezicht of schermvergrendeling") { v ->
            if (!ctx.activity.canAuthenticate()) ctx.toast("Stel eerst een schermvergrendeling in op je toestel")
            else ctx.activity.authenticate("Bevestigen") { ctx.prefs.update { it.copy(appLock = v) } }
        }
        SwitchRow("Schermafbeeldingen blokkeren", s.screenSecurity) { v -> ctx.prefs.update { it.copy(screenSecurity = v) } }
        SwitchRow("Inhoud in meldingen verbergen", s.privateNotifications) { v -> ctx.prefs.update { it.copy(privateNotifications = v) } }
        SwitchRow("Trackingbeveiliging in e-mail", s.blockRemoteContent, "Externe afbeeldingen niet automatisch laden") { v -> ctx.prefs.update { it.copy(blockRemoteContent = v) } }
        SettingRow("Toestemmingen beheren", "Open de Android-instellingen van Confluo", onClick = {
            ctx.open(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.activity.packageName}")))
        })
        SettingRow("Alle lokale gegevens wissen", "Berichten, accounts, sleutels en instellingen", onClick = { wipe = true })
    }
    if (wipe) {
        AlertDialog(
            onDismissRequest = { wipe = false },
            title = { Text("Alles wissen?") },
            text = { Text("Dit kan niet ongedaan worden gemaakt. Sms en e-mail op de server of in Android blijven bestaan. Confluo sluit daarna.") },
            confirmButton = {
                TextButton(onClick = { ctx.activity.getSystemService(android.app.ActivityManager::class.java).clearApplicationUserData() }) { Text("Wissen") }
            },
            dismissButton = { TextButton(onClick = { wipe = false }) { Text("Annuleren") } },
        )
    }
}

@Composable
fun NotificationsScreen(ctx: Ctx) = SettingsPage(ctx, "Meldingen en synchronisatie") {
    val s = ctx.settings
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun time(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)
    Section("Meldingen") {
        if (Build.VERSION.SDK_INT >= 33) SettingRow("Meldingen toestaan", onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) })
        SwitchRow("Meldingen van Confluo", s.notifications, "Voor sms en e-mail; chatapps melden zichzelf") { v -> ctx.prefs.update { it.copy(notifications = v) } }
        SwitchRow("Geluid", s.sound) { v -> ctx.prefs.update { it.copy(sound = v) } }
        SwitchRow("Trillen", s.vibrate) { v -> ctx.prefs.update { it.copy(vibrate = v) } }
        SwitchRow("Stille uren", s.quietEnabled, "Favorieten en belangrijke gesprekken komen wel door") { v -> ctx.prefs.update { it.copy(quietEnabled = v) } }
        if (s.quietEnabled) {
            Choice("Van", listOf(20, 21, 22, 23, 0).map { "${it * 60}" to time(it * 60) }, "${s.quietStart}") { v -> ctx.prefs.update { it.copy(quietStart = v.toInt()) } }
            Choice("Tot", listOf(6, 7, 8, 9, 10).map { "${it * 60}" to time(it * 60) }, "${s.quietEnd}") { v -> ctx.prefs.update { it.copy(quietEnd = v.toInt()) } }
        }
        SwitchRow("Meldingen van gedempte chats wegvegen", s.silenceBridgedWhenMuted, "Geldt voor gekoppelde chatapps") { v -> ctx.prefs.update { it.copy(silenceBridgedWhenMuted = v) } }
    }
    Section("E-mail synchroniseren") {
        Choice("Interval", listOf("0" to "Handmatig", "15" to "15 min", "30" to "30 min", "60" to "1 uur", "240" to "4 uur"), "${s.syncMinutes}") { v ->
            ctx.prefs.update { it.copy(syncMinutes = v.toInt()) }
            SyncWorker.schedule(ctx.activity, v.toInt())
        }
        Text("Android kan synchronisatie uitstellen om de batterij te sparen; dit is geen directe push.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
    }
}

private val smsPermissions = arrayOf(
    Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_CONTACTS,
)

@Composable
fun ConnectionsScreen(ctx: Ctx) = SettingsPage(ctx, "Koppelingen") {
    val tick = resumeTick()
    val sms = remember { Sms(ctx.activity) }
    var version by remember { mutableIntStateOf(0) }
    val smsGranted = remember(tick, version) { sms.granted(Manifest.permission.READ_SMS) }
    val isDefault = remember(tick, version) { sms.isDefault }
    val bridgeAccess = remember(tick, version) { Bridge.hasAccess(ctx.activity) }
    var warnDefault by remember { mutableStateOf(false) }

    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        version++
        ctx.run { ctx.toast("${sms.import()} sms-berichten geïmporteerd") }
    }
    val askRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { version++ }

    Section("Direct inloggen") {
        SettingRow("WhatsApp, Discord, Telegram en meer", "Log in en chat binnen Confluo", Icons.Rounded.Link, { ctx.nav.tab(Screen.WebApps) })
    }
    if (!BuildConfig.FULL) Section("Open je chatapps") {
        SettingRow("Sms", "Opent je eigen sms-app", Icons.Rounded.Forum, { openApp(ctx, "Sms-app", listOf(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING))) })
        Source.entries.filter { it.bridged }.forEach { source ->
            SettingRow(source.label, icon = Icons.Rounded.Forum, onClick = {
                openApp(ctx, source.label, source.bridgePackages.map { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(it) })
            })
        }
        Text(
            "Dit opent de losse apps. Wil je hun berichten in je Confluo-inbox? Log dan in bij Apps. Sms lezen kan alleen in de volledige versie.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp),
        )
    }
    if (BuildConfig.FULL) Section("Sms") {
        SettingRow(
            if (smsGranted) "Sms gekoppeld" else "Sms koppelen",
            "Confluo leest berichten en contacten om je inbox te vullen. Versturen kost wat je provider rekent.",
            onClick = { askSms.launch(smsPermissions) },
        )
        SettingRow(if (isDefault) "Confluo is je standaard sms-app" else "Als standaard sms-app instellen", "Mms en RCS worden nog niet ondersteund", onClick = {
            if (!isDefault) warnDefault = true
        })
        Text(
            "Grijs of geweigerd? Bij een zelf geïnstalleerde APK moet je eerst in de app-info (⋮) \"Beperkte instellingen toestaan\" kiezen.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp),
        )
    }
    if (BuildConfig.FULL) Section("Chatapps (berichtenbrug)") {
        SettingRow("WhatsApp en andere chatapps in één keer koppelen", "Geen wachtwoord nodig: zet hierna \"Confluo berichtenbrug\" aan", Icons.Rounded.Forum, {
            if (!linkInstalledChats(ctx)) ctx.toast("Geen ondersteunde chatapp gevonden")
        })
        SettingRow(
            if (bridgeAccess) "Meldingstoegang staat aan" else "Meldingstoegang geven",
            "Android geeft Confluo dan alle meldingen; alleen die van de apps die je hieronder aanzet worden opgeslagen. Geschiedenis van vóór de koppeling is niet beschikbaar.",
            onClick = { ctx.open(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
        )
        Source.entries.filter { it.bridged }.forEach { source ->
            val installed = source.bridgePackages.any { ctx.activity.packageManager.getLaunchIntentForPackage(it) != null }
            SwitchRow(source.label, source.name in ctx.settings.bridged, if (installed) "Geïnstalleerd" else "Niet geïnstalleerd") { on ->
                ctx.prefs.update { it.copy(bridged = if (on) it.bridged + source.name else it.bridged - source.name) }
            }
        }
        Text(
            "WhatsApp Business Cloud API is niet ingebouwd: die vereist een eigen server voor inkomende berichten. Persoonlijke chats lopen via de officiële app.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp),
        )
    }
    Section("Accounts") {
        SettingRow("Discord (OAuth2)", "Profiel en servers", onClick = { ctx.nav.go(Screen.Discord) })
        SettingRow("E-mail toevoegen", "Gmail, Yahoo, iCloud, Outlook, IMAP", onClick = { ctx.nav.go(Screen.AddAccount) })
    }

    if (warnDefault) {
        AlertDialog(
            onDismissRequest = { warnDefault = false },
            title = { Text("Let op: mms werkt nog niet") },
            text = { Text("Als Confluo je standaard sms-app is, kun je geen mms (foto's, sommige groepsberichten) ontvangen of bekijken. Die kunnen verloren gaan. Doorgaan?") },
            confirmButton = {
                TextButton(onClick = {
                    warnDefault = false
                    askSms.launch(smsPermissions)
                    val intent = if (Build.VERSION.SDK_INT >= 29) {
                        ctx.activity.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_SMS)
                    } else {
                        Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, ctx.activity.packageName)
                    }
                    askRole.launch(intent)
                }) { Text("Toch instellen") }
            },
            dismissButton = { TextButton(onClick = { warnDefault = false }) { Text("Annuleren") } },
        )
    }
}

@Composable
fun AiScreen(ctx: Ctx) = SettingsPage(ctx, "AI-assistent") {
    var key by remember { mutableStateOf("") }
    var stored by remember { mutableStateOf(ctx.vault.get("ai.key") != null) }
    Section {
        SwitchRow("AI-assistent gebruiken", ctx.settings.aiEnabled, "Gratis op je telefoon, of betaald via Claude") { v -> ctx.prefs.update { it.copy(aiEnabled = v) } }
    }
    if (BuildConfig.LOCAL_AI) LocalAiSection(ctx)
    Section("Claude (online, betaald)") {
        SettingRow(if (ctx.settings.localModel.isEmpty()) "✓ Claude is in gebruik" else "Claude gebruiken", "Met je eigen Anthropic API-sleutel", onClick = { ctx.prefs.update { it.copy(localModel = "") } })
        Choice("Model", Assistant.models, ctx.settings.aiModel) { v -> ctx.prefs.update { it.copy(aiModel = v) } }
        Text(
            "Er wordt alleen iets naar Claude verstuurd als je zelf een AI-actie kiest en bevestigt. De assistent kan niets versturen. " +
                "Anthropic bewaart verzoeken aan Claude Opus 5.6 30 dagen.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp),
        )
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Input(if (stored) "Sleutel is opgeslagen · vervangen" else "API-sleutel", key, { key = it }, secret = true)
        Button(enabled = key.isNotBlank(), onClick = { ctx.vault.put("ai.key", key.trim()); key = ""; stored = true; ctx.toast("Versleuteld opgeslagen") }) { Text("Opslaan") }
        if (stored) TextButton(onClick = { ctx.vault.remove("ai.key"); stored = false }) { Text("Sleutel verwijderen") }
        TextButton(onClick = { ctx.openUrl("https://platform.claude.com/settings/keys") }) { Text("Sleutel aanmaken") }
    }
}

@Composable
fun BackupScreen(ctx: Ctx) = SettingsPage(ctx, "Back-up en export") {
    var passphrase by remember { mutableStateOf("") }
    var last by rememberSaveable { mutableStateOf("") }
    var confirmUri by remember { mutableStateOf<Uri?>(null) }
    val repo = remember { BackupRepo(ctx.activity) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) ctx.run("Back-up gemaakt") {
            repo.export(uri, passphrase.toCharArray())
            last = "Laatste back-up: ${fullTime(System.currentTimeMillis())}"
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { confirmUri = it }
    Section {
        Text(
            "Bevat instellingen, accountconfiguratie, gesprekken en concepten, versleuteld met jouw wachtwoord. " +
                "Geen wachtwoorden, tokens of bijlagen: na herstel meld je accounts opnieuw aan. Zonder wachtwoord is het bestand niet te openen.",
            modifier = Modifier.padding(16.dp),
        )
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Input("Back-upwachtwoord (min. 8 tekens)", passphrase, { passphrase = it }, secret = true)
        Button(enabled = passphrase.length >= 8, onClick = { export.launch("confluo-backup.cflb") }) { Text("Back-up maken") }
        TextButton(enabled = passphrase.length >= 8, onClick = { restore.launch(arrayOf("*/*")) }) { Text("Herstellen uit bestand") }
        if (last.isNotEmpty()) Text(last, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    confirmUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { confirmUri = null },
            title = { Text("Herstellen?") },
            text = { Text("De huidige gegevens in Confluo worden vervangen door die uit de back-up.") },
            confirmButton = { TextButton(onClick = { confirmUri = null; ctx.run("Hersteld") { repo.restore(uri, passphrase.toCharArray()) } }) { Text("Herstellen") } },
            dismissButton = { TextButton(onClick = { confirmUri = null }) { Text("Annuleren") } },
        )
    }
}
