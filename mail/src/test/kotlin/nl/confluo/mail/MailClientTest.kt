package nl.confluo.mail

import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/** Runs the real IMAP/SMTP client against an in-process mail server. */
class MailClientTest {
    private lateinit var server: GreenMail
    private lateinit var client: MailClient

    @Before fun start() {
        server = GreenMail(arrayOf(ServerSetup(0, "127.0.0.1", "smtp"), ServerSetup(0, "127.0.0.1", "imap")))
        server.start()
        server.setUser("me@test.local", "me@test.local", "secret")
        client = MailClient(
            ServerConfig("127.0.0.1", server.imap.port, "127.0.0.1", server.smtp.port, "me@test.local", "secret",
                imapSecurity = Security.NONE, smtpSecurity = Security.NONE),
        )
    }

    @After fun stop() {
        client.close()
        server.stop()
    }

    private fun sendOne(subject: String = "Héllo") {
        val file = File.createTempFile("bijlage", ".txt").apply { writeText("inhoud van het bestand") }
        client.send(Outgoing("me@test.local", "Ik", "me@test.local", subject = subject, body = "Dag!", html = "<p>Dag!</p>", attachments = listOf(file)))
        assertTrue(server.waitForIncomingEmail(5000, 1))
    }

    @Test fun sendsAndReadsMailWithAttachment() {
        sendOne()
        val mail = client.fetch("INBOX", 20).single()
        assertEquals("Héllo", mail.subject)
        assertEquals("me@test.local", mail.fromAddress)
        assertEquals("Dag!", mail.body.trim())
        assertTrue(mail.html.contains("<p>"))
        val out = ByteArrayOutputStream()
        client.download("INBOX", mail.uid, mail.attachments.single().index, out)
        assertEquals("inhoud van het bestand", out.toString())
    }

    @Test fun flagsAndMovesBetweenFolders() {
        sendOne("flags")
        val uid = client.fetch("INBOX", 20).single().uid
        client.setSeen("INBOX", uid, true)
        client.setFlagged("INBOX", uid, true)
        val flagged = client.fetch("INBOX", 20).single()
        assertTrue(flagged.seen && flagged.flagged)

        assertTrue(client.createFolder("Archive"))
        assertEquals("archive", client.folders().first { it.name == "Archive" }.role)
        client.move("INBOX", uid, "Archive")
        assertTrue(client.fetch("INBOX", 20).isEmpty())
        assertEquals("flags", client.fetch("Archive", 20).single().subject)
    }

    @Test fun appendsToSentFolder() {
        client.createFolder("Sent")
        client.append("Sent", client.build(Outgoing("me@test.local", to = "a@b.nl", subject = "kopie", body = "x")))
        assertTrue(client.fetch("Sent", 5).single().seen)
    }

    @Test fun productionPortsAlwaysUseEncryption() {
        listOf(25, 143, 465, 587, 993).forEach { assertTrue(ServerConfig.forPorts(it) != Security.NONE) }
    }

    @Test fun pkceChallengeMatchesRfc7636() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", OAuth.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }
}
