package nl.confluo.app

import nl.confluo.app.ui.WebService
import org.junit.Assert.assertTrue
import org.junit.Test

class WebServiceTest {
    @Test fun signInPagesUseHttps() = WebService.entries.forEach { assertTrue(it.label, it.url.startsWith("https://")) }
}
