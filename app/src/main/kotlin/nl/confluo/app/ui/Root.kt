package nl.confluo.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nl.confluo.app.ConfluoApp
import nl.confluo.app.MailRepo
import nl.confluo.app.MainActivity
import nl.confluo.core.ConfluoDb
import nl.confluo.core.Prefs
import nl.confluo.core.Settings
import nl.confluo.core.Vault
import nl.confluo.design.ConfluoTheme
import nl.confluo.design.EmptyState
import nl.confluo.design.Look

sealed interface Screen {
    data object Inbox : Screen
    data object Mail : Screen
    data object WebApps : Screen
    data class Web(val service: WebService, val chat: String = "", val link: Boolean = false) : Screen
    data object Contacts : Screen
    data object SettingsHome : Screen
    data class Chat(val id: Long) : Screen
    data class MailReader(val messageId: Long) : Screen
    data class Compose(
        val draftId: Long = 0, val accountId: Long = 0, val to: String = "", val cc: String = "",
        val subject: String = "", val body: String = "", val inReplyTo: String = "", val bcc: String = "",
    ) : Screen
    data class NewSms(val to: String = "", val body: String = "") : Screen
    data object Drafts : Screen
    data object AddAccount : Screen
    data class EditAccount(val id: Long) : Screen
    data object Appearance : Screen
    data object Privacy : Screen
    data object Notifications : Screen
    data object Connections : Screen
    data object Discord : Screen
    data object Ai : Screen
    data object Backup : Screen
}

private val tabs = listOf(Screen.Inbox, Screen.WebApps, Screen.Mail, Screen.Contacts, Screen.SettingsHome)

/** Everything a screen needs. */
class Ctx(
    val activity: MainActivity,
    val nav: Nav,
    val settings: Settings,
    val snackbar: SnackbarHostState,
    val scope: CoroutineScope,
    private val haptic: () -> Unit,
) {
    val store = ConfluoDb.get(activity).store()
    val prefs = Prefs.get(activity)
    val vault = Vault(activity)
    val mail = MailRepo(activity)
    val appScope = (activity.application as ConfluoApp).scope

    fun toast(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    /** Runs a suspending action and shows its error instead of crashing. */
    fun run(success: String? = null, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
                if (success != null) snackbar.showSnackbar(success)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                snackbar.showSnackbar(e.message ?: "Er ging iets mis")
            }
        }
    }

    fun buzz() {
        if (settings.haptics) haptic()
    }
}

class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Inbox)
    val current get() = stack.last()
    fun go(screen: Screen) {
        if (screen != current) stack.add(screen)
    }
    fun replace(screen: Screen) {
        stack[stack.lastIndex] = screen
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    fun tab(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }
}

private val nav = Nav()

@Composable
fun ConfluoRoot(activity: MainActivity) {
    val settings by Prefs.get(activity).flow.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val ctx = Ctx(activity, nav, settings, snackbar, scope) { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }

    ConfluoTheme(settings.theme, settings.accent, settings.fontScale, Look(settings.compact, settings.bubbles, settings.animations)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when {
                activity.locked -> Box(contentAlignment = Alignment.Center) {
                    EmptyState(Icons.Rounded.Lock, "Confluo is vergrendeld", "Bevestig dat jij het bent.") {
                        Button(onClick = activity::unlock) { Text("Ontgrendelen") }
                    }
                }
                !settings.onboarded -> Onboarding(ctx)
                else -> Content(ctx)
            }
        }
    }
}

@Composable
private fun Content(ctx: Ctx) {
    LaunchedEffect(ctx.activity.pending) {
        ctx.activity.pending?.let {
            nav.go(it)
            ctx.activity.pending = null
        }
    }
    LaunchedEffect(Unit) {
        // After the first screen is drawn, so starting Confluo stays quick.
        kotlinx.coroutines.delay(1_000)
        ctx.activity.webApps.resume()
        if (ctx.settings.updateCheck) ctx.appScope.launch { nl.confluo.app.Updater.checkDaily(ctx.activity.applicationContext) }
    }
    OAuthHandler(ctx)
    BackHandler(nav.stack.size > 1 || nav.current != Screen.Inbox) {
        if (nav.stack.size > 1) nav.back() else nav.tab(Screen.Inbox)
    }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    val isTab = nav.current in tabs
    val items = listOf(
        Triple(Screen.Inbox, Icons.Rounded.Forum, "Inbox"), Triple(Screen.WebApps, Icons.Rounded.Apps, "Apps"),
        Triple(Screen.Mail, Icons.Rounded.Mail, "Mail"),
        Triple(Screen.Contacts, Icons.Rounded.Contacts, "Contacten"), Triple(Screen.SettingsHome, Icons.Rounded.Settings, "Instellingen"),
    )
    Scaffold(
        modifier = Modifier.imePadding(),
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(ctx.snackbar) },
        bottomBar = {
            if (isTab && !wide) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    items.forEach { (screen, icon, label) ->
                        NavigationBarItem(nav.current == screen, { ctx.buzz(); nav.tab(screen) }, { TabIcon(ctx, screen, icon) }, label = { Text(label, maxLines = 1) })
                    }
                }
            }
        },
    ) { padding ->
        androidx.compose.foundation.layout.Row(Modifier.padding(padding).fillMaxSize()) {
            if (isTab && wide) {
                NavigationRail {
                    items.forEach { (screen, icon, label) -> NavigationRailItem(nav.current == screen, { nav.tab(screen) }, { TabIcon(ctx, screen, icon) }, label = { Text(label) }) }
                }
            }
            AnimatedContent(
                targetState = nav.current,
                transitionSpec = {
                    val ms = if (ctx.settings.animations) 220 else 0
                    (fadeIn(tween(ms)) + slideInHorizontally(tween(ms)) { it / 12 }) togetherWith fadeOut(tween(ms / 2))
                },
                label = "screen",
            ) { screen -> Route(ctx, screen) }
        }
    }
}

@Composable
private fun TabIcon(ctx: Ctx, screen: Screen, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val unread = if (screen == Screen.WebApps) ctx.activity.webApps.unread else 0
    androidx.compose.material3.BadgedBox({ if (unread > 0) androidx.compose.material3.Badge { Text(if (unread > 99) "99+" else "$unread") } }) { Icon(icon, null) }
}

@Composable
private fun Route(ctx: Ctx, screen: Screen) {
    when (screen) {
        Screen.Inbox -> InboxScreen(ctx)
        Screen.WebApps -> WebAppsScreen(ctx)
        is Screen.Web -> WebAppScreen(ctx, screen.service, screen.chat, screen.link)
        Screen.Mail -> MailScreen(ctx)
        Screen.Contacts -> ContactsScreen(ctx)
        Screen.SettingsHome -> SettingsScreen(ctx)
        is Screen.Chat -> ChatScreen(ctx, screen.id)
        is Screen.MailReader -> MailReaderScreen(ctx, screen.messageId)
        is Screen.Compose -> ComposeScreen(ctx, screen)
        is Screen.NewSms -> NewSmsScreen(ctx, screen)
        Screen.Drafts -> DraftsScreen(ctx)
        Screen.AddAccount -> AddAccountScreen(ctx)
        is Screen.EditAccount -> EditAccountScreen(ctx, screen.id)
        Screen.Appearance -> AppearanceScreen(ctx)
        Screen.Privacy -> PrivacyScreen(ctx)
        Screen.Notifications -> NotificationsScreen(ctx)
        Screen.Connections -> ConnectionsScreen(ctx)
        Screen.Discord -> DiscordScreen(ctx)
        Screen.Ai -> AiScreen(ctx)
        Screen.Backup -> BackupScreen(ctx)
    }
}

/** Page skeleton with a top bar. A null [back] marks a top level tab. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    back: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    fab: @Composable () -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) {
    val tabInsets = back == null
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { if (back != null) IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Terug") } },
                actions = actions,
            )
        },
        floatingActionButton = fab,
        contentWindowInsets = if (tabInsets) WindowInsets(0.dp) else androidx.compose.material3.ScaffoldDefaults.contentWindowInsets,
    ) { padding -> content(Modifier.padding(padding).fillMaxSize()) }
}

@Composable
fun rememberContext() = LocalContext.current
