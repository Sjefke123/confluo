package nl.confluo.mail

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** OAuth 2.0 authorization code flow with PKCE, for public (secret-less) clients. */
object OAuth {
    const val REDIRECT = "confluo://oauth"

    data class Endpoint(val authorize: String, val token: String, val scope: String)

    val microsoft = Endpoint(
        "https://login.microsoftonline.com/common/oauth2/v2.0/authorize",
        "https://login.microsoftonline.com/common/oauth2/v2.0/token",
        "offline_access https://outlook.office.com/IMAP.AccessAsUser.All https://outlook.office.com/SMTP.Send",
    )
    val discord = Endpoint("https://discord.com/oauth2/authorize", "https://discord.com/api/oauth2/token", "identify guilds")

    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun randomString(): String = b64(ByteArray(32).also { SecureRandom().nextBytes(it) })

    fun challenge(verifier: String): String = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun form(params: Map<String, String>): String =
        params.entries.joinToString("&") { "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}" }

    fun authorizeUrl(e: Endpoint, clientId: String, state: String, verifier: String): String = e.authorize + "?" + form(
        mapOf(
            "client_id" to clientId, "response_type" to "code", "redirect_uri" to REDIRECT, "scope" to e.scope,
            "state" to state, "code_challenge" to challenge(verifier), "code_challenge_method" to "S256",
        ),
    )

    /** Returns the raw JSON token response; throws with the server's message on failure. */
    fun token(e: Endpoint, params: Map<String, String>): String {
        val c = URL(e.token).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(form(params).toByteArray()) }
        val ok = c.responseCode in 200..299
        val text = (if (ok) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
        check(ok) { "Aanmelden mislukt (${c.responseCode}): ${text.take(300)}" }
        return text
    }
}
