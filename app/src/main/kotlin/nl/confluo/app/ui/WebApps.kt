package nl.confluo.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.Message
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import nl.confluo.app.MainActivity
import nl.confluo.design.EmptyState
import nl.confluo.design.Section
import nl.confluo.design.SettingRow

/** The opened web apps. They stay loaded while Confluo is open, so switching does not sign out, reload or end a call. */
class WebApps(private val activity: MainActivity) {
    val sessions = mutableStateMapOf<WebService, WebSession>()

    fun open(service: WebService) = sessions.getOrPut(service) { WebSession(activity, service) }

    fun close(service: WebService) {
        sessions.remove(service)?.destroy()
    }

    fun closeAll() = sessions.keys.toList().forEach(::close)

    fun signOutEverywhere() {
        closeAll()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }
}

/** One website. Confluo shows it and does not read or change what is on it, apart from the unread number in the title. */
class WebSession(private val activity: MainActivity, val service: WebService) {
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

    var onFiles: ((ValueCallback<Array<Uri>>) -> Unit)? = null
    var onAsk: ((PermissionRequest, List<String>) -> Unit)? = null
    var onMessage: ((String) -> Unit)? = null

    val container = FrameLayout(activity)
    private val popups = ArrayDeque<WebView>()
    private var fullscreen: Pair<View, WebChromeClient.CustomViewCallback>? = null
    private val main = create().also { it.loadUrl(service.url) }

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
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            if (service.desktop) userAgentString = desktopUserAgent(userAgentString.orEmpty())
        }
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        web.setDownloadListener { url, agent, disposition, type, _ -> download(url, agent, disposition, type) }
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
        CookieManager.getInstance().flush()
        main.destroy()
    }

    private fun closePopup(web: WebView) {
        if (!popups.remove(web)) return
        container.removeView(web)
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

    private fun download(url: String, agent: String?, disposition: String?, type: String?) {
        if (!url.startsWith("https://")) {
            onMessage?.invoke("Dit bestand kan alleen in je browser worden opgeslagen")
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
            if (view === main) unread = unreadInTitle(title)
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            val ask = onFiles ?: return false
            ask(callback)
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

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, result: Message): Boolean {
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

@Composable
fun WebAppsScreen(ctx: Ctx) {
    var confirm by remember { mutableStateOf(false) }
    val apps = ctx.activity.webApps
    Page("Apps") { modifier ->
        Column(modifier.verticalScroll(rememberScrollState())) {
            Section("In Confluo") {
                WebService.entries.forEach { service ->
                    SettingRow(
                        service.label, service.note, if (service.inApp) Icons.Rounded.Language else Icons.AutoMirrored.Rounded.OpenInNew,
                        { if (service.inApp) ctx.nav.go(Screen.Web(service)) else ctx.openTab(service.url) },
                    ) {
                        val unread = apps.sessions[service]?.unread ?: 0
                        if (unread > 0) Badge { Text("$unread") }
                    }
                }
            }
            Text(
                "Dit zijn de officiële websites. Je logt één keer in en blijft ingelogd. Houd Confluo open tijdens een gesprek. " +
                    "Meldingen van nieuwe berichten blijven van de gewone app van WhatsApp, Discord en de andere komen.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Section { SettingRow("Uitloggen bij alle apps", "Wist de inloggegevens van deze websites in Confluo", Icons.AutoMirrored.Rounded.Logout, { confirm = true }) }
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
fun WebAppScreen(ctx: Ctx, service: WebService) {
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
            ctx.toast("Zonder microfoon of camera kun je hier niet bellen")
        } else request.grant(granted.toTypedArray())
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked?.let(::answer)
        asked = null
    }

    DisposableEffect(service) {
        apps.open(service)
        onDispose { }
    }
    DisposableEffect(session) {
        session?.onFiles = { callback ->
            files?.onReceiveValue(null)
            files = callback
            pick.launch("*/*")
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

    Page(
        service.label, back = ctx.nav::back,
        actions = {
            IconButton(onClick = { session?.reload() ?: apps.open(service) }) { Icon(Icons.Rounded.Refresh, "Vernieuwen") }
            IconButton(onClick = { ctx.openTab(service.url) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open in browser") }
        },
    ) { modifier ->
        Box(modifier.imePadding()) {
            if (session == null) {
                EmptyState(Icons.Rounded.CloudOff, "${service.label} is gestopt", "De pagina is afgesloten.") {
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
    }
}
