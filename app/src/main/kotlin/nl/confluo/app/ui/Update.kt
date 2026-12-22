package nl.confluo.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.confluo.app.BuildConfig
import nl.confluo.design.SettingRow
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val RELEASES = "https://github.com/Sjefke123/confluo/raw/main/releases"

/** Checks only when tapped. The browser downloads the APK and Android asks before installing it. */
@Composable
fun UpdateRow(ctx: Ctx) {
    var status by rememberSaveable { mutableStateOf("Versie ${BuildConfig.VERSION_NAME}. Tik om te controleren") }
    var download by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    SettingRow(if (download.isEmpty()) "Controleren op updates" else "Update downloaden", status, Icons.Rounded.SystemUpdate, {
        if (download.isNotEmpty()) ctx.openUrl(download)
        else scope.launch {
            status = "Bezig met controleren…"
            val latest = runCatching { withContext(Dispatchers.IO) { fetchLatest() } }.getOrNull()
            status = when {
                latest == null -> "Controleren mislukt. Is er internet?"
                latest.getInt("versionCode") <= BuildConfig.VERSION_CODE -> "Je hebt de nieuwste versie (${BuildConfig.VERSION_NAME})"
                else -> {
                    download = "$RELEASES/" + latest.getString(if (BuildConfig.FULL) "full" else "lite")
                    "Versie ${latest.getString("versionName")} staat klaar. Tik om te downloaden"
                }
            }
        }
    })
}

private fun fetchLatest(): JSONObject {
    val connection = URL("$RELEASES/version.json").openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 15_000
    try {
        return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
    } finally {
        connection.disconnect()
    }
}
