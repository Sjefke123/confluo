package nl.confluo.app.ui

import android.content.Intent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.ReplyAll
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Drafts
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import nl.confluo.ai.Task
import nl.confluo.app.folderFor
import nl.confluo.app.folderList
import nl.confluo.core.Account
import nl.confluo.core.Message
import nl.confluo.design.Avatar
import nl.confluo.design.EmptyState
import nl.confluo.design.SettingRow
import nl.confluo.design.tap
import java.io.File

private val roles = listOf(
    "inbox" to "Inbox", "flagged" to "Met ster", "sent" to "Verzonden", "drafts" to "Concepten",
    "archive" to "Archief", "spam" to "Spam", "trash" to "Prullenbak",
)

@Composable
fun MailScreen(ctx: Ctx) {
    val accounts by remember { ctx.store.accounts() }.collectAsState(initial = emptyList())
    val mail = accounts.filter { it.type == "email" }
    var accountId by rememberSaveable { mutableStateOf(0L) }
    var role by rememberSaveable { mutableStateOf("inbox") }
    var custom by rememberSaveable { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf<String?>(null) }

    val selected = mail.filter { accountId == 0L || it.id == accountId }
    val single = mail.firstOrNull { it.id == accountId }
    val folders = if (custom.isNotEmpty() && single != null) listOf(custom) else selected.mapNotNull { it.folderFor(role) }.distinct()
    val ids = selected.map { it.id }
    val messages by remember(ids, folders, role) {
        if (role == "flagged" && custom.isEmpty()) ctx.store.starredMail(ids) else ctx.store.mail(ids, folders)
    }.collectAsState(initial = emptyList())
    // With several accounts, a folder name of one account must not pull in another account's folder.
    val shown = if (role == "flagged" || custom.isNotEmpty()) messages else messages.filter { m ->
        selected.firstOrNull { it.id == m.accountId }?.folderFor(role) == m.folder
    }

    fun refresh() {
        if (syncing || selected.isEmpty()) return
        syncing = true
        ctx.run {
            try {
                for (a in selected) {
                    val wanted = if (custom.isNotEmpty()) listOf(custom) else listOfNotNull(a.folderFor(if (role == "flagged") "inbox" else role))
                    ctx.mail.sync(a.id, wanted)?.let { ctx.toast("${a.label}: $it") }
                }
            } finally {
                syncing = false
            }
        }
    }
    LaunchedEffect(accountId, role, custom, mail.size) { refresh() }

    Page(
        custom.ifEmpty { if (accountId == 0L && role == "inbox") "Alle inboxen" else roles.first { it.first == role }.second },
        actions = {
            IconButton(onClick = ::refresh) { Icon(Icons.Rounded.Refresh, "Vernieuwen") }
            IconButton(onClick = { ctx.nav.go(Screen.Drafts) }) { Icon(Icons.Rounded.Drafts, "Concepten en gepland") }
            if (single != null) {
                IconButton(onClick = { folderMenu = true }) { Icon(Icons.Rounded.MoreVert, "Mappen en labels") }
                DropdownMenu(folderMenu, { folderMenu = false }) {
                    single.folderList().filter { it.role != "inbox" }.forEach { f ->
                        DropdownMenuItem({ Text(f.name) }, onClick = { custom = f.name; folderMenu = false })
                    }
                    DropdownMenuItem({ Text("+ Nieuwe map of label") }, onClick = { newFolder = ""; folderMenu = false })
                    DropdownMenuItem({ Text("Accountinstellingen") }, onClick = { folderMenu = false; ctx.nav.go(Screen.EditAccount(single.id)) })
                }
            }
        },
        fab = { if (mail.isNotEmpty()) FloatingActionButton(onClick = { ctx.nav.go(Screen.Compose(accountId = accountId)) }) { Icon(Icons.Rounded.Edit, "Nieuwe e-mail") } },
    ) { modifier ->
        Column(modifier) {
            if (mail.isEmpty()) {
                EmptyState(Icons.Rounded.Mail, "Nog geen mailaccount", "Voeg Gmail, Yahoo, iCloud, Outlook of een andere IMAP-provider toe.") {
                    Button(onClick = { ctx.nav.go(Screen.AddAccount) }) { Text("Account toevoegen") }
                }
                return@Column
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(accountId == 0L, { accountId = 0; custom = "" }, { Text("Alle accounts") }, shape = CircleShape)
                mail.forEach { a ->
                    FilterChip(accountId == a.id, { accountId = a.id; custom = "" }, { Text(a.label) }, leadingIcon = { Avatar(a.label, 20) }, shape = CircleShape)
                }
                FilterChip(false, { ctx.nav.go(Screen.AddAccount) }, { Text("+ Account") }, shape = CircleShape)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                roles.forEach { (id, label) -> FilterChip(custom.isEmpty() && role == id, { role = id; custom = "" }, { Text(label) }) }
            }
            if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            selected.firstOrNull { it.error.isNotEmpty() }?.let {
                Text("${it.label}: ${it.error}", color = MaterialTheme.colorScheme.error, maxLines = 2, modifier = Modifier.padding(horizontal = 16.dp))
            }
            if (shown.isEmpty() && !syncing) {
                EmptyState(Icons.Rounded.Mail, "Geen berichten", "Deze map is leeg of nog niet gesynchroniseerd.")
            } else {
                LazyColumn {
                    items(shown, key = { it.id }) { m -> MailRow(m, mail.firstOrNull { it.id == m.accountId }.takeIf { accountId == 0L }) { ctx.nav.go(Screen.MailReader(m.id)) } }
                }
            }
        }
    }

    newFolder?.let { name ->
        AlertDialog(
            onDismissRequest = { newFolder = null },
            title = { Text("Nieuwe map of label") },
            text = { OutlinedTextField(name, { newFolder = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && single != null, onClick = {
                    val id = single!!.id
                    newFolder = null
                    ctx.run("Map gemaakt") { ctx.mail.createFolder(id, name.trim()) }
                }) { Text("Maken") }
            },
        )
    }
}

@Composable
private fun MailRow(m: Message, account: Account?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().tap(onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Avatar(m.sender.takeIf { !m.outgoing } ?: m.recipients, 44)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val weight = if (m.read) FontWeight.Normal else FontWeight.Bold
            Row {
                Text(if (m.outgoing) "Aan ${m.recipients}" else m.sender, Modifier.weight(1f), fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (m.starred) Icon(Icons.Rounded.Star, "Met ster", tint = MaterialTheme.colorScheme.primary)
                Text(shortTime(m.time), style = MaterialTheme.typography.labelSmall)
            }
            Text(m.subject.ifEmpty { "(geen onderwerp)" }, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.body.replace('\n', ' ').take(120), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (account != null) Text(account.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        if (m.attachments.isNotEmpty()) Icon(Icons.Rounded.AttachFile, "Bijlage")
    }
}

@Composable
fun MailReaderScreen(ctx: Ctx, messageId: Long) {
    val message by remember(messageId) { ctx.store.message(messageId) }.collectAsState(initial = null)
    val accounts by remember { ctx.store.accounts() }.collectAsState(initial = emptyList())
    var menu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(-1) }
    var showImages by remember { mutableStateOf(false) }
    var plain by rememberSaveable { mutableStateOf(false) }
    val m = message ?: return
    val account = accounts.firstOrNull { it.id == m.accountId } ?: return

    LaunchedEffect(m.id) {
        ctx.mail.markRead(m)
        ctx.store.clearUnread(m.conversationId)
    }

    fun move(folder: String?, label: String) {
        if (folder == null) return ctx.toast("Deze provider heeft geen map voor $label")
        ctx.run {
            ctx.mail.move(m, folder)
            ctx.nav.back()
        }
    }
    val quoted = "\n\nOp ${fullTime(m.time)} schreef ${m.sender}:\n" + m.body.lines().joinToString("\n") { "> $it" }
    val replyTo = if (m.outgoing) m.recipients else m.senderAddress
    val subject = m.subject.replace(Regex("^(?i)(re|fwd?|antw):\\s*"), "")

    Page(
        "E-mail", back = ctx.nav::back,
        actions = {
            AiButton(ctx, listOf(Task.SUMMARIZE, Task.ACTIONS, Task.TRANSLATE, Task.SPAM), { "Van: ${m.sender}\nOnderwerp: ${m.subject}\n\n${m.body}" })
            IconButton(onClick = { ctx.run { ctx.mail.star(m) } }) { Icon(if (m.starred) Icons.Rounded.Star else Icons.Rounded.StarBorder, "Ster") }
            IconButton(onClick = { move(account.folderFor("archive"), "Archief") }) { Icon(Icons.Rounded.Archive, "Archiveren") }
            IconButton(onClick = { move(account.folderFor("trash"), "Prullenbak") }) { Icon(Icons.Rounded.Delete, "Verwijderen") }
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Meer") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Als ongelezen markeren") }, onClick = { menu = false; ctx.run { ctx.mail.markRead(m, false); ctx.nav.back() } })
                if (m.html.isNotEmpty()) DropdownMenuItem({ Text(if (plain) "Opgemaakt tonen" else "Als platte tekst") }, onClick = { menu = false; plain = !plain })
                account.folderList().filter { it.name != m.folder }.forEach { f ->
                    DropdownMenuItem({ Text("Verplaats naar ${f.name}") }, onClick = { menu = false; move(f.name, f.name) })
                }
            }
        },
    ) { modifier ->
        Column(modifier) {
            Column(Modifier.padding(16.dp)) {
                Text(m.subject.ifEmpty { "(geen onderwerp)" }, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text("${m.sender} <${m.senderAddress}>", style = MaterialTheme.typography.titleSmall)
                Text("Aan: ${m.recipients}" + if (m.cc.isNotEmpty()) "\nCc: ${m.cc}" else "", style = MaterialTheme.typography.bodySmall)
                Text(fullTime(m.time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = { ctx.nav.go(Screen.Compose(accountId = account.id, to = replyTo, subject = "Re: $subject", body = quoted, inReplyTo = m.status)) }) {
                        Icon(Icons.AutoMirrored.Rounded.Reply, null); Text(" Antwoorden")
                    }
                    TextButton(onClick = {
                        val others = (m.recipients.split(',') + m.cc.split(',')).map { it.trim() }
                            .filter { it.isNotEmpty() && !it.equals(account.address, true) && !it.equals(replyTo, true) }
                        ctx.nav.go(Screen.Compose(accountId = account.id, to = replyTo, cc = others.joinToString(", "), subject = "Re: $subject", body = quoted, inReplyTo = m.status))
                    }) { Icon(Icons.AutoMirrored.Rounded.ReplyAll, null); Text(" Allen") }
                    TextButton(onClick = { ctx.nav.go(Screen.Compose(accountId = account.id, subject = "Fwd: $subject", body = quoted)) }) {
                        Icon(Icons.AutoMirrored.Rounded.Forward, null); Text(" Doorsturen")
                    }
                }
                m.attachments.lines().filter { it.isNotBlank() }.forEach { line ->
                    val parts = line.split('|', limit = 4)
                    val index = parts[0].toInt()
                    SettingRow(
                        parts[3], "${(parts[1].toIntOrNull() ?: 0).coerceAtLeast(0) / 1024} kB · tik om te openen", Icons.Rounded.AttachFile,
                        onClick = {
                            busy = index
                            ctx.run {
                                try {
                                    openFile(ctx, ctx.mail.download(m, index, parts[3]), parts[2])
                                } finally {
                                    busy = -1
                                }
                            }
                        },
                    ) { if (busy == index) CircularProgressIndicator() }
                }
                if (m.html.isNotEmpty() && !plain && ctx.settings.blockRemoteContent && !showImages) {
                    TextButton(onClick = { showImages = true }) { Text("Externe afbeeldingen zijn geblokkeerd · toch laden") }
                }
            }
            if (m.html.isNotEmpty() && !plain) {
                HtmlView(ctx, m.html, loadRemote = showImages || !ctx.settings.blockRemoteContent, Modifier.weight(1f).fillMaxWidth())
            } else {
                SelectionContainer(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) { Text(m.body) }
            }
        }
    }
}

private fun openFile(ctx: Ctx, file: File, mime: String) {
    val uri = FileProvider.getUriForFile(ctx.activity, "${ctx.activity.packageName}.files", file)
    ctx.open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

/** Scripts are disabled and, unless allowed, nothing is fetched from the network, which defeats tracking pixels. */
@Composable
private fun HtmlView(ctx: Ctx, html: String, loadRemote: Boolean, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
            }
        },
        update = { web ->
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.url.scheme in listOf("http", "https", "mailto")) ctx.open(Intent(Intent.ACTION_VIEW, request.url))
                    return true
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    if (!loadRemote && request.url.scheme != "data") WebResourceResponse("text/plain", "utf-8", "".byteInputStream()) else null
            }
            web.settings.blockNetworkLoads = !loadRemote
            val key = "$loadRemote:${html.hashCode()}"
            if (web.tag != key) {
                web.tag = key
                web.loadDataWithBaseURL(null, "<meta name='viewport' content='width=device-width'>$html", "text/html", "utf-8", null)
            }
        },
    )
}
