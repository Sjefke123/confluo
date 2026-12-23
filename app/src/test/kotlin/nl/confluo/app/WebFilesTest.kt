package nl.confluo.app

import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import nl.confluo.app.ui.WebFiles
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class WebFilesTest {
    private val app = RuntimeEnvironment.getApplication()
    private val results = LinkedBlockingQueue<String>()
    private val files = WebFiles(app) { results += it }

    private fun part(id: Int, data: ByteArray, last: Boolean) = JSONObject().put("id", id).put("name", "foto.jpg").put("mime", "image/jpeg")
        .put("data", Base64.encodeToString(data, Base64.NO_WRAP)).put("last", last)

    @Test fun joinsThePartsOfARequestedFile() {
        val saved = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "1"), saved)
        val id = files.ask()
        files.part(part(id, byteArrayOf(1, 2, 3), false))
        files.part(part(id, byteArrayOf(4, 5), true))
        assertEquals("Opgeslagen in Downloads: foto.jpg", results.poll(5, TimeUnit.SECONDS))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), saved.toByteArray())
    }

    @Test fun aSiteCannotSaveWithoutBeingAsked() {
        files.part(part(1, byteArrayOf(1), true))
        assertNull(results.poll(300, TimeUnit.MILLISECONDS))
    }

    @Test fun reportsAFileThatThePageCannotRead() {
        files.part(JSONObject().put("id", files.ask()).put("failed", true))
        assertEquals("Opslaan is mislukt", results.poll(5, TimeUnit.SECONDS))
    }
}
