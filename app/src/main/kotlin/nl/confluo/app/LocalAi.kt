package nl.confluo.app

import android.app.ActivityManager
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.confluo.ai.Assistant
import nl.confluo.ai.Task
import java.io.File
import java.security.MessageDigest

/** [ramGb] is the phone memory below which the model is likely to be too heavy. */
data class LocalModel(val id: String, val label: String, val note: String, val url: String, val bytes: Long, val sha256: String, val ramGb: Int)

sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val percent: Int) : ModelState
    data object Unchecked : ModelState
    data object Ready : ModelState
}

/** Runs a language model on the phone itself. Only the model file is downloaded; message text never leaves the device. */
class LocalAi(private val context: Context) {
    private val downloads = context.getSystemService(DownloadManager::class.java)
    private val state = context.getSharedPreferences("localai", Context.MODE_PRIVATE)

    val supported get() = Build.SUPPORTED_64_BIT_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
    val ramGb: Int
        get() = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            .let { Math.round(it.totalMem / 1e9).toInt() }

    private fun file(model: LocalModel) = File(File(context.getExternalFilesDir(null), "models"), "${model.id}.litertlm")

    fun state(model: LocalModel): ModelState {
        val file = file(model)
        val id = state.getLong("download.${model.id}", -1)
        if (id >= 0) downloads.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (c.moveToFirst()) when (c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                DownloadManager.STATUS_SUCCESSFUL -> Unit
                DownloadManager.STATUS_FAILED -> return ModelState.Missing
                else -> return ModelState.Downloading((c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)) * 100 / model.bytes).toInt().coerceIn(0, 100))
            }
        }
        return when {
            file.length() != model.bytes -> ModelState.Missing
            state.getBoolean("verified.${model.id}", false) -> ModelState.Ready
            else -> ModelState.Unchecked
        }
    }

    /** Android's own download service does the work, so it continues in the background and resumes by itself. */
    fun download(model: LocalModel, wifiOnly: Boolean) {
        delete(model)
        val target = file(model)
        target.parentFile?.mkdirs()
        check((target.parentFile?.usableSpace ?: 0) > model.bytes + 500_000_000) { "Te weinig vrije opslag voor dit model" }
        val request = DownloadManager.Request(Uri.parse(model.url))
            .setTitle("Confluo AI: ${model.label}")
            .setDestinationUri(Uri.fromFile(target))
            .setAllowedOverMetered(!wifiOnly)
        state.edit().putLong("download.${model.id}", downloads.enqueue(request)).apply()
    }

    fun delete(model: LocalModel) {
        state.getLong("download.${model.id}", -1).takeIf { it >= 0 }?.let { downloads.remove(it) }
        file(model).delete()
        state.edit().remove("download.${model.id}").remove("verified.${model.id}").apply()
    }

    /** Compares the file with the published checksum, so a damaged or swapped model is never loaded. */
    suspend fun verify(model: LocalModel) = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        file(model).inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != model.sha256) {
            delete(model)
            error("Het gedownloade model is beschadigd en verwijderd. Download het opnieuw.")
        }
        state.edit().putBoolean("verified.${model.id}", true).apply()
    }

    suspend fun run(model: LocalModel, task: Task, content: String): String = busy.withLock {
        check(supported) { "Lokale AI werkt niet op deze processor" }
        if (state(model) == ModelState.Unchecked) verify(model)
        check(state(model) == ModelState.Ready) { "Download eerst het model bij Instellingen › AI" }
        withContext(Dispatchers.Default) {
            val config = EngineConfig(modelPath = file(model).path, backend = Backend.CPU(), maxNumTokens = 4096, cacheDir = context.cacheDir.path)
            // Loaded per request, so the memory is free again afterwards.
            Engine(config).use { engine ->
                engine.initialize()
                val chat = ConversationConfig(
                    systemInstruction = Contents.of(Assistant.SYSTEM),
                    samplerConfig = SamplerConfig(topK = 20, topP = 0.8, temperature = 0.3),
                )
                engine.createConversation(chat).use { conversation ->
                    val reply = conversation.sendMessage(Assistant.prompt(task, Assistant.shorten(content)), mapOf("enable_thinking" to false))
                    val text = reply.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                    Assistant.answerOnly(text).ifEmpty { error("Het model gaf geen antwoord. Probeer het opnieuw of kies een groter model.") }
                }
            }
        }
    }

    companion object {
        private val busy = Mutex()
        private const val HUB = "https://huggingface.co/litert-community"

        /** All Apache 2.0 and downloadable without an account. Pinned to a revision, so the checksum stays valid. */
        val models = listOf(
            LocalModel(
                "qwen3-0.6b", "Mini · Qwen3 0.6B", "Snelst, maar maakt veel fouten in het Nederlands",
                "$HUB/Qwen3-0.6B/resolve/8d42ab5f1db14cad987fac57aeb17d070f9e180d/Qwen3-0.6B.litertlm",
                613_722_264, "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108", 4,
            ),
            LocalModel(
                "qwen2.5-1.5b", "Klein · Qwen2.5 1.5B", "Redelijk voor korte teksten",
                "$HUB/Qwen2.5-1.5B-Instruct/resolve/60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
                1_597_922_856, "c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e", 6,
            ),
            LocalModel(
                "gemma4-e2b", "Middel · Gemma 4 E2B", "Aanbevolen: goed Nederlands en vlot",
                "$HUB/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm",
                2_481_831_936, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", 8,
            ),
            LocalModel(
                "gemma4-e4b", "Groot · Gemma 4 E4B", "Beste antwoorden, langzamer",
                "$HUB/gemma-4-E4B-it-litert-lm/resolve/b36a48015f01c40eb6f973fc4dd3b7e67d1f734e/gemma-4-E4B-it.litertlm",
                3_486_040_064, "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d", 12,
            ),
        )
    }
}
