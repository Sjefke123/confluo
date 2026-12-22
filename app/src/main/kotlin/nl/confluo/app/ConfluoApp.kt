package nl.confluo.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import nl.confluo.core.Prefs
import nl.confluo.sms.Sms

open class ConfluoApp : Application() {
    /** For work that must finish even when the screen that started it is closed. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        SyncWorker.schedule(this, Prefs.get(this).current.syncMinutes)
        scope.launch { runCatching { Sms(this@ConfluoApp).import() } }
    }
}
