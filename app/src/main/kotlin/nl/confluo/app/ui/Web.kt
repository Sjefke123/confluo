package nl.confluo.app.ui

import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.viewinterop.AndroidView

/** Official web versions that accept a normal sign-in inside an app. Google refuses this, so Gmail is not listed. */
enum class WebService(val label: String, val url: String, val domains: List<String>) {
    DISCORD("Discord", "https://discord.com/login", listOf("discord.com", "discordapp.com", "hcaptcha.com")),
    TELEGRAM("Telegram", "https://web.telegram.org/", listOf("telegram.org")),
    INSTAGRAM("Instagram", "https://www.instagram.com/direct/inbox/", listOf("instagram.com", "facebook.com")),
    ;

    fun owns(uri: Uri) = uri.scheme == "https" && domains.any { uri.host == it || uri.host?.endsWith(".$it") == true }
}

fun signOutOfWebsites() {
    CookieManager.getInstance().removeAllCookies(null)
    WebStorage.getInstance().deleteAllData()
}

/** The service's own website; Confluo does not read what is typed or shown there. */
@Composable
fun WebScreen(ctx: Ctx, service: WebService) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var upload by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        upload?.onReceiveValue(uris.toTypedArray())
        upload = null
    }
    BackHandler(canGoBack) { web?.goBack() }

    Page(
        service.label, back = ctx.nav::back,
        actions = {
            IconButton(onClick = { web?.reload() }) { Icon(Icons.Rounded.Refresh, "Vernieuwen") }
            IconButton(onClick = { ctx.openUrl(web?.url ?: service.url) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open in browser") }
        },
    ) { modifier ->
        AndroidView(
            modifier = modifier,
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    CookieManager.getInstance().setAcceptCookie(true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if (!request.isForMainFrame || service.owns(request.url)) return false
                            if (request.url.scheme in listOf("https", "mailto")) ctx.open(Intent(Intent.ACTION_VIEW, request.url))
                            return true
                        }
                        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                            canGoBack = view.canGoBack()
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                            upload?.onReceiveValue(null)
                            upload = callback
                            pick.launch("*/*")
                            return true
                        }
                    }
                    loadUrl(service.url)
                    web = this
                }
            },
            onRelease = {
                CookieManager.getInstance().flush()
                it.destroy()
            },
        )
    }
}
