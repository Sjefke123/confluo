package nl.confluo.app.ui

import nl.confluo.app.BuildConfig
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.confluo.core.Blocked
import nl.confluo.core.Category
import nl.confluo.core.Classifier
import nl.confluo.core.Conversation
import nl.confluo.core.Source
import nl.confluo.design.Avatar
import nl.confluo.design.EmptyState
import nl.confluo.design.LocalLook
import nl.confluo.design.SettingRow
import nl.confluo.design.Skeleton
import nl.confluo.design.Tag

enum class Filter(val label: String, val match: (Conversation) -> Boolean) {
    ALL("Alles", { true }),
    UNREAD("Ongelezen", { it.unread > 0 }),
    IMPORTANT("Belangrijk", { it.important }),
    FAVORITE("Favorieten", { it.favorite }),
    PRIVATE("Privé", { it.category == Category.PRIVATE }),
    WORK("Werk", { it.category == Category.WORK }),
    FAMILY("Familie", { it.category == Category.FAMILY }),
    FRIENDS("Vrienden", { it.category == Category.FRIENDS }),
    GROUPS("Groepen", { it.isGroup }),
    EMAIL("E-mail", { it.source == Source.EMAIL }),
    SMS("SMS", { it.source == Source.SMS }),
    WHATSAPP("WhatsApp", { it.source == Source.WHATSAPP }),
    DISCORD("Discord", { it.source == Source.DISCORD }),
    TELEGRAM("Telegram", { it.source == Source.TELEGRAM }),
    INSTAGRAM("Instagram", { it.source == Source.INSTAGRAM }),
    MESSENGER("Messenger", { it.source == Source.MESSENGER }),
}

private enum class Box(val label: String) { INBOX("Inbox"), ARCHIVE("Archief"), SPAM("Spam"), TRASH("Prullenbak"), HIDDEN("Verborgen") }

private fun Box.holds(c: Conversation) = when (this) {
    Box.INBOX -> c.deletedAt == 0L && !c.hidden && !c.spam && !c.archived
    Box.ARCHIVE -> c.deletedAt == 0L && !c.hidden && !c.spam && c.archived
    Box.SPAM -> c.deletedAt == 0L && !c.hidden && c.spam
    Box.TRASH -> c.deletedAt != 0L && !c.hidden
    Box.HIDDEN -> c.hidden
}

@Composable
fun InboxScreen(ctx: Ctx) {
    val all by remember { ctx.store.conversations() }.collectAsState(initial = null as List<Conversation>?)
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var box by rememberSaveable { mutableStateOf(Box.INBOX) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var found by remember { mutableStateOf(emptySet<Long>()) }
    var selected by remember { mutableStateOf<Conversation?>(null) }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(query, all) { found = if (query.isBlank()) emptySet() else ctx.store.search(query.trim()).toSet() }

    val visible = all?.filter { c ->
        box.holds(c) && filter.match(c) && (query.isBlank() || c.id in found || c.title.contains(query, true) || c.address.contains(query, true))
    }

    Page(
        if (box == Box.INBOX) "Confluo" else box.label,
        actions = {
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Rounded.Search, "Zoeken") }
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.FolderOpen, "Mappen") }
            DropdownMenu(menu, { menu = false }) {
                Box.entries.forEach { target ->
                    DropdownMenuItem(
                        text = { Text(target.label) },
                        onClick = {
                            menu = false
                            if (target == Box.HIDDEN && ctx.activity.canAuthenticate()) ctx.activity.authenticate("Verborgen gesprekken") { box = target }
                            else box = target
                        },
                    )
                }
            }
        },
        fab = { FloatingActionButton(onClick = { ctx.nav.go(if (BuildConfig.FULL) Screen.NewSms() else Screen.Compose()) }) { Icon(Icons.Rounded.Edit, "Nieuw bericht") } },
    ) { modifier ->
        Column(modifier) {
            UpdateBanner(ctx)
            if (searching) {
                TextField(
                    query, { query = it }, placeholder = { Text("Zoek in alle berichten") }, singleLine = true, shape = CircleShape,
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Apps without any chat would only make the row longer.
                Filter.entries.filter { it < Filter.EMAIL || it == filter || all.orEmpty().any(it.match) }.forEach { f -> FilterChip(filter == f, { filter = f }, { Text(f.label) }, shape = CircleShape) }
            }
            when {
                visible == null -> Skeleton()
                visible.isEmpty() -> EmptyState(
                    Icons.Rounded.Forum, "Niets te zien",
                    if (all.isNullOrEmpty()) if (BuildConfig.FULL) "Koppel je sms, e-mail of chatapps om hier je berichten te zien." else "Log in bij Apps of koppel een mailaccount. Nieuwe berichten komen dan hier." else "Geen gesprekken in deze weergave.",
                    Modifier.verticalScroll(rememberScrollState()),
                ) { if (all.isNullOrEmpty()) Button(onClick = { ctx.nav.go(Screen.Connections) }) { Text("Koppelingen beheren") } }
                else -> LazyColumn {
                    items(visible, key = { it.id }) { c ->
                        ConversationRow(c, onClick = { ctx.nav.go(Screen.Chat(c.id)) }, onLong = { ctx.buzz(); selected = c })
                    }
                }
            }
        }
    }
    selected?.let { ConversationSheet(ctx, it) { selected = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(c: Conversation, onClick: () -> Unit, onLong: () -> Unit) {
    val compact = LocalLook.current.compact
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(c.title, if (compact) 40 else 52, Color(c.source.color))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (c.unread > 0) FontWeight.Bold else FontWeight.Medium,
                )
                listOf(c.pinned to Icons.Rounded.PushPin, c.favorite to Icons.Rounded.Star, c.important to Icons.Rounded.PriorityHigh, c.muted to Icons.Rounded.NotificationsOff)
                    .filter { it.first }.forEach { Icon(it.second, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.width(6.dp))
                Text(shortTime(c.time), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                c.preview, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (c.unread > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!compact) {
                Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Tag(c.source.label, Color(c.source.color))
                    if (c.category != Category.NONE) Tag(c.category.label, MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (c.unread > 0) {
            Spacer(Modifier.width(8.dp))
            Text(
                "${c.unread.coerceAtMost(99)}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.background(MaterialTheme.colorScheme.primary, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationSheet(ctx: Ctx, c: Conversation, close: () -> Unit) {
    fun apply(change: Conversation) {
        ctx.run { ctx.store.update(change) }
        close()
    }
    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(c.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            SettingRow(if (c.pinned) "Losmaken" else "Vastzetten", onClick = { apply(c.copy(pinned = !c.pinned)) })
            SettingRow(if (c.favorite) "Uit favorieten" else "Favoriet", onClick = { apply(c.copy(favorite = !c.favorite)) })
            SettingRow(if (c.important) "Niet meer belangrijk" else "Belangrijk (prioriteitsmeldingen)", onClick = { apply(c.copy(important = !c.important)) })
            SettingRow(if (c.muted) "Meldingen aan" else "Meldingen dempen", onClick = { apply(c.copy(muted = !c.muted)) })
            SettingRow(if (c.archived) "Uit archief" else "Archiveren", onClick = { apply(c.copy(archived = !c.archived)) })
            SettingRow(if (c.hidden) "Niet meer verbergen" else "Verbergen", onClick = { apply(c.copy(hidden = !c.hidden)) })
            SettingRow(if (c.spam) "Geen spam" else "Spam en afzender blokkeren", onClick = {
                val address = Classifier.blockKey(c.source, c.address, c.title)
                ctx.run { if (c.spam) ctx.store.unblock(Blocked(address)) else ctx.store.block(Blocked(address)) }
                apply(c.copy(spam = !c.spam))
            })
            SettingRow(
                if (c.deletedAt == 0L) "Naar prullenbak" else "Terugzetten",
                onClick = { apply(c.copy(deletedAt = if (c.deletedAt == 0L) System.currentTimeMillis() else 0)) },
            )
            // SMS stays in Android's own database and would simply be imported again.
            if (c.deletedAt != 0L && c.source != Source.SMS) {
                SettingRow("Definitief uit Confluo verwijderen", "Het bericht blijft bij de dienst zelf bestaan", onClick = {
                    ctx.run { ctx.store.removeMessages(c.id); ctx.store.removeConversation(c.id) }
                    close()
                })
            }
            Text("Categorie", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp)) {
                Category.entries.forEach { cat ->
                    TextButton(onClick = { apply(c.copy(category = cat)) }) { Text(if (cat == c.category) "✓ ${cat.label}" else cat.label) }
                }
            }
        }
    }
}
