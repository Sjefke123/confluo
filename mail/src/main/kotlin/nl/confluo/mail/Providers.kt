package nl.confluo.mail

data class Provider(
    val id: String,
    val name: String,
    val imapHost: String,
    val imapPort: Int,
    val smtpHost: String,
    val smtpPort: Int,
    val oauth: Boolean = false,
    val help: String = "",
    val helpUrl: String = "",
)

object Providers {
    val all = listOf(
        Provider("gmail", "Gmail / Google Workspace", "imap.gmail.com", 993, "smtp.gmail.com", 465,
            help = "Zet tweestapsverificatie aan en maak een app-wachtwoord. Je gewone Google-wachtwoord werkt niet. Workspace-beheerders kunnen dit uitschakelen.",
            helpUrl = "https://myaccount.google.com/apppasswords"),
        Provider("yahoo", "Yahoo Mail", "imap.mail.yahoo.com", 993, "smtp.mail.yahoo.com", 465,
            help = "Maak in je Yahoo-accountbeveiliging een app-wachtwoord.", helpUrl = "https://login.yahoo.com/account/security"),
        Provider("icloud", "iCloud Mail", "imap.mail.me.com", 993, "smtp.mail.me.com", 587,
            help = "Maak bij Apple een app-specifiek wachtwoord.", helpUrl = "https://account.apple.com"),
        Provider("outlook", "Outlook / Microsoft 365", "outlook.office365.com", 993, "smtp.office365.com", 587, oauth = true,
            help = "Microsoft staat alleen OAuth2 toe. Registreer gratis een app in Microsoft Entra (publieke client, redirect-URI confluo://oauth) en vul de client-ID in.",
            helpUrl = "https://entra.microsoft.com"),
        Provider("custom", "Andere (IMAP/SMTP)", "", 993, "", 465,
            help = "Vul de servers van je provider in. Alleen versleutelde verbindingen (TLS of STARTTLS)."),
    )

    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.last()
}
