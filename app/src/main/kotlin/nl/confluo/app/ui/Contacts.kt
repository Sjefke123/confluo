package nl.confluo.app.ui

import nl.confluo.app.BuildConfig
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import nl.confluo.contacts.DeviceContacts
import nl.confluo.contacts.Merger
import nl.confluo.contacts.Person
import nl.confluo.core.ContactMark
import nl.confluo.core.Conversation
import nl.confluo.design.Avatar
import nl.confluo.design.EmptyState
import nl.confluo.design.SettingRow
import nl.confluo.design.Skeleton
import nl.confluo.design.SwitchRow
import nl.confluo.sms.Sms

private val fixedViews = listOf("Alle", "Favorieten", "Niet gesynchroniseerd")

private fun ContactMark.teams() = groups.split(',').filter { it.isNotEmpty() }

/** Prefers a Dutch mobile number, because a text to a landline rarely arrives. */
private fun mobile(p: Person) = p.phones.firstOrNull { n -> n.filter { it.isDigit() || it == '+' }.let { it.startsWith("06") || it.startsWith("+316") } }
    ?: p.phones.firstOrNull()

/** Without a mail account in Confluo the installed mail app does the sending, so no login is needed. */
private fun mailTeam(ctx: Ctx, addresses: List<String>, hasAccount: Boolean) {
    if (addresses.isEmpty()) return ctx.toast("Niemand in dit team heeft een e-mailadres")
    val list = addresses.joinToString(",")
    if (hasAccount) ctx.nav.go(Screen.Compose(bcc = list))
    else ctx.open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_BCC, addresses.toTypedArray()))
}

private fun matches(p: Person, c: Conversation) = c.address.isNotEmpty() && (
    p.emails.any { it.equals(c.address, true) } ||
        p.phones.any { Merger.phoneKey(it).length > 6 && Merger.phoneKey(it) == Merger.phoneKey(c.address) }
    ) || c.source.bridged && c.title.equals(p.name, true)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContactsScreen(ctx: Ctx) {
    var granted by remember { mutableStateOf(!BuildConfig.FULL || Sms(ctx.activity).granted(Manifest.permission.READ_CONTACTS)) }
    var people by remember { mutableStateOf<List<Person>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("Alle") }
    var selected by remember { mutableStateOf<Person?>(null) }
    var newTeam by remember { mutableStateOf<String?>(null) }
    val accounts by remember { ctx.store.accounts() }.collectAsState(initial = emptyList())
    val teams = ctx.settings.teams.sorted()
    val marks by remember { ctx.store.contactMarks() }.collectAsState(initial = emptyList())
    val conversations by remember { ctx.store.conversations() }.collectAsState(initial = emptyList())
    val byKey = marks.associateBy { it.contactKey }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    LaunchedEffect(granted, ctx.settings.picked) {
        if (granted) people = withContext(Dispatchers.IO) {
            if (BuildConfig.FULL) DeviceContacts.load(ctx.activity) else Merger.fromPicked(ctx.settings.picked)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        ctx.run {
            val entry = withContext(Dispatchers.IO) { DeviceContacts.readPicked(ctx.activity, uri) }
            if (entry == null) ctx.toast("Dit contact heeft geen nummer of adres") else ctx.prefs.update { it.copy(picked = it.picked + entry) }
        }
    }
    fun pickFrom(type: Uri) = try {
        pick.launch(Intent(Intent.ACTION_PICK, type))
    } catch (e: ActivityNotFoundException) {
        ctx.toast("Geen contacten-app gevonden")
    }

    Page("Contacten") { modifier ->
        if (!granted) {
            EmptyState(Icons.Rounded.Contacts, "Jouw contacten", "Confluo leest je Android-adresboek, inclusief gesynchroniseerde Google- en werkaccounts. Er wordt niets geüpload of gewijzigd.", modifier) {
                Button(onClick = { ask.launch(Manifest.permission.READ_CONTACTS) }) { Text("Toegang geven") }
            }
            return@Page
        }
        Column(modifier) {
            if (!BuildConfig.FULL) FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { pickFrom(Phone.CONTENT_URI) }) { Text("+ Telefoonnummer") }
                Button(onClick = { pickFrom(Email.CONTENT_URI) }) { Text("+ E-mailadres") }
                Text("Confluo Lite ziet alleen de contacten die je hier kiest.", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text("Contact zoeken") }, singleLine = true)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (fixedViews.take(2) + teams + fixedViews.last()).forEach { FilterChip(group == it, { group = it }, { Text(it) }) }
                FilterChip(false, { newTeam = "" }, { Text("+ Team") })
            }
            val visible = people?.filter { p ->
                val mark = byKey[p.key]
                val inGroup = when (group) {
                    "Alle" -> mark?.synced != false
                    "Favorieten" -> mark?.favorite == true
                    "Niet gesynchroniseerd" -> mark?.synced == false
                    else -> mark?.teams()?.contains(group) == true
                }
                inGroup && (query.isBlank() || p.name.contains(query, true) || p.phones.any { query in it } || p.emails.any { it.contains(query, true) })
            }?.sortedByDescending { byKey[it.key]?.favorite == true }
            if (group in teams) {
                val members = people.orEmpty().filter { byKey[it.key]?.teams()?.contains(group) == true && byKey[it.key]?.synced != false }
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = members.isNotEmpty(), onClick = {
                        mailTeam(ctx, members.mapNotNull { it.emails.firstOrNull() }, accounts.any { it.type == "email" })
                    }) { Text("E-mail team (Bcc)") }
                    if (BuildConfig.FULL) Button(enabled = members.isNotEmpty(), onClick = {
                        val numbers = members.mapNotNull(::mobile)
                        if (numbers.isEmpty()) ctx.toast("Niemand in dit team heeft een telefoonnummer")
                        else ctx.nav.go(Screen.NewSms(numbers.joinToString(", ")))
                    }) { Text("Sms team") }
                    TextButton(onClick = {
                        val name = group
                        group = "Alle"
                        ctx.run {
                            ctx.store.allContactMarks().filter { name in it.teams() }
                                .forEach { ctx.store.upsert(it.copy(groups = (it.teams() - name).joinToString(","))) }
                            ctx.prefs.update { it.copy(teams = it.teams - name) }
                        }
                    }) { Text("Team verwijderen") }
                }
                Text(
                    "${members.size} leden. Ze zien elkaars adres en nummer niet: e-mail gaat via Bcc${if (BuildConfig.FULL) ", elke sms apart" else ""}. Tik op een contact om het toe te voegen.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            when {
                visible == null -> Skeleton()
                visible.isEmpty() -> EmptyState(Icons.Rounded.Contacts, "Geen contacten", "Niets gevonden in deze weergave.") {
                    if (group in teams) Button(onClick = { group = "Alle" }) { Text("Leden kiezen") }
                }
                else -> LazyColumn {
                    items(visible) { p ->
                        Row(Modifier.fillMaxWidth()) {
                            SettingRow(
                                (if (byKey[p.key]?.favorite == true) "★ " else "") + p.name,
                                (p.phones + p.emails).firstOrNull().orEmpty() + if (p.merged > 1) " · ${p.merged} samengevoegd" else "",
                                onClick = { selected = p },
                            ) { Avatar(p.name, 40) }
                        }
                    }
                }
            }
        }
    }

    selected?.let { p ->
        val mark = byKey[p.key] ?: ContactMark(p.key)
        ModalBottomSheet(onDismissRequest = { selected = null }) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(p.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
                if (!BuildConfig.FULL) SettingRow("Uit Confluo verwijderen", "Je adresboek verandert niet", onClick = {
                    selected = null
                    ctx.prefs.update { s -> s.copy(picked = s.picked.filterNot { it.substringAfter('\t') in p.phones + p.emails }.toSet()) }
                })
                p.phones.forEach { number ->
                    SettingRow(number, "Sms sturen", onClick = {
                        selected = null
                        // Lite has no SMS permission, so the phone's own SMS app takes over.
                        if (BuildConfig.FULL) ctx.nav.go(Screen.NewSms(number)) else ctx.open(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")))
                    })
                    SettingRow("WhatsApp $number", "Opent de officiële WhatsApp-app (nummer met landcode werkt het best)", onClick = {
                        var digits = number.filter { it.isDigit() }
                        if (!number.trim().startsWith("+") && digits.startsWith("06")) digits = "31" + digits.drop(1)
                        ctx.open(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")))
                    })
                    SettingRow("Bellen", number, onClick = { ctx.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number)}"))) })
                }
                p.emails.forEach { mail -> SettingRow(mail, "E-mail sturen", onClick = { selected = null; ctx.nav.go(Screen.Compose(to = mail)) }) }
                if (p.accounts.isNotEmpty()) SettingRow("Accounts", p.accounts.joinToString())
                SwitchRow("Favoriet", mark.favorite) { ctx.run { ctx.store.upsert(mark.copy(favorite = it)) } }
                SwitchRow("In Confluo tonen (synchroniseren)", mark.synced) { ctx.run { ctx.store.upsert(mark.copy(synced = it)) } }
                Text("Teams", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val current = mark.teams()
                    teams.forEach { g ->
                        FilterChip(g in current, { ctx.run { ctx.store.upsert(mark.copy(groups = (if (g in current) current - g else current + g).joinToString(","))) } }, { Text(g) })
                    }
                }
                val history = conversations.filter { !it.hidden && matches(p, it) }
                if (history.isNotEmpty()) Text("Geschiedenis", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
                history.forEach { c -> SettingRow("${c.source.label} · ${shortTime(c.time)}", c.preview, onClick = { selected = null; ctx.nav.go(Screen.Chat(c.id)) }) }
            }
        }
    }

    newTeam?.let { name ->
        val clean = name.trim()
        AlertDialog(
            onDismissRequest = { newTeam = null },
            title = { Text("Nieuw team") },
            text = { OutlinedTextField(name, { newTeam = it.replace(",", "").take(30) }, label = { Text("Naam") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = clean.isNotEmpty() && (teams + fixedViews).none { it.equals(clean, true) }, onClick = {
                    ctx.prefs.update { it.copy(teams = it.teams + clean) }
                    newTeam = null
                    group = clean
                }) { Text("Maken") }
            },
            dismissButton = { TextButton(onClick = { newTeam = null }) { Text("Annuleren") } },
        )
    }
}
