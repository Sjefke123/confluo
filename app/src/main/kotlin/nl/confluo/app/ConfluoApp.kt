package nl.confluo.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import nl.confluo.core.Prefs
import nl.confluo.sms.Sms
import java.io.File

open class ConfluoApp : Application() {
    /** For work that must finish even when the screen that started it is closed. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Up to 0.1.4 website logins were kept inside the app; they now live in the browser only.
        File(dataDir, "app_webview").deleteRecursively()
        SyncWorker.schedule(this, Prefs.get(this).current.syncMinutes)
        scope.launch { runCatching { Sms(this@ConfluoApp).import() } }
    }
}
