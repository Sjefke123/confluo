package nl.confluo.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle

/** Official websites with their own sign-in. */
enum class WebService(val label: String, val url: String) {
    GOOGLE("Google (Gmail)", "https://mail.google.com/"),
    DISCORD("Discord", "https://discord.com/login"),
    TELEGRAM("Telegram", "https://web.telegram.org/"),
    INSTAGRAM("Instagram", "https://www.instagram.com/direct/inbox/"),
    MESSENGER("Messenger", "https://www.facebook.com/messages/"),
    OUTLOOK("Outlook", "https://outlook.live.com/mail/"),
    YAHOO("Yahoo Mail", "https://mail.yahoo.com/"),
}

/**
 * Opens a page in the user's own browser as a tab on top of Confluo (Custom Tab), so existing logins and saved
 * passwords work and Confluo never sees them. Browsers without this feature open the page normally.
 */
fun Ctx.openTab(url: String) = open(
    Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }),
)
