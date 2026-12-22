package nl.confluo.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Call
import android.net.Uri
import android.content.Intent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.confluo.app.LocalAi
import nl.confluo.ai.Assistant
import nl.confluo.ai.Task
import nl.confluo.bridge.Bridge
import nl.confluo.core.Message
import nl.confluo.core.Notifier
import nl.confluo.core.Source
import nl.confluo.design.LocalLook
import nl.confluo.sms.Sms

/**
 * Optional AI menu. Content is only sent after the user picks an action and confirms,
 * and the answer is shown; [onUse] merely puts it in a text field.
 */
@Composable
fun AiButton(ctx: Ctx, tasks: List<Task>, content: () -> String, onUse: ((String) -> Unit)? = null) {
    if (!ctx.settings.aiEnabled) return
    val local = LocalAi.models.firstOrNull { it.id == ctx.settings.localModel }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Task?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Task, String>?>(null) }
    if (busy) CircularProgressIndicator(Modifier.padding(8.dp))
    else IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.AutoAwesome, "AI-assistent") }
    DropdownMenu(menu, { menu = false }) {
        tasks.forEach { task -> DropdownMenuItem({ Text(task.label) }, onClick = { menu = false; confirm = task }) }
    }
    confirm?.let { task ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(task.label) },
            text = {
                Text(
                    if (local == null) "Deze tekst wordt naar de Claude API van Anthropic gestuurd, op kosten van jouw API-sleutel."
                    else "${local.label} verwerkt dit op je telefoon; er wordt niets verstuurd. Dit kan even duren. Lange teksten worden ingekort.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    busy = true
                    ctx.run {
                        try {
                            val text = content().also { require(it.isNotBlank()) { "Er is nog geen tekst" } }
                            result = task to if (local != null) LocalAi(ctx.activity).run(local, task, text) else {
                                val key = ctx.vault.get("ai.key") ?: error("Kies een lokaal model of voeg een API-sleutel toe bij Instellingen › AI")
                                withContext(Dispatchers.IO) { Assistant.run(key, ctx.settings.aiModel, task, text) }
                            }
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (local == null) "Versturen" else "Starten") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Annuleren") } },
        )
    }
    result?.let { (task, text) ->
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text(task.label) },
            text = { SelectionContainer { Text(text, Modifier.verticalScroll(rememberScrollState())) } },
            confirmButton = {
                if (onUse != null && (task == Task.REPLY || task == Task.IMPROVE || task == Task.TRANSLATE)) {
                    TextButton(onClick = { onUse(text); result = null }) { Text("Overnemen") }
                }
            },
            dismissButton = { TextButton(onClick = { result = null }) { Text("Sluiten") } },
        )
    }
}

fun transcript(messages: List<Message>) = messages.takeLast(100).joinToString("\n\n") {
    "${if (it.outgoing) "Ik" else it.sender}: ${if (it.subject.isNotEmpty()) it.subject + "\n" else ""}${it.body}"
}

@Composable
fun ChatScreen(ctx: Ctx, id: Long) {
    val conversation by remember(id) { ctx.store.conversation(id) }.collectAsState(initial = null)
    val messages by remember(id) { ctx.store.messages(id) }.collectAsState(initial = emptyList())
    var draft by rememberSaveable(id) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val c = conversation ?: return

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) list.scrollToItem(messages.lastIndex)
        if (c.unread > 0) {
            ctx.store.clearUnread(id)
            Notifier(ctx.activity).cancel(id)
            if (c.source == Source.EMAIL) messages.filter { !it.read }.forEach { ctx.mail.markRead(it) }
            else ctx.store.markRead(id)
        }
    }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty()) return
        sending = true
        ctx.run {
            try {
                if (c.source == Source.SMS) Sms(ctx.activity).send(c.address, text) else Bridge.reply(ctx.activity, id, text)
                draft = ""
                ctx.buzz()
            } finally {
                sending = false
            }
        }
    }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) send() else ctx.toast("Zonder toestemming kan Confluo niet versturen") }
    // Messages that came in through the Apps tab are answered there.
    val web = if (c.address == WEB_ADDRESS) WebService.entries.firstOrNull { it.source == c.source } else null
    val canReply = c.source == Source.SMS && c.address.isNotEmpty() || c.source.bridged && Bridge.canReply(id)

    Page(
        c.title, back = ctx.nav::back,
        actions = {
            AiButton(ctx, listOf(Task.SUMMARIZE, Task.ACTIONS, Task.REPLY, Task.TRANSLATE, Task.SPAM), { transcript(messages) }) { draft = it }
            if (c.source == Source.SMS && c.address.count { it.isDigit() } >= 3) {
                // Opens the phone app with the number filled in; calling needs no permission.
                IconButton(onClick = { ctx.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(c.address)}"))) }) {
                    Icon(Icons.Rounded.Call, "Bellen")
                }
            }
            if (c.source.bridged) {
                IconButton(onClick = { if (web != null) ctx.nav.go(Screen.Web(web, c.title)) else if (!Bridge.open(ctx.activity, id, c.source)) ctx.toast("${c.source.label} is niet geïnstalleerd") }) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open in ${c.source.label}")
                }
            }
        },
    ) { modifier ->
        Column(modifier) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
                items(messages, key = { it.id }) { m ->
                    Bubble(m, c.isGroup) { if (c.source == Source.EMAIL) ctx.nav.go(Screen.MailReader(m.id)) }
                }
            }
            when {
                web != null -> Button(
                    onClick = { ctx.nav.go(Screen.Web(web, c.title)) }, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                ) { Text("Antwoorden of bellen in ${web.label}") }
                c.source == Source.EMAIL -> TextButton(
                    onClick = {
                        val last = messages.lastOrNull() ?: return@TextButton
                        ctx.nav.go(Screen.Compose(accountId = c.accountId, to = c.address, subject = "Re: ${last.subject}", inReplyTo = last.status))
                    },
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
                ) { Text("Beantwoorden per e-mail") }
                canReply -> Row(Modifier.navigationBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Bericht via ${c.source.label}") }, maxLines = 5,
                        shape = RoundedCornerShape(26.dp),
                    )
                    FilledIconButton(
                        onClick = { if (c.source == Source.SMS && !Sms(ctx.activity).granted(Manifest.permission.SEND_SMS)) askSms.launch(Manifest.permission.SEND_SMS) else send() },
                        enabled = !sending && draft.isNotBlank(), modifier = Modifier.padding(start = 8.dp),
                    ) { Icon(Icons.AutoMirrored.Rounded.Send, "Versturen") }
                }
                else -> Text(
                    "Antwoorden kan hier na een nieuwe melding van ${c.source.label}. Open anders de app zelf (knop rechtsboven).",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.navigationBarsPadding().padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun Bubble(m: Message, group: Boolean, onClick: () -> Unit) {
    val style = LocalLook.current.bubbles
    val big = if (style == "square") 6.dp else 20.dp
    val tail = if (style == "tail") 4.dp else big
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp), horizontalAlignment = if (m.outgoing) Alignment.End else Alignment.Start) {
        Column(
            Modifier.widthIn(max = 320.dp)
                .background(
                    if (m.outgoing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    RoundedCornerShape(big, big, if (m.outgoing) tail else big, if (m.outgoing) big else tail),
                )
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (group && !m.outgoing) Text(m.sender, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (m.subject.isNotEmpty()) {
                Text(m.subject, style = MaterialTheme.typography.titleSmall)
                Text(m.body.take(400))
                TextButton(onClick = onClick) { Text("Volledige e-mail") }
            } else {
                SelectionContainer { Text(m.body) }
            }
        }
        Text(shortTime(m.time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
    }
}
