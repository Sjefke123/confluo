package nl.confluo.app

import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UpdaterTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val content = ByteArray(300_000) { (it % 251).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
    private lateinit var server: ServerSocket

    @Before fun start() {
        server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                socket.use {
                    val lines = it.getInputStream().bufferedReader()
                    val found = lines.readLine().orEmpty().startsWith("GET /app.apk ")
                    while (!lines.readLine().isNullOrEmpty()) Unit
                    val body = if (found) content else ByteArray(0)
                    val out = it.getOutputStream()
                    out.write("HTTP/1.1 ${if (found) "200 OK" else "404 Not Found"}\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(body)
                    out.flush()
                }
            }
        }
    }

    @After fun stop() = server.close()

    private fun release(sha: String, path: String = "app.apk") = Release(99, "9.9", "http://127.0.0.1:${server.localPort}/$path", sha)

    @Test fun downloadsTheExactFileAndReportsProgress() {
        val file = File(context.cacheDir, "t.apk")
        val seen = mutableListOf<Int>()
        Updater.download(release(hash), file) { seen += it }
        assertArrayEquals(content, file.readBytes())
        assertEquals(100, seen.last())
    }

    @Test fun refusesAFileWithAnotherChecksum() {
        assertThrows(Updater.DamagedDownload::class.java) { Updater.download(release("0".repeat(64)), File(context.cacheDir, "t.apk")) {} }
    }

    @Test fun damagedOrMissingUpdateIsNeverInstalled() {
        for (bad in listOf(release("0".repeat(64)), release(hash, "missing.apk"))) {
            Updater.downloadAndInstall(context, bad)
            assertEquals(bad, (Updater.state.value as UpdateState.Failed).release)
            assertTrue(context.packageManager.packageInstaller.mySessions.isEmpty())
        }
    }

    @Test fun goodUpdateIsHandedToAndroid() {
        Updater.downloadAndInstall(context, release(hash))
        assertEquals(UpdateState.Installing, Updater.state.value)
        assertEquals(1, context.packageManager.packageInstaller.allSessions.size)
        Updater.onResult(context, PackageInstaller.STATUS_FAILURE_ABORTED, null)
        assertTrue((Updater.state.value as UpdateState.Failed).release != null)
    }

    @Test fun publishedVersionFileIsComplete() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "releases/version.json") }.first { it.exists() }
        for (full in listOf(true, false)) {
            val release = Updater.parse(file.readText(), full)
            val apk = File(file.parentFile, release.url.substringAfterLast('/'))
            assertEquals(release.sha256, MessageDigest.getInstance("SHA-256").digest(apk.readBytes()).joinToString("") { "%02x".format(it) })
        }
    }
}
