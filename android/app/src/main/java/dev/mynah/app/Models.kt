package dev.mynah.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

data class ModelSpec(
    val id: String,
    val title: String,
    val file: String,
    val repository: String,
    val revision: String,
    val bytes: Long,
    val sha256: String,
) {
    val url: String get() = "https://huggingface.co/$repository/resolve/$revision/$file"
    override fun toString(): String = "$title · ${bytes / 1_000_000} MB"
}

object ModelCatalog {
    val models = listOf(
        ModelSpec("parakeet", "Parakeet Ultra", "parakeet-ultra-Q8_0.gguf",
            "handy-computer/parakeet-ultra-gguf", "a1539be1b849ea7463b88343e5277b373d0c4ea9",
            740363168, "007a59761e9258779f189df396b50d12b83bb5b79e66df4b955c230d2f2a0a59"),
        ModelSpec("cohere-nano", "Cohere 2 Nano", "cohere-transcribe-2.0-nano-Q4_K_M.gguf",
            "handy-computer/cohere-transcribe-2.0-nano-gguf", "e964315c3683c5c767418452ccce0819f455ac11",
            334728224, "96685bb54510d43e6cd7c729d02931a232466721cc4de3cec5d5d4f3438bcf81"),
        ModelSpec("tiny", "Whisper tiny English · quick test", "ggml-tiny.en.bin",
            "ggerganov/whisper.cpp", "5359861c739e955e79d9a303bcbc70fb988958b1",
            77704715, "921e4cf8686fdd993dcd081a5da5b6c365bfde1162e72b08d75ac75289920b1f"),
        ModelSpec("whisper", "Whisper large-v3-turbo", "ggml-large-v3-turbo-q5_0.bin",
            "ggerganov/whisper.cpp", "5359861c739e955e79d9a303bcbc70fb988958b1",
            574041195, "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2"),
        ModelSpec("cohere", "Cohere 2 · high memory use", "cohere-transcribe-2.0-Q4_K_M.gguf",
            "handy-computer/cohere-transcribe-2.0-gguf", "c5ee570b152bafdede71a08da15a10526d889209",
            1404711296, "27ce7f9d9a69bf00353e8d69a17a4a79f070fad993a3e836ab76514589da8890"),
    )
}

sealed interface ModelState {
    data object Empty : ModelState
    data class Working(val message: String) : ModelState
    data class Ready(val model: ModelSpec) : ModelState
    data class Failed(val message: String) : ModelState
}

internal object NativeSpeech {
    init { System.loadLibrary("mynah") }
    external fun load(path: String)
    external fun transcribe(samples: FloatArray): ByteArray
    external fun unload()
}

class ModelManager(private val context: Context) {
    val state = ObservableState<ModelState>(ModelState.Empty)
    private val executor = Executors.newSingleThreadExecutor()
    private val preferences = context.getSharedPreferences("model", Context.MODE_PRIVATE)
    private val directory = File(context.filesDir, "models").apply { mkdirs() }
    var selected: ModelSpec
        get() = ModelCatalog.models.firstOrNull { it.id == preferences.getString("selected", null) }
            ?: ModelCatalog.models.first()
        set(model) { preferences.edit().putString("selected", model.id).apply() }

    fun file(model: ModelSpec): File = File(directory, model.file)
    fun installed(model: ModelSpec): Boolean = file(model).length() == model.bytes

    fun download(model: ModelSpec) {
        if (state.value is ModelState.Working) return
        state.set(ModelState.Working("Downloading $model. Keep Mynah open."))
        executor.execute {
            val result = runCatching {
                NativeSpeech.unload()
                val part = File(directory, "${model.file}.part")
                // Reclaim an interrupted attempt before checking the space for a fresh download.
                part.outputStream().close()
                check(directory.usableSpace > model.bytes + 100_000_000) { "Not enough storage for $model" }
                val digest = MessageDigest.getInstance("SHA-256")
                val connection = connect(URL(model.url))
                try {
                    check(connection.responseCode == HttpURLConnection.HTTP_OK) { "Model download failed. Try again." }
                    var total = 0L
                    var progress = -1
                    connection.inputStream.use { input ->
                        part.outputStream().buffered().use { output ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                check(total <= model.bytes) { "Model download exceeds expected size" }
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                                val percent = (total * 100 / model.bytes).toInt()
                                if (percent != progress) {
                                    progress = percent
                                    mainHandler.post { state.set(ModelState.Working("Downloading ${model.title}: $percent%")) }
                                }
                            }
                        }
                    }
                    check(total == model.bytes) { "Incomplete model download. Try again." }
                    val hash = digest.digest().joinToString("") { "%02x".format(it) }
                    check(hash == model.sha256) { "Model checksum mismatch. Try downloading again." }
                    check(part.renameTo(file(model))) { "Could not save model" }
                } finally {
                    connection.disconnect()
                }
            }
            result.onFailure { File(directory, "${model.file}.part").delete() }
            mainHandler.post {
                state.set(result.fold({ ModelState.Empty }, { ModelState.Failed(it.message ?: "Download failed") }))
            }
        }
    }

    fun load(model: ModelSpec, done: (Result<Unit>) -> Unit = {}) {
        if ((state.value as? ModelState.Ready)?.model == model) { done(Result.success(Unit)); return }
        if (state.value is ModelState.Working) {
            done(Result.failure(IllegalStateException("Wait for the current model operation")))
            return
        }
        if (!installed(model)) {
            done(Result.failure(IllegalStateException("Download the selected model in settings first")))
            return
        }
        state.set(ModelState.Working("Loading ${model.title}…"))
        executor.execute {
            val result = runCatching { NativeSpeech.load(file(model).absolutePath) }
            mainHandler.post {
                state.set(result.fold({ ModelState.Ready(model) }, { ModelState.Failed(it.message ?: "Model load failed") }))
                done(result)
            }
        }
    }

    fun unload() {
        if (state.value is ModelState.Working) return
        state.set(ModelState.Working("Unloading model…"))
        executor.execute {
            val result = runCatching { NativeSpeech.unload() }
            mainHandler.post {
                state.set(result.fold({ ModelState.Empty }, { ModelState.Failed(it.message ?: "Unload failed") }))
            }
        }
    }

    fun transcribe(samples: FloatArray, done: (Result<String>) -> Unit) {
        val ready = state.value as? ModelState.Ready
        if (ready == null) {
            done(Result.failure(IllegalStateException("Model is not ready")))
            return
        }
        state.set(ModelState.Working("Transcribing…"))
        executor.execute {
            val result = runCatching { NativeSpeech.transcribe(samples).toString(Charsets.UTF_8).trim() }
            mainHandler.post {
                state.set(ready)
                done(result)
            }
        }
    }

    private fun connect(initial: URL): HttpURLConnection {
        var url = initial
        repeat(8) {
            check(url.protocol == "https") { "Model downloads require HTTPS" }
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 30_000
                instanceFollowRedirects = false
            }
            if (connection.responseCode in listOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                check(location != null) { "Invalid model download redirect" }
                url = URL(url, location)
            } else return connection
        }
        error("Too many model download redirects")
    }
}
