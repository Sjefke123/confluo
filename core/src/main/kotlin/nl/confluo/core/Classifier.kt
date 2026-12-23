package nl.confluo.core

/** Local, rule based heuristics. Nothing leaves the device. */
object Classifier {
    private val spamPhrases = listOf(
        "you have won", "u heeft gewonnen", "je hebt gewonnen", "gratis prijs", "claim your", "claim uw",
        "klik hier om te claimen", "crypto giveaway", "verify your account immediately", "uw rekening is geblokkeerd",
        "je pakket kon niet", "betaal de douanekosten", "urgent action required", "lottery", "loterij",
    )
    private val link = Regex("""https?://\S+|\b(bit\.ly|tinyurl\.com|t\.co|cutt\.ly|is\.gd)/\S+""", RegexOption.IGNORE_CASE)
    private val shortener = Regex("""\b(bit\.ly|tinyurl\.com|cutt\.ly|is\.gd)/""", RegexOption.IGNORE_CASE)
    private val urgency = listOf("urgent", "direct", "onmiddellijk", "immediately", "binnen 24 uur", "laatste kans")
    private val freeMail = setOf("gmail.com", "yahoo.com", "outlook.com", "hotmail.com", "live.nl", "icloud.com", "proton.me", "protonmail.com", "ziggo.nl", "kpnmail.nl")

    fun spamScore(sender: String, text: String): Int {
        val lower = text.lowercase()
        var score = spamPhrases.count { it in lower } * 3
        if (shortener.containsMatchIn(lower)) score += 2
        if (link.containsMatchIn(lower) && urgency.any { it in lower }) score += 2
        if (text.length > 20 && text.count { it.isUpperCase() } > text.length * 0.6) score += 1
        if (sender.count { it.isDigit() } > 14) score += 1
        return score
    }

    fun isSpam(sender: String, text: String, blocked: Set<String>): Boolean =
        normalize(sender) in blocked || spamScore(sender, text) >= 3

    /**
     * What "block sender" remembers. Chats from other apps all share one address (the app), so they are blocked by name;
     * otherwise blocking one chat would block the whole app.
     */
    fun blockKey(source: Source, address: String, title: String): String =
        if (source.bridged) "${source.name}:${title.trim().lowercase()}" else normalize(address.ifEmpty { title })

    /** A mail from the same non public domain as one of your own accounts is most likely work. */
    fun category(senderAddress: String, ownAddresses: List<String>): Category {
        val domain = senderAddress.substringAfter('@', "").lowercase()
        if (domain.isEmpty() || domain in freeMail) return Category.NONE
        return if (ownAddresses.any { it.substringAfter('@').equals(domain, true) }) Category.WORK else Category.NONE
    }

    fun normalize(address: String): String =
        if ('@' in address) address.trim().lowercase()
        else address.filter { it.isDigit() || it == '+' }.ifEmpty { address.trim().lowercase() }

    /** Quiet hours may wrap past midnight, for example 22:00 - 07:00. Values are minutes after midnight. */
    fun inQuietHours(now: Int, start: Int, end: Int): Boolean =
        if (start == end) false else if (start < end) now in start until end else now >= start || now < end

    fun threadSubject(subject: String): String =
        subject.trim().replace(Regex("""^((re|fw|fwd|antw|doorst)\s*:\s*)+""", RegexOption.IGNORE_CASE), "").trim().lowercase()
}
