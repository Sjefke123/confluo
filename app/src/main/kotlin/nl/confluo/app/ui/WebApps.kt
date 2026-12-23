package nl.confluo.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Message as OsMessage
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.confluo.app.BuildConfig
import nl.confluo.app.CallService
import nl.confluo.app.ConfluoApp
import nl.confluo.app.MainActivity
import nl.confluo.app.R
import nl.confluo.bridge.Bridge
import nl.confluo.core.ConfluoDb
import nl.confluo.core.Inbox
import nl.confluo.core.Message
import nl.confluo.core.Prefs
import nl.confluo.design.EmptyState
import nl.confluo.design.Section
import nl.confluo.design.SettingRow
import nl.confluo.design.tap
import org.json.JSONObject

/** Marks conversations in the inbox that came from the Apps tab. */
const val WEB_ADDRESS = "web"

/** The opened web apps. They stay loaded while Confluo is open, so switching does not sign out, reload or end a call. */
class WebApps(private val activity: MainActivity) {
    val sessions = mutableStateMapOf<WebService, WebSession>()
    val unread get() = sessions.values.sumOf { it.unread }
    private val saved = activity.getSharedPreferences("webapps", Context.MODE_PRIVATE)
    private val recent = HashMap<String, Long>()
    private val lock = Mutex()

    fun open(service: WebService) = sessions.getOrPut(service) {
        remember(service, true)
        WebSession(activity, service, saved.getBoolean("large.${service.name}", false))
    }

    /** Loads the apps that were in use last time, so new messages arrive without opening each app first. */
    fun resume() = WebService.entries.filter { it.inApp && it.name in used() }.forEach(::open)

    /** Closes the page; [forget] also stops it from being loaded at the next start. */
    fun close(service: WebService, forget: Boolean = false) {
        if (forget) remember(service, false)
        sessions.remove(service)?.destroy()
        captureChanged()
    }

    fun setLarge(service: WebService, large: Boolean) {
        saved.edit { putBoolean("large.${service.name}", large) }
        sessions[service]?.enlarge(large)
    }

    private fun used() = saved.getStringSet("used", null).orEmpty()

    private fun remember(service: WebService, use: Boolean) = saved.edit { putStringSet("used", if (use) used() + service.name else used() - service.name) }

    /** Puts a notification from a site in the inbox. */
    fun received(service: WebService, title: String, body: String) {
        val source = service.source ?: return
        // The full version already gets these messages from the phone's own notifications.
        if (BuildConfig.FULL && Bridge.hasAccess(activity) && source.name in Prefs.get(activity).current.bridged) return
        if (title.isBlank()) return
        val now = System.currentTimeMillis()
        val id = "${service.name}:$title:$body"
        // Sites sometimes show the same notification twice in a row.
        if (now - (recent[id] ?: 0) < 3_000) return
        recent.values.removeAll { now - it > 60_000 }
        recent[id] = now
        val app = activity.applicationContext
        (activity.application as ConfluoApp).scope.launch {
            lock.withLock {
                val name = title.take(200)
                Inbox(app).add(
                    source, 0, "web:$name", name, WEB_ADDRESS,
                    Message(conversationId = 0, externalId = "web:$now:${body.hashCode()}", sender = name, body = body.ifBlank { "Nieuw bericht" }.take(4_000), time = now),
                    isGroup = service == WebService.DISCORD && "(#" in name,
                )
            }
        }
    }

    /** Everything was read in the app itself, so it is no longer new in the inbox either. */
    fun allRead(service: WebService) {
        val source = service.source ?: return
        val store = ConfluoDb.get(activity).store()
        (activity.application as ConfluoApp).scope.launch { lock.withLock { store.markAllRead(source, WEB_ADDRESS) } }
    }

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = activity.runOnUiThread { sessions.values.filter { it.failed }.forEach { it.reload() } }
    }

    init {
        runCatching { activity.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network) }
    }

    fun dispose() {
        runCatching { activity.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network) }
        closeAll()
    }

    private var call: Pair<WebService, Boolean>? = null

    /** Keeps Android from pausing Confluo during a call and stops doing so right after it. */
    fun captureChanged() {
        val calling = sessions.values.firstOrNull { it.video } ?: sessions.values.firstOrNull { it.audio }
        val now = calling?.let { it.service to it.video }
        if (now == call) return
        call = now
        if (now == null) CallService.end(activity) else CallService.start(activity, now.first.name, now.second)
    }

    /** Chat apps that were not finished yet in "link everything". */
    var toLink by mutableStateOf(unlinked())
        private set

    private fun unlinked() = saved.getStringSet("linked", null).orEmpty().let { done -> WebService.entries.filter { it.source != null && it.name !in done } }

    fun linked(service: WebService) {
        saved.edit { putStringSet("linked", saved.getStringSet("linked", null).orEmpty() + service.name) }
        toLink = unlinked()
    }

    fun closeAll() = sessions.keys.toList().forEach(::close)

    fun signOutEverywhere() {
        closeAll()
        saved.edit { remove("used"); remove("linked") }
        toLink = unlinked()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }
}

/**
 * One website. Confluo does not read or change what is on the page. It uses only the unread number in the title and
 * the notifications that the site shows itself.
 */
class WebSession(private val activity: MainActivity, val service: WebService, large: Boolean) {
    /** Normal text size with sideways scrolling, instead of the whole computer page scaled down. */
    var large by mutableStateOf(large)
        private set

    var progress by mutableFloatStateOf(0f)
        private set
    var unread by mutableIntStateOf(0)
        private set
    var failed by mutableStateOf(false)
        private set
    /** More than the main page is showing: a call window or a full screen video. */
    var layers by mutableIntStateOf(0)
        private set
    var canGoBack by mutableStateOf(false)
        private set

    /** Pages that use the microphone (first) or camera (second) now. */
    private val capture = HashMap<WebView, Pair<Boolean, Boolean>>()
    val audio get() = capture.values.any { it.first }
    val video get() = capture.values.any { it.second }

    private fun setCapture(web: WebView, audio: Boolean, video: Boolean) {
        if (audio || video) capture[web] = audio to video else capture.remove(web)
        container.keepScreenOn = capture.isNotEmpty()
        activity.webApps.captureChanged()
    }

    var onFiles: ((ValueCallback<Array<Uri>>, String) -> Unit)? = null
    var onAsk: ((PermissionRequest, List<String>) -> Unit)? = null
    var onMessage: ((String) -> Unit)? = null

    private val files = WebFiles(activity.applicationContext) { text -> activity.runOnUiThread { onMessage?.invoke(text) } }
    val container = FrameLayout(activity)
    private val popups = ArrayDeque<WebView>()
    private var fullscreen: Pair<View, WebChromeClient.CustomViewCallback>? = null
    private val main = create().also {
        it.loadUrl(service.url)
    }

    @SuppressLint("RequiresFeature")
    private fun listen(web: WebView) {
        if (service.source == null) return
        runCatching {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
            WebViewCompat.addWebMessageListener(web, "confluo", service.origins) { _, message, origin, isMainFrame, _ ->
                if (!isMainFrame || !service.owns(origin.toString())) return@addWebMessageListener
                val json = runCatching { JSONObject(message.data.orEmpty()) }.getOrNull() ?: return@addWebMessageListener
                if (json.optString("type") == "capture") setCapture(web, json.optBoolean("audio"), json.optBoolean("video"))
                else if (json.optString("type") == "file") files.part(json)
                else activity.webApps.received(service, json.optString("title"), json.optString("body"))
            }
            val script = activity.resources.openRawResource(R.raw.web_notifications).bufferedReader().use { it.readText() }
            WebViewCompat.addDocumentStartJavaScript(web, script, service.origins)
        }
    }

    /** Goes to the chat of an earlier notification, if the site still knows it. */
    fun openChat(title: String) = main.evaluateJavascript("window.confluoOpen && confluoOpen(${JSONObject.quote(title)})", null)

    fun enlarge(value: Boolean) {
        large = value
        main.settings.useWideViewPort = !value
        reload()
    }

    // Without a fixed size the page gets height 0, and sites that fill the screen stay white.
    private fun show(view: View) = container.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

    @SuppressLint("SetJavaScriptEnabled")
    private fun create() = WebView(activity).also { web ->
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(true)
            useWideViewPort = !large
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            if (service.desktop) userAgentString = desktopUserAgent(userAgentString.orEmpty())
        }
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        web.setDownloadListener { url, agent, disposition, type, _ -> download(web, url, agent, disposition, type) }
        listen(web)
        show(web)
    }

    fun reload() {
        failed = false
        if (main.url == null) main.loadUrl(service.url) else main.reload()
    }

    /** Closes the top layer or goes back a page. */
    fun back() {
        when {
            fullscreen != null -> hideFullscreen()
            popups.isNotEmpty() -> closePopup(popups.last())
            main.canGoBack() -> main.goBack()
        }
    }

    fun destroy() {
        hideFullscreen()
        popups.toList().forEach(::closePopup)
        container.removeAllViews()
        files.close()
        CookieManager.getInstance().flush()
        main.destroy()
    }

    private fun closePopup(web: WebView) {
        if (!popups.remove(web)) return
        container.removeView(web)
        setCapture(web, audio = false, video = false)
        web.destroy()
        layers--
    }

    private fun hideFullscreen() {
        val (view, callback) = fullscreen ?: return
        fullscreen = null
        container.removeView(view)
        callback.onCustomViewHidden()
        layers--
    }

    private fun outside(uri: Uri) {
        if (uri.scheme !in listOf("https", "http", "mailto", "tel")) return
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, uri)) }.onFailure { onMessage?.invoke("Geen app gevonden voor deze link") }
    }

    private fun download(web: WebView, url: String, agent: String?, disposition: String?, type: String?) {
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            onMessage?.invoke("Bezig met opslaan…")
            web.evaluateJavascript("window.confluoSave && confluoSave(${JSONObject.quote(url)}, ${files.ask()})", null)
            return
        }
        if (!url.startsWith("https://")) {
            onMessage?.invoke("Dit bestand kan niet veilig worden gedownload")
            return
        }
        runCatching {
            val name = URLUtil.guessFileName(url, disposition, type)
            val request = DownloadManager.Request(Uri.parse(url)).setMimeType(type).setTitle(name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .addRequestHeader("User-Agent", agent.orEmpty())
            CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
            if (android.os.Build.VERSION.SDK_INT >= 29) request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            else request.setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_DOWNLOADS, name)
            activity.getSystemService(DownloadManager::class.java).enqueue(request)
        }.fold({ onMessage?.invoke("Downloaden gestart") }, { onMessage?.invoke("Downloaden is mislukt") })
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame || service.owns(request.url.toString()) || request.url.scheme == "about") return false
            outside(request.url)
            if (view in popups && view.url == null) view.post { closePopup(view) }
            return true
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            canGoBack = main.canGoBack()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame && view === main) failed = true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // The page crashed or was removed to free memory; drop it so that opening it again starts fresh.
            activity.webApps.close(service)
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, value: Int) {
            if (view === main) progress = value / 100f
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (view !== main) return
            val count = unreadInTitle(title)
            // These two always show the real number; others make the title blink.
            if (count == 0 && unread > 0 && (service == WebService.WHATSAPP || service == WebService.DISCORD)) activity.webApps.allRead(service)
            unread = count
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            val ask = onFiles ?: return false
            // The picker takes one type; anything mixed shows all files.
            ask(callback, params.acceptTypes.orEmpty().filter { "/" in it }.distinct().singleOrNull() ?: "*/*")
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val needed = request.resources.mapNotNull {
                when (it) {
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
                    else -> null
                }
            }
            val ask = onAsk
            if (needed.isEmpty() || ask == null || !service.owns(request.origin.toString())) request.deny() else ask(request, needed)
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, result: OsMessage): Boolean {
            if (!isUserGesture) return false
            val popup = create()
            popups.addLast(popup)
            layers++
            (result.obj as WebView.WebViewTransport).webView = popup
            result.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) = closePopup(window)

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            hideFullscreen()
            fullscreen = view to callback
            layers++
            show(view)
        }

        override fun onHideCustomView() = hideFullscreen()
    }
}

/** Round letter icon in the colour of the service, with its unread number. */
@Composable
private fun ServiceIcon(service: WebService, unread: Int, size: Int = 44, selected: Boolean = true) {
    BadgedBox({ if (unread > 0) Badge { Text(if (unread > 99) "99+" else "$unread") } }) {
        val color = Color(service.color)
        Box(Modifier.size(size.dp).clip(CircleShape).background(if (selected) color else color.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Text(service.label.take(1), color = if (selected) Color.White else color, fontWeight = FontWeight.Bold)
        }
    }
}

/** One tap: asks everything that calls need and then opens the sign-in page of each app in turn. */
@Composable
fun rememberLinkAll(ctx: Ctx, before: () -> Unit = {}): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        before()
        val first = ctx.activity.webApps.toLink.firstOrNull()
        ctx.nav.go(if (first != null) Screen.Web(first, link = true) else Screen.WebApps)
    }
    return {
        ask.launch(
            buildList {
                add(Manifest.permission.RECORD_AUDIO)
                add(Manifest.permission.CAMERA)
                if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }.toTypedArray(),
        )
    }
}

@Composable
fun WebAppsScreen(ctx: Ctx) {
    var confirm by remember { mutableStateOf(false) }
    val apps = ctx.activity.webApps
    Page("Apps") { modifier ->
        Column(modifier.verticalScroll(rememberScrollState())) {
            if (apps.toLink.isNotEmpty()) {
                val linkAll = rememberLinkAll(ctx)
                Button(onClick = linkAll, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) { Text("Alles koppelen") }
            }
            for ((title, services) in listOf("Chats" to WebService.entries.filter { it.source != null }, "E-mail" to WebService.entries.filter { it.source == null })) {
                Section(title) {
                    services.forEach { service ->
                        Row(
                            Modifier.fillMaxWidth().tap { if (service.inApp) ctx.nav.go(Screen.Web(service)) else ctx.openTab(service.url) }.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            ServiceIcon(service, apps.sessions[service]?.unread ?: 0)
                            Column(Modifier.weight(1f)) {
                                Text(service.label, style = MaterialTheme.typography.titleMedium)
                                Text(service.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Text(
                "Nieuwe berichten komen ook in je inbox zolang Confluo open is. Bellen werkt waar WhatsApp, Discord en de andere dat " +
                    "in hun webversie toestaan. Een gesprek gaat door als je scherm uitgaat.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Section { SettingRow("Uitloggen bij alle apps", "Wist de inloggegevens van deze apps in Confluo", Icons.AutoMirrored.Rounded.Logout, { confirm = true }) }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Overal uitloggen?") },
        text = { Text("Je moet daarna bij elke app in deze lijst opnieuw inloggen.") },
        confirmButton = { TextButton(onClick = { confirm = false; apps.signOutEverywhere(); ctx.toast("Uitgelogd") }) { Text("Uitloggen") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annuleren") } },
    )
}

@Composable
fun WebAppScreen(ctx: Ctx, service: WebService, chat: String = "", link: Boolean = false) {
    val apps = ctx.activity.webApps
    val session = apps.sessions[service]
    var files by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        files?.onReceiveValue(uris.toTypedArray())
        files = null
    }
    var asked by remember { mutableStateOf<PermissionRequest?>(null) }
    fun allowed(permission: String) = ContextCompat.checkSelfPermission(ctx.activity, permission) == PackageManager.PERMISSION_GRANTED
    fun answer(request: PermissionRequest) {
        val granted = request.resources.filter {
            it == PermissionRequest.RESOURCE_AUDIO_CAPTURE && allowed(Manifest.permission.RECORD_AUDIO) ||
                it == PermissionRequest.RESOURCE_VIDEO_CAPTURE && allowed(Manifest.permission.CAMERA)
        }
        if (granted.isEmpty()) {
            request.deny()
            ctx.toast("Bellen kan pas als je microfoon en camera toestaat in de app-info van Confluo")
        } else request.grant(granted.toTypedArray())
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked?.let(::answer)
        asked = null
    }

    DisposableEffect(service) {
        val opened = apps.open(service)
        if (chat.isNotEmpty()) opened.openChat(chat)
        onDispose { }
    }
    DisposableEffect(session) {
        session?.onFiles = { callback, accept ->
            files?.onReceiveValue(null)
            files = callback
            pick.launch(accept)
        }
        session?.onAsk = { request, needed ->
            if (needed.all(::allowed)) answer(request) else {
                asked?.deny()
                asked = request
                permissions.launch(needed.toTypedArray())
            }
        }
        session?.onMessage = ctx::toast
        onDispose {
            files?.onReceiveValue(null)
            asked?.deny()
            session?.onFiles = null
            session?.onAsk = null
            session?.onMessage = null
        }
    }
    BackHandler(session != null && (session.layers > 0 || session.canGoBack)) { session?.back() }

    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        if (link) LinkBar(ctx, service)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (session == null) {
                EmptyState(Icons.Rounded.CloudOff, "${service.label} is gestopt", "Open hem opnieuw om verder te gaan.") {
                    Button(onClick = { apps.open(service) }) { Text("Opnieuw openen") }
                }
            } else {
                key(session) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { session.container.also { (it.parent as? android.view.ViewGroup)?.removeView(it) } },
                    )
                }
                if (session.failed) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    EmptyState(Icons.Rounded.CloudOff, "${service.label} laadt niet", "Controleer je internet en probeer het opnieuw.") {
                        Button(onClick = session::reload) { Text("Opnieuw proberen") }
                    }
                } else if (session.progress < 1f) LinearProgressIndicator({ session.progress }, Modifier.fillMaxWidth())
            }
        }
        // More room for the chat while typing.
        if (!typing) AppStrip(ctx, service, session)
    }
}

/** Leads through signing in to every chat app. Each service only lets the user sign in personally. */
@Composable
private fun LinkBar(ctx: Ctx, service: WebService) {
    val apps = ctx.activity.webApps
    val all = WebService.entries.filter { it.source != null }
    fun next(done: Boolean) {
        val following = apps.toLink.firstOrNull { it.ordinal > service.ordinal }
        if (done) apps.linked(service)
        if (following != null) ctx.nav.replace(Screen.Web(following, link = true)) else ctx.nav.tab(Screen.WebApps)
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("${all.indexOf(service) + 1} van ${all.size}: log in bij ${service.label}", style = MaterialTheme.typography.titleMedium)
        Text(
            if (service == WebService.WHATSAPP) "Kies ‘Inloggen met telefoonnummer’ en onthoud de code. Tik dan op Code invullen en ga in WhatsApp naar Gekoppelde apparaten."
            else "Zie je je chats? Tik op Volgende.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (service == WebService.WHATSAPP) TextButton(onClick = {
                openApp(ctx, service.label, service.source!!.bridgePackages.map { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(it) })
            }) { Text("Code invullen") }
            TextButton(onClick = { next(false) }) { Text("Overslaan") }
            Button(onClick = { next(true) }) { Text("Volgende") }
        }
    }
}

/** Switches between the apps, in place of a browser bar. */
@Composable
private fun AppStrip(ctx: Ctx, current: WebService, session: WebSession?) {
    val apps = ctx.activity.webApps
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).navigationBarsPadding().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = ctx.nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Terug") }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WebService.entries.filter { it.inApp }.forEach { service ->
                IconButton(onClick = { if (service != current) ctx.nav.replace(Screen.Web(service)) }, modifier = Modifier.size(48.dp).semantics { contentDescription = service.label }) {
                    ServiceIcon(service, apps.sessions[service]?.unread ?: 0, 34, service == current)
                }
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Meer") }
            DropdownMenu(menu, { menu = false }) {
                if (session != null && current.desktop) DropdownMenuItem(
                    { Text(if (session.large) "Hele scherm tonen" else "Grotere tekst") }, onClick = { menu = false; apps.setLarge(current, !session.large) },
                )
                DropdownMenuItem({ Text("Vernieuwen") }, onClick = { menu = false; session?.reload() ?: apps.open(current) })
                DropdownMenuItem({ Text("Openen in browser") }, onClick = { menu = false; ctx.openTab(current.url) })
                DropdownMenuItem({ Text("Afsluiten") }, onClick = { menu = false; ctx.nav.back(); apps.close(current, forget = true) })
            }
        }
    }
}
