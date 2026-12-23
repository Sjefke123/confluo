package nl.confluo.app.ui

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.concurrent.Executors

/** A safe file name for something a site offers to save. */
fun safeFileName(name: String, mime: String, now: Long = System.currentTimeMillis()): String {
    val clean = name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().trimStart('.').takeLast(120)
    if (clean.isNotBlank()) return clean
    val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime.substringBefore(';'))
    return "confluo-$now" + if (extension != null) ".$extension" else ""
}

/**
 * Saves files that exist only inside a page, which is how WhatsApp offers photos and documents. The page sends them in
 * parts, and only after the user tapped download: parts with an unknown number are ignored.
 */
class WebFiles(private val context: Context, private val done: (String) -> Unit) {
    private class Target(val out: OutputStream, val uri: Uri?, val file: File?, val name: String)

    private val asked = HashSet<Int>()
    private val open = HashMap<Int, Target>()
    private val io = Executors.newSingleThreadExecutor()
    private var last = 0

    /** Returns the number that the page must send along with the file. */
    fun ask(): Int = synchronized(asked) { (++last).also { asked += it } }

    fun part(json: JSONObject) {
        val id = json.optInt("id")
        if (synchronized(asked) { id !in asked }) return
        io.execute {
            try {
                if (json.optBoolean("failed")) error("The page could not read the file")
                val target = open.getOrPut(id) { create(safeFileName(json.optString("name"), json.optString("mime")), json.optString("mime")) }
                target.out.write(Base64.decode(json.optString("data"), Base64.DEFAULT))
                if (json.optBoolean("last")) {
                    target.out.close()
                    target.uri?.let { context.contentResolver.update(it, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) }
                    forget(id)
                    done("Opgeslagen in Downloads: ${target.name}")
                }
            } catch (_: Exception) {
                open[id]?.let(::discard)
                forget(id)
                done("Opslaan is mislukt")
            }
        }
    }

    fun close() {
        synchronized(asked) { asked.clear() }
        io.execute {
            open.values.forEach(::discard)
            open.clear()
        }
        io.shutdown()
    }

    private fun forget(id: Int) {
        open.remove(id)
        synchronized(asked) { asked.remove(id) }
    }

    private fun discard(target: Target) {
        runCatching { target.out.close() }
        runCatching { target.uri?.let { context.contentResolver.delete(it, null, null) } }
        target.file?.delete()
    }

    private fun create(name: String, mime: String): Target {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                if (mime.isNotBlank()) put(MediaStore.Downloads.MIME_TYPE, mime.substringBefore(';'))
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("No storage")
            return Target(context.contentResolver.openOutputStream(uri) ?: error("No storage"), uri, null, name)
        }
        val file = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), name)
        return Target(file.outputStream(), null, file, name)
    }
}
