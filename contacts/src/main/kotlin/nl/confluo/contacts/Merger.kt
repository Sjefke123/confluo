package nl.confluo.contacts

data class RawContact(
    val id: String,
    val name: String,
    val phones: List<String> = emptyList(),
    val emails: List<String> = emptyList(),
    val photo: String? = null,
    val accounts: List<String> = emptyList(),
)

data class Person(
    val key: String,
    val name: String,
    val phones: List<String>,
    val emails: List<String>,
    val photo: String?,
    val accounts: List<String>,
    val merged: Int,
)

/** Recognises duplicates by shared phone number, e-mail address or identical name. The address book is never modified. */
object Merger {
    fun phoneKey(phone: String) = phone.filter { it.isDigit() }.let { if (it.length >= 9) it.takeLast(9) else it }

    /** Each entry is "name<tab>number or address"; entries with the same name are one person. */
    fun fromPicked(picked: Set<String>): List<Person> = merge(
        picked.map { it.substringBefore('\t') to it.substringAfter('\t') }.groupBy({ it.first }, { it.second }).map { (name, values) ->
            RawContact(name, name, phones = values.filter { '@' !in it }, emails = values.filter { '@' in it })
        },
    )

    fun merge(raw: List<RawContact>): List<Person> {
        val parent = IntArray(raw.size) { it }
        fun find(i: Int): Int {
            var x = i
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }
        val seen = HashMap<String, Int>()
        raw.forEachIndexed { i, c ->
            val keys = c.phones.map { "p:" + phoneKey(it) }.filter { it.length > 8 } +
                c.emails.map { "e:" + it.trim().lowercase() } +
                listOfNotNull(c.name.trim().lowercase().takeIf { ' ' in it }?.let { "n:$it" })
            keys.forEach { k ->
                val other = seen[k]
                if (other == null) seen[k] = i else parent[find(i)] = find(other)
            }
        }
        return raw.indices.groupBy(::find).values.map { group ->
            val members = group.map { raw[it] }
            val name = members.map { it.name }.maxByOrNull { it.length }.orEmpty()
            val phones = members.flatMap { it.phones }.distinctBy(::phoneKey)
            val emails = members.flatMap { it.emails }.distinctBy { it.lowercase() }
            Person(
                key = emails.minOfOrNull { it.lowercase() } ?: phones.minOfOrNull(::phoneKey) ?: name.lowercase(),
                name = name, phones = phones, emails = emails,
                photo = members.firstNotNullOfOrNull { it.photo },
                accounts = members.flatMap { it.accounts }.distinct(),
                merged = members.size,
            )
        }.sortedBy { it.name.lowercase() }
    }
}
