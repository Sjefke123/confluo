package nl.confluo.contacts

import org.junit.Assert.assertEquals
import org.junit.Test

class MergerTest {
    @Test fun mergesAcrossNumberSpellingsAndAddresses() {
        val people = Merger.merge(
            listOf(
                RawContact("1", "Sam", phones = listOf("06 1234 5678")),
                RawContact("2", "Sam de Vries", phones = listOf("+31612345678"), emails = listOf("sam@x.nl")),
                RawContact("3", "S.", emails = listOf("SAM@x.nl")),
                RawContact("4", "Robin", phones = listOf("0699999999")),
            ),
        )
        assertEquals(2, people.size)
        val sam = people.first { it.name == "Sam de Vries" }
        assertEquals(3, sam.merged)
        assertEquals(1, sam.phones.size)
        assertEquals(1, sam.emails.size)
    }

    @Test fun sharedFirstNameIsNotADuplicate() {
        assertEquals(2, Merger.merge(listOf(RawContact("1", "Sam"), RawContact("2", "Sam"))).size)
    }

    @Test fun pickedNumberAndAddressBecomeOnePerson() {
        val people = Merger.fromPicked(setOf("Sam\t0612345678", "Sam\tsam@example.org", "Noor\t0687654321"))
        assertEquals(2, people.size)
        val sam = people.first { it.name == "Sam" }
        assertEquals(listOf("0612345678"), sam.phones)
        assertEquals(listOf("sam@example.org"), sam.emails)
    }
}
