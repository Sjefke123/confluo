package nl.confluo.app

import nl.confluo.app.ui.WebService
import nl.confluo.app.ui.desktopUserAgent
import nl.confluo.app.ui.unreadInTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class WebServiceTest {
    @Test fun servicesOwnTheirOwnHttpsPage() = WebService.entries.forEach { assertTrue(it.label, it.owns(it.url)) }

    @Test fun lookalikeAndPlainHttpSitesAreNotTrusted() {
        listOf("https://web.whatsapp.com.evil.top/", "https://notwhatsapp.com/", "http://web.whatsapp.com/", "https://evil.top/#whatsapp.com")
            .forEach { assertFalse(it, WebService.WHATSAPP.owns(it)) }
    }

    @Test fun unreadNumberComesFromTheTitle() {
        assertEquals(3, unreadInTitle("(3) WhatsApp"))
        assertEquals(0, unreadInTitle("WhatsApp"))
        assertEquals(0, unreadInTitle(null))
    }

    @Test fun desktopVersionKeepsTheRealEngineVersion() {
        val agent = desktopUserAgent("Mozilla/5.0 (Linux; Android 16; wv) AppleWebKit/537.36 Version/4.0 Chrome/143.0.1.2 Mobile Safari/537.36")
        assertTrue(agent, "Chrome/143.0.0.0" in agent && "Mobile" !in agent && "Android" !in agent)
    }

    @Test fun fileNamesFromSitesCannotLeaveTheFolder() {
        assertEquals("_.._etc_x.pdf", nl.confluo.app.ui.safeFileName("../../etc/x.pdf".removePrefix("..").let { "..$it" }, "application/pdf").takeLast(13))
        assertFalse("/" in nl.confluo.app.ui.safeFileName("/a/b\\c.txt", ""))
        assertEquals("confluo-5", nl.confluo.app.ui.safeFileName("  ", "", 5))
    }
}
