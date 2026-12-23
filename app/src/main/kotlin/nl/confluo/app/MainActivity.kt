package nl.confluo.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import nl.confluo.app.ui.ConfluoRoot
import nl.confluo.app.ui.Screen
import nl.confluo.core.Notifier
import nl.confluo.core.Prefs
import nl.confluo.sms.Sms

class MainActivity : FragmentActivity() {
    var locked by mutableStateOf(false)
        private set

    /** Screen requested by a notification or another app; consumed by the UI. */
    var pending by mutableStateOf<Screen?>(null)
    var oauthResult by mutableStateOf<Uri?>(null)

    /** Websites opened in the Apps tab. */
    val webApps by lazy { nl.confluo.app.ui.WebApps(this) }

    private var leftAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs.get(this)
        locked = prefs.current.appLock
        if (savedInstanceState == null) route(intent)
        applySecurity()
        lifecycleScope.launch { prefs.flow.collect { applySecurity() } }
        setContent { ConfluoRoot(this) }
        if (locked) unlock()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        route(intent)
    }

    override fun onDestroy() {
        webApps.dispose()
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        leftAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        // Android may have stopped pages in the background to free memory; bring them back.
        if (leftAt != 0L && Prefs.get(this).current.onboarded) webApps.resume()
        // A short trip to a file picker or browser must not lock the app again.
        if (leftAt != 0L && Prefs.get(this).current.appLock && System.currentTimeMillis() - leftAt > 30_000) {
            locked = true
            unlock()
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { runCatching { Sms(this@MainActivity).import(300) } }
    }

    private fun applySecurity() {
        if (Prefs.get(this).current.screenSecurity) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** Runs [onSuccess] after the fingerprint, face or screen lock was confirmed. */
    fun authenticate(title: String, onSuccess: () -> Unit) {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build(),
        )
    }

    fun canAuthenticate() =
        androidx.biometric.BiometricManager.from(this).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS

    fun unlock() {
        if (!canAuthenticate()) {
            locked = false
            return
        }
        authenticate("Confluo ontgrendelen") { locked = false }
    }

    private fun route(intent: Intent?) {
        intent ?: return
        val data = intent.data
        val conversation = intent.getLongExtra(Notifier.EXTRA_CONVERSATION, 0)
        when {
            intent.hasExtra(CallService.APP) -> nl.confluo.app.ui.WebService.entries.firstOrNull { it.name == intent.getStringExtra(CallService.APP) }?.let { pending = Screen.Web(it) }
            data?.scheme == "confluo" -> oauthResult = data
            conversation > 0 -> pending = Screen.Chat(conversation)
            data?.scheme == "mailto" -> {
                val mail = android.net.MailTo.parse(data.toString())
                pending = Screen.Compose(to = mail.to.orEmpty(), subject = mail.subject.orEmpty(), body = mail.body.orEmpty())
            }
            data?.scheme in listOf("sms", "smsto", "mms", "mmsto") -> pending = Screen.NewSms(
                data!!.schemeSpecificPart.substringBefore('?'),
                intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty(),
            )
        }
    }
}
