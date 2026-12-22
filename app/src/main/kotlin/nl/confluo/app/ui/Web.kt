package nl.confluo.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import nl.confluo.core.Source

/** Official websites with their own sign-in. */
enum class WebService(
    val label: String,
    val url: String,
    /** Sites that belong to the service; anything else opens in the normal browser. */
    val domains: List<String>,
    /** Whether the service only works fully with its computer version. */
    val desktop: Boolean = false,
    /** Google refuses its sign-in inside other apps, so that one opens in the browser. */
    val inApp: Boolean = true,
    val note: String = "Chats, groepen en bellen",
    /** Where its new messages go in the inbox; null for mail sites. */
    val source: Source? = null,
) {
    WHATSAPP(
        "WhatsApp", "https://web.whatsapp.com/", listOf("whatsapp.com", "whatsapp.net"), desktop = true,
        note = "Chats, groepen en bellen. Eerste keer: kies ‘Inloggen met telefoonnummer’", source = Source.WHATSAPP,
    ),
    DISCORD("Discord", "https://discord.com/app", listOf("discord.com", "discordapp.com"), desktop = true, source = Source.DISCORD),
    TELEGRAM("Telegram", "https://web.telegram.org/a/", listOf("telegram.org"), source = Source.TELEGRAM),
    INSTAGRAM("Instagram", "https://www.instagram.com/direct/inbox/", listOf("instagram.com", "facebook.com"), source = Source.INSTAGRAM),
    MESSENGER("Messenger", "https://www.facebook.com/messages/", listOf("facebook.com", "messenger.com"), desktop = true, source = Source.MESSENGER),
    OUTLOOK("Outlook", "https://outlook.live.com/mail/", listOf("live.com", "microsoft.com", "office.com", "microsoftonline.com", "cloud.microsoft"), note = "E-mail"),
    YAHOO("Yahoo Mail", "https://mail.yahoo.com/", listOf("yahoo.com"), note = "E-mail"),
    GOOGLE("Gmail", "https://mail.google.com/", listOf("google.com"), inApp = false, note = "Opent in je browser: Google staat inloggen binnen andere apps niet toe"),
    ;

    val color: Long get() = source?.color ?: 0xFF3B82F6

    /** Origins in the notation of androidx.webkit. */
    val origins: Set<String> get() = domains.flatMapTo(HashSet()) { listOf("https://$it", "https://*.$it") }

    fun owns(url: String) = Uri.parse(url).let { uri -> uri.scheme == "https" && domains.any { uri.host == it || uri.host?.endsWith(".$it") == true } }
}

/** The number a site puts in its page title, such as "(3) WhatsApp". */
fun unreadInTitle(title: String?): Int = Regex("""^\((\d+)\+?\)""").find(title.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 0

/** What the same browser engine calls itself when "computer version" is switched on. */
fun desktopUserAgent(mobile: String): String {
    val version = Regex("""Chrome/(\d+)""").find(mobile)?.groupValues?.get(1) ?: "140"
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version.0.0.0 Safari/537.36"
}

/**
 * Opens a page in the user's own browser as a tab on top of Confluo (Custom Tab), so existing logins and saved
 * passwords work and Confluo never sees them. Browsers without this feature open the page normally.
 */
fun Ctx.openTab(url: String) = open(
    Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }),
)
