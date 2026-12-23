package nl.confluo.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import nl.confluo.core.Inbox
import nl.confluo.core.Message
import nl.confluo.core.Prefs
import nl.confluo.core.Source
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class TestApp : ConfluoApp() {
    override fun onCreate() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(this)
        super.onCreate()
    }
}

/**
 * Starts the real activity on a simulated Android and walks through the screens.
 * The messages inserted here exist only inside this test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi", application = TestApp::class)
class AppSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/$name.png")
    }

    private fun await(text: String) = rule.waitUntil(10_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun click(text: String) {
        await(text)
        rule.onAllNodesWithText(text)[0].performClick()
    }

    private fun back() = rule.onNodeWithContentDescription("Terug").performClick()

    @Test fun walksThroughTheApp() {
        val context = rule.activity.applicationContext
        Prefs.get(context).update { it.copy(theme = "light", onboarded = false, animations = false, updateCheck = false) }
        await("Welkom bij Confluo")
        shot("01-welkom")
        rule.onNodeWithText("Later").performScrollTo().performClick()
        await("Niets te zien")
        shot("02-lege-inbox")

        runBlocking {
            val inbox = Inbox(context)
            val now = System.currentTimeMillis()
            inbox.add(Source.SMS, 0, "612345678", "Testcontact A", "+31612345678",
                Message(conversationId = 0, externalId = "1", sender = "Testcontact A", body = "Dit is een testbericht voor de schermtest.", time = now))
            inbox.add(Source.WHATSAPP, 0, "t2", "Testgroep", "com.whatsapp",
                Message(conversationId = 0, externalId = "2", sender = "Testcontact B", body = "Tweede testbericht.", time = now - 60_000), isGroup = true)
        }
        await("Testcontact A")
        shot("03-inbox")
        Prefs.get(context).update { it.copy(theme = "amoled") }
        shot("04-inbox-amoled")
        click("Testcontact A")
        await("Bericht via SMS")
        shot("05-chat")
        back()

        click("Apps")
        await("Uitloggen bij alle apps")
        shot("11-apps")
        org.robolectric.Shadows.shadowOf(rule.activity.application).grantPermissions(
            android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.CAMERA,
            android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.POST_NOTIFICATIONS,
        )
        click("Alles koppelen")
        await("1 van 5: log in bij WhatsApp")
        shot("14-koppelen")
        click("Volgende")
        await("2 van 5: log in bij Discord")
        repeat(4) { click("Overslaan") }
        await("Uitloggen bij alle apps")
        rule.runOnIdle { org.junit.Assert.assertFalse(rule.activity.webApps.toLink.any { it.name == "WHATSAPP" }) }
        click("WhatsApp")
        // A page without height is what showed as a white screen before. Robolectric's web view never measures
        // itself, so check the space it gets and that it is told to fill it.
        rule.waitUntil(10_000) {
            val space = rule.activity.webApps.sessions[nl.confluo.app.ui.WebService.WHATSAPP]?.container
            space != null && space.width > 600 && space.height > 1000 &&
                space.getChildAt(0).layoutParams.let { it.width == android.view.ViewGroup.LayoutParams.MATCH_PARENT && it.height == it.width }
        }
        shot("12-webapp")
        rule.runOnIdle {
            // Sites sometimes repeat a notification; it must arrive once.
            repeat(2) { rule.activity.webApps.received(nl.confluo.app.ui.WebService.DISCORD, "Testcontact C (#testkanaal)", "Derde testbericht") }
        }
        back()
        click("Inbox")
        await("Testcontact C")
        runBlocking {
            val store = nl.confluo.core.ConfluoDb.get(context).store()
            val chat = store.findConversation(Source.DISCORD, 0, "web:Testcontact C (#testkanaal)")!!
            org.junit.Assert.assertEquals(1, chat.unread)
            org.junit.Assert.assertTrue(chat.isGroup)
        }
        click("Testcontact C (#testkanaal)")
        await("Antwoorden of bellen in Discord")
        shot("13-chat-uit-app")
        back()

        // Blocking this chat must not send other Discord chats to spam, and reading in Discord clears the inbox.
        runBlocking {
            val store = nl.confluo.core.ConfluoDb.get(context).store()
            store.block(nl.confluo.core.Blocked(nl.confluo.core.Classifier.blockKey(Source.DISCORD, "web", "Testcontact C (#testkanaal)")))
            val added = Inbox(context).add(Source.DISCORD, 0, "web:Testcontact D", "Testcontact D", "web",
                Message(conversationId = 0, externalId = "d", sender = "Testcontact D", body = "Vierde testbericht", time = System.currentTimeMillis()))!!
            org.junit.Assert.assertFalse(added.conversation.spam)
            org.junit.Assert.assertEquals(1, added.conversation.unread)
            store.markAllRead(Source.DISCORD, "web")
            org.junit.Assert.assertEquals(0, store.getConversation(added.conversation.id)!!.unread)
            org.junit.Assert.assertEquals(1, store.findConversation(Source.WHATSAPP, 0, "t2")!!.unread)
        }

        click("Mail")
        await("Nog geen mailaccount")
        shot("06-mail")
        click("Account toevoegen")
        await("App-wachtwoord")
        shot("07-account-toevoegen")
        back()

        org.robolectric.Shadows.shadowOf(rule.activity.application).grantPermissions(android.Manifest.permission.READ_CONTACTS)
        click("Contacten")
        // The "new team" dialog is not exercised: a dialog with a text field never becomes idle under Robolectric.
        Prefs.get(context).update { it.copy(teams = it.teams + "Voetbal") }
        await("Voetbal")
        rule.onNodeWithText("Voetbal").performScrollTo().performClick()
        await("E-mail team (Bcc)")
        shot("10-team")
        click("Instellingen")
        await("Weergave")
        shot("08-instellingen")
        for ((entry, expected) in listOf(
            "Weergave" to "Accentkleur", "Privacy en beveiliging" to "App-vergrendeling", "Meldingen en synchronisatie" to "Stille uren",
            "AI-assistent" to "Model", "Back-up en export" to "Back-up maken", "Koppelingen en status" to "Meldingstoegang",
        )) {
            rule.onNodeWithText(entry).performScrollTo().performClick()
            await(expected)
            if (entry == "Koppelingen en status") shot("09-koppelingen")
            back()
        }
    }
}
