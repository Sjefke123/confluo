package nl.confluo.app

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class Release(val versionCode: Int, val versionName: String, val url: String, val sha256: String)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Latest : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    data object Installing : UpdateState
    /** [release] is kept so that a second tap tries again. */
    data class Failed(val reason: String, val release: Release? = null) : UpdateState
}

/** Updates the app from its own GitHub releases, only when the user taps. Android refuses an APK with another signing key. */
object Updater {
    private const val RELEASES = "https://github.com/Sjefke123/confluo/raw/main/releases"
    val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    private var installing: Release? = null

    /** Looks at most once a day and stays silent unless there is something new. */
    fun checkDaily(context: Context) {
        val saved = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (state.value != UpdateState.Idle || now - saved.getLong("checked", 0) in 0 until 20 * 3_600_000L) return
        check()
        if (state.value is UpdateState.Available) return // Offer it again at the next start.
        if (state.value is UpdateState.Latest) saved.edit().putLong("checked", now).apply()
        state.value = UpdateState.Idle
    }

    fun check() {
        state.value = UpdateState.Checking
        state.value = try {
            val connection = connect("$RELEASES/version.json")
            val json = try { connection.inputStream.bufferedReader().use { it.readText() } } finally { connection.disconnect() }
            val release = parse(json, BuildConfig.FULL)
            if (release.versionCode > BuildConfig.VERSION_CODE) UpdateState.Available(release) else UpdateState.Latest
        } catch (_: Exception) {
            UpdateState.Failed("Controleren mislukt. Is er internet?")
        }
    }

    fun parse(json: String, full: Boolean): Release = JSONObject(json).let {
        val kind = if (full) "full" else "lite"
        Release(it.getInt("versionCode"), it.getString("versionName"), "$RELEASES/" + it.getString(kind), it.getString("${kind}Sha256"))
    }

    fun downloadAndInstall(context: Context, release: Release) {
        val file = File(context.cacheDir, "update.apk")
        try {
            state.value = UpdateState.Downloading(0)
            download(release, file) { state.value = UpdateState.Downloading(it) }
            state.value = UpdateState.Installing
            installing = release
            install(context, file)
        } catch (e: Exception) {
            state.value = UpdateState.Failed(if (e is DamagedDownload) "Het bestand klopte niet. Probeer het over een paar minuten opnieuw" else "Updaten mislukt. Tik om opnieuw te proberen", release)
        } finally {
            file.delete()
        }
    }

    class DamagedDownload : IOException("Checksum does not match")

    /** Downloads to [file] and throws when the content is not exactly the published release. */
    fun download(release: Release, file: File, progress: (Int) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = connect(release.url)
        try {
            val total = connection.contentLengthLong
            var done = 0L
            var shown = 0
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != shown) progress(percent.also { shown = it })
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != release.sha256) throw DamagedDownload()
    }

    @SuppressLint("RequestInstallPackagesPolicy")
    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        // The user already tapped "update"; Android may still ask.
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("confluo.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    /** Handles what Android reports about the installation. */
    fun onResult(context: Context, status: Int, confirm: Intent?) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (confirm == null || runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) fail("Android kon het installatiescherm niet openen")
            }
            PackageInstaller.STATUS_SUCCESS -> state.value = UpdateState.Latest
            PackageInstaller.STATUS_FAILURE_ABORTED -> fail("Installeren is geannuleerd. Tik om opnieuw te proberen")
            PackageInstaller.STATUS_FAILURE_BLOCKED -> fail("Je telefoon blokkeert deze installatie")
            PackageInstaller.STATUS_FAILURE_STORAGE -> fail("Te weinig opslagruimte")
            else -> fail("Installeren mislukt (code $status). Tik om opnieuw te proberen")
        }
    }

    private fun fail(reason: String) {
        state.value = UpdateState.Failed(reason, installing)
    }

    private fun connect(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        @Suppress("DEPRECATION")
        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        Updater.onResult(context, intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE), confirm)
    }
}
