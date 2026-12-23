package nl.confluo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassifierTest {
    @Test fun detectsTypicalScams() {
        assertTrue(Classifier.isSpam("+31600000000", "Je pakket kon niet worden bezorgd: bit.ly/abc", emptySet()))
        assertTrue(Classifier.isSpam("x@y.tld", "You have won a lottery!", emptySet()))
    }

    @Test fun keepsNormalMessages() {
        assertFalse(Classifier.isSpam("+31612345678", "Kom je vanavond eten? https://example.com/recept", emptySet()))
    }

    @Test fun blockedSenderIsAlwaysSpam() {
        assertTrue(Classifier.isSpam("+31 6 1234 5678", "hoi", setOf("+31612345678")))
    }

    @Test fun blockingOneChatDoesNotBlockTheWholeApp() {
        val blocked = Classifier.blockKey(Source.WHATSAPP, "com.whatsapp", "Vervelend 1")
        assertEquals(blocked, Classifier.blockKey(Source.WHATSAPP, "com.whatsapp.w4b", "vervelend 1 "))
        for (other in listOf("Oma", "Vervelend 2", "Groep 1")) assertFalse(blocked == Classifier.blockKey(Source.WHATSAPP, "com.whatsapp", other))
        assertFalse(blocked == Classifier.blockKey(Source.DISCORD, "web", "Vervelend 1"))
        assertEquals("+31612345678", Classifier.blockKey(Source.SMS, "+31 6 1234 5678", "Oma"))
    }

    @Test fun quietHoursWrapAroundMidnight() {
        assertTrue(Classifier.inQuietHours(23 * 60, 22 * 60, 7 * 60))
        assertTrue(Classifier.inQuietHours(6 * 60, 22 * 60, 7 * 60))
        assertFalse(Classifier.inQuietHours(12 * 60, 22 * 60, 7 * 60))
        assertFalse(Classifier.inQuietHours(12 * 60, 60, 60))
    }

    @Test fun replyPrefixesShareAThread() {
        assertEquals("vergadering", Classifier.threadSubject("Re: FW: Antw: Vergadering"))
    }

    @Test fun companyDomainIsWork() {
        assertEquals(Category.WORK, Classifier.category("jan@acme.nl", listOf("ik@acme.nl")))
        assertEquals(Category.NONE, Classifier.category("jan@gmail.com", listOf("ik@gmail.com")))
    }
}
