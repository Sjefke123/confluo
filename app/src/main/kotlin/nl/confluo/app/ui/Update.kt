package nl.confluo.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.confluo.app.BuildConfig
import nl.confluo.app.Release
import nl.confluo.app.UpdateState
import nl.confluo.app.Updater
import nl.confluo.design.Section
import nl.confluo.design.SettingRow

/** Checks, downloads and installs without leaving the app. */
@Composable
fun UpdateRow(ctx: Ctx) {
    val state by Updater.state.collectAsState()
    var waiting by remember { mutableStateOf<Release?>(null) }
    val app = ctx.activity.applicationContext

    fun start(release: Release) {
        ctx.appScope.launch { Updater.downloadAndInstall(app, release) }
    }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val release = waiting
        waiting = null
        if (release != null && app.packageManager.canRequestPackageInstalls()) start(release)
        else ctx.toast("Zonder deze toestemming kan Confluo zichzelf niet bijwerken")
    }
    fun install(release: Release) {
        if (app.packageManager.canRequestPackageInstalls()) return start(release)
        waiting = release
        runCatching { allow.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))) }
            .onFailure { ctx.toast("Sta bij de instellingen van je telefoon toe dat Confluo apps installeert") }
    }

    val s = state
    val release = (s as? UpdateState.Available)?.release ?: (s as? UpdateState.Failed)?.release
    val busy = s is UpdateState.Checking || s is UpdateState.Downloading || s is UpdateState.Installing
    val text = when (s) {
        UpdateState.Idle -> "Versie ${BuildConfig.VERSION_NAME}. Tik om te controleren"
        UpdateState.Checking -> "Bezig met controleren…"
        UpdateState.Latest -> "Je hebt de nieuwste versie (${BuildConfig.VERSION_NAME})"
        is UpdateState.Available -> "Versie ${s.release.versionName} staat klaar. Tik om te installeren"
        is UpdateState.Downloading -> "Downloaden… ${s.percent}%"
        UpdateState.Installing -> "Installeren… Confluo sluit zo even; open hem daarna opnieuw"
        is UpdateState.Failed -> s.reason
    }
    SettingRow(if (release == null) "Controleren op updates" else "Nu bijwerken", text, Icons.Rounded.SystemUpdate, {
        when {
            // Installing stays tappable: closing Android's question with the back button is not always reported.
            busy && s !is UpdateState.Installing -> Unit
            release != null -> install(release)
            else -> ctx.appScope.launch { Updater.check() }
        }
    })
    if (s is UpdateState.Downloading) LinearProgressIndicator({ s.percent / 100f }, Modifier.fillMaxWidth().padding(16.dp))
}

/** Shows a found update above the inbox; nothing when there is none. */
@Composable
fun UpdateBanner(ctx: Ctx) {
    val state by Updater.state.collectAsState()
    val s = state
    if (s is UpdateState.Available || s is UpdateState.Downloading || s is UpdateState.Installing || s is UpdateState.Failed && s.release != null) Section { UpdateRow(ctx) }
}
