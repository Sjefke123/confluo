package nl.confluo.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Drafts
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.confluo.ai.Task
import nl.confluo.app.SendWorker
import nl.confluo.core.Draft
import nl.confluo.design.EmptyState
import nl.confluo.design.Section
import nl.confluo.design.SettingRow
import nl.confluo.sms.Sms
import java.io.File
import java.util.Calendar

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, lines: Int = 1, email: Boolean = false) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines == 1, minLines = lines,
        keyboardOptions = if (email) KeyboardOptions(keyboardType = KeyboardType.Email) else KeyboardOptions.Default,
    )
}

/** Keeps one database row per open editor, however often it is saved. */
private class DraftHolder(var id: Long) {
    val lock = Mutex()
    var finished = false
}

@Composable
fun ComposeScreen(ctx: Ctx, start: Screen.Compose) {
    val accounts by remember { ctx.store.accounts() }.collectAsState(initial = emptyList())
    val mail = accounts.filter { it.type == "email" }
    var accountId by rememberSaveable { mutableStateOf(start.accountId) }
    var to by rememberSaveable { mutableStateOf(start.to) }
    var cc by rememberSaveable { mutableStateOf(start.cc) }
    var bcc by rememberSaveable { mutableStateOf(start.bcc) }
    var subject by rememberSaveable { mutableStateOf(start.subject) }
    var body by rememberSaveable { mutableStateOf(start.body) }
    var files by rememberSaveable { mutableStateOf("") }
    var inReplyTo by rememberSaveable { mutableStateOf(start.inReplyTo) }
    var showCc by rememberSaveable { mutableStateOf(start.cc.isNotEmpty() || start.bcc.isNotEmpty()) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var fromMenu by remember { mutableStateOf(false) }
    var scheduleMenu by remember { mutableStateOf(false) }
    var savedId by rememberSaveable { mutableStateOf(start.draftId) }
    val holder = remember { DraftHolder(savedId) }

    LaunchedEffect(mail.size) {
        if (mail.isEmpty() || loaded) return@LaunchedEffect
        val draft = if (savedId != 0L) ctx.store.draft(savedId) else null
        if (draft != null) {
            accountId = draft.accountId; to = draft.to; cc = draft.cc; bcc = draft.bcc; subject = draft.subject
            body = draft.body; files = draft.attachments; inReplyTo = draft.inReplyTo
            showCc = cc.isNotEmpty() || bcc.isNotEmpty()
            if (draft.scheduledAt != 0L) SendWorker.cancel(ctx.activity, draft.id)
        } else {
            if (accountId == 0L) accountId = mail.firstOrNull { it.id == ctx.settings.defaultAccount }?.id ?: mail.firstOrNull { it.isDefault }?.id ?: mail[0].id
            val signature = mail.firstOrNull { it.id == accountId }?.signature.orEmpty()
            if (signature.isNotEmpty()) body = "\n\n-- \n$signature$body"
        }
        loaded = true
    }

    fun current(scheduledAt: Long = 0) = Draft(holder.id, accountId, to, cc, bcc, subject, body, files, inReplyTo, scheduledAt, System.currentTimeMillis())

    suspend fun save(scheduledAt: Long = 0): Long = holder.lock.withLock {
        ctx.store.save(current(scheduledAt)).also { holder.id = it; savedId = it }
    }

    fun worthSaving() = to.isNotBlank() || bcc != start.bcc || subject.isNotBlank() || files.isNotEmpty() || body != start.body && body.substringBefore("\n\n-- \n").isNotBlank()

    LaunchedEffect(accountId, to, cc, bcc, subject, body, files) {
        delay(1500)
        if (loaded && !holder.finished && worthSaving()) save()
    }
    DisposableEffect(Unit) {
        onDispose { if (loaded && !holder.finished && worthSaving()) ctx.appScope.launch { save() } }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        ctx.run { uris.forEach { files = (files.lines() + ctx.mail.importAttachment(it).path).filter(String::isNotBlank).joinToString("\n") } }
    }

    fun send() {
        if (to.isBlank() && cc.isBlank() && bcc.isBlank()) return ctx.toast("Vul een ontvanger in")
        sending = true
        holder.finished = true
        ctx.run {
            try {
                save()
                ctx.mail.send(current())
                ctx.toast("Verzonden")
                ctx.nav.back()
            } catch (e: Exception) {
                holder.finished = false
                save()
                throw e
            } finally {
                sending = false
            }
        }
    }

    fun schedule(at: Long) {
        if (to.isBlank() && cc.isBlank() && bcc.isBlank()) return ctx.toast("Vul een ontvanger in")
        holder.finished = true
        ctx.run {
            SendWorker.schedule(ctx.activity, save(at), at)
            ctx.toast("Gepland voor ${fullTime(at)}")
            ctx.nav.back()
        }
    }

    fun tomorrow(hour: Int, days: Int = 1) = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, days); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
    }.timeInMillis

    Page(
        "Nieuwe e-mail", back = ctx.nav::back,
        actions = {
            AiButton(ctx, listOf(Task.IMPROVE, Task.TRANSLATE), { body }) { body = it }
            IconButton(onClick = { pick.launch(arrayOf("*/*")) }) { Icon(Icons.Rounded.AttachFile, "Bijlage") }
            IconButton(onClick = { scheduleMenu = true }) { Icon(Icons.Rounded.Schedule, "Inplannen") }
            DropdownMenu(scheduleMenu, { scheduleMenu = false }) {
                listOf(
                    "Over 1 uur" to System.currentTimeMillis() + 3_600_000, "Morgenochtend 08:00" to tomorrow(8),
                    "Morgenmiddag 13:00" to tomorrow(13), "Over een week 09:00" to tomorrow(9, 7),
                ).forEach { (label, at) -> DropdownMenuItem({ Text(label) }, onClick = { scheduleMenu = false; schedule(at) }) }
            }
            IconButton(onClick = ::send, enabled = !sending && loaded) { Icon(Icons.AutoMirrored.Rounded.Send, "Versturen") }
        },
    ) { modifier ->
        if (mail.isEmpty()) {
            EmptyState(Icons.Rounded.Drafts, "Geen mailaccount", "Voeg eerst een account toe om te kunnen mailen.", modifier) {
                Button(onClick = { ctx.nav.go(Screen.AddAccount) }) { Text("Account toevoegen") }
            }
            return@Page
        }
        Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { fromMenu = true }) { Text("Van: ${mail.firstOrNull { it.id == accountId }?.address ?: "kies account"} ▾") }
            DropdownMenu(fromMenu, { fromMenu = false }) {
                mail.forEach { a -> DropdownMenuItem({ Text("${a.label} · ${a.address}") }, onClick = { accountId = a.id; fromMenu = false }) }
            }
            Field("Aan (meerdere met komma)", to, { to = it }, email = true)
            if (showCc) {
                Field("Cc", cc, { cc = it }, email = true)
                Field("Bcc", bcc, { bcc = it }, email = true)
            } else {
                TextButton(onClick = { showCc = true }) { Text("Cc / Bcc toevoegen") }
            }
            Field("Onderwerp", subject, { subject = it })
            files.lines().filter { it.isNotBlank() }.forEach { path ->
                InputChip(false, { files = files.lines().filter { it != path }.joinToString("\n") }, { Text(File(path).name) }, trailingIcon = { Icon(Icons.Rounded.Close, "Verwijderen") })
            }
            Field("Bericht", body, { body = it }, lines = 12)
        }
    }
}

@Composable
fun DraftsScreen(ctx: Ctx) {
    val drafts by remember { ctx.store.drafts() }.collectAsState(initial = emptyList())
    Page("Concepten en gepland", back = ctx.nav::back) { modifier ->
        if (drafts.isEmpty()) EmptyState(Icons.Rounded.Drafts, "Geen concepten", "Onafgemaakte en geplande e-mails verschijnen hier.", modifier)
        else Column(modifier.verticalScroll(rememberScrollState())) {
            drafts.forEach { d ->
                Section {
                    SettingRow(
                        d.subject.ifEmpty { "(geen onderwerp)" },
                        "Aan ${d.to.ifEmpty { "—" }}" + if (d.scheduledAt != 0L) "\nGepland: ${fullTime(d.scheduledAt)}" else "",
                        onClick = { ctx.nav.go(Screen.Compose(draftId = d.id)) },
                    ) {
                        IconButton(onClick = { SendWorker.cancel(ctx.activity, d.id); ctx.run { ctx.store.removeDraft(d.id) } }) { Icon(Icons.Rounded.Close, "Verwijderen") }
                    }
                    if (d.error.isNotEmpty()) Text(d.error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                }
            }
        }
    }
}

@Composable
fun NewSmsScreen(ctx: Ctx, start: Screen.NewSms) {
    var to by rememberSaveable { mutableStateOf(start.to) }
    var body by rememberSaveable { mutableStateOf(start.body) }
    fun send() = ctx.run {
        val sms = Sms(ctx.activity)
        val numbers = to.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        require(numbers.isNotEmpty() && body.isNotBlank()) { "Vul een nummer en bericht in" }
        numbers.forEach { sms.send(it, body.trim()) }
        val first = ctx.store.findConversation(nl.confluo.core.Source.SMS, 0, sms.threadKey(numbers[0]))
        if (first != null) ctx.nav.replace(Screen.Chat(first.id)) else ctx.nav.back()
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) send() else ctx.toast("Geen toestemming om sms te versturen") }
    Page("Nieuwe sms", back = ctx.nav::back) { modifier ->
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                to, { to = it }, Modifier.fillMaxWidth(), label = { Text("Telefoonnummer(s)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                supportingText = { Text("Meerdere nummers krijgen elk een aparte sms (geen groeps-mms).") },
            )
            Field("Bericht", body, { body = it }, lines = 4)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { if (Sms(ctx.activity).granted(Manifest.permission.SEND_SMS)) send() else ask.launch(Manifest.permission.SEND_SMS) }) { Text("Versturen") }
                TextButton(onClick = { ctx.nav.go(Screen.Compose()) }) { Text("Liever e-mail") }
                TextButton(onClick = { ctx.nav.tab(Screen.Contacts) }) { Text("Contacten") }
            }
        }
    }
}
