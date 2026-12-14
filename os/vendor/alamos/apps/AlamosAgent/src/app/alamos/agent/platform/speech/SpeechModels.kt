package app.alamos.agent.platform.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

internal enum class SpeechModel(val key: String, val title: String) {
    CANARY("canary", "Canary 180M"),
    WHISPER("whisper", "Whisper small.en"),
    PARAKEET_TDT("parakeet-tdt", "Parakeet 110M · TDT"),
    PARAKEET_CTC("parakeet-ctc", "Parakeet 110M · CTC"),
    MOONSHINE("moonshine", "Moonshine Medium Streaming"),
}

internal object SpeechModels {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    var downloading: SpeechModel? = null
        private set
    var status = ""
        private set

    fun directory(context: Context, model: SpeechModel) = File(context.noBackupFilesDir, "speech-v1/${model.key}")

    private fun preferences(context: Context) = context.getSharedPreferences("speech", Context.MODE_PRIVATE)

    fun compactWake(context: Context) = preferences(context).getBoolean("compact_wake", true)

    fun setCompactWake(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean("compact_wake", enabled).apply()
    }

    fun selected(context: Context): SpeechModel {
        val key = preferences(context).getString("model", "")
        return SpeechModel.entries.firstOrNull { it.key == key && available(context, it) } ?: SpeechModel.CANARY
    }

    fun available(context: Context, model: SpeechModel) =
        model == SpeechModel.CANARY || directory(context, model).isDirectory

    fun observe(listener: () -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    private fun notifyChanged() = listeners.toList().forEach { it() }

    fun select(context: Context, model: SpeechModel) {
        if (downloading != null) return
        val app = context.applicationContext
        if (available(app, model)) {
            preferences(app).edit().putString("model", model.key).apply()
            status = ""
            notifyChanged()
            return
        }
        downloading = model
        status = "Downloading ${model.title}…"
        notifyChanged()
        worker.execute {
            val error = runCatching { download(app, model) }.exceptionOrNull()
            main.post {
                downloading = null
                status = if (error == null) "" else "Download failed. ${error.localizedMessage.orEmpty()} Tap the model to retry."
                if (error == null) preferences(app).edit().putString("model", model.key).apply()
                notifyChanged()
            }
        }
    }

    private fun download(context: Context, model: SpeechModel) {
        val entry = context.assets.open("speech-models.json").bufferedReader().use {
            JSONObject(it.readText()).getJSONObject(model.key)
        }
        val destination = directory(context, model)
        val staging = File(destination.parentFile, ".${model.key}.part")
        staging.deleteRecursively()
        check(staging.mkdirs()) { "Cannot create model storage." }
        try {
            val files = entry.getJSONArray("files")
            val expected = (0 until files.length()).sumOf { files.getJSONObject(it).getLong("bytes") }
            if (staging.usableSpace < expected) throw IOException("There is not enough storage.")
            var received = 0L
            var percent = -1
            for (i in 0 until files.length()) {
                val file = files.getJSONObject(i)
                val name = file.getString("name")
                val target = File(staging, name)
                val size = file.getLong("bytes")
                val digest = MessageDigest.getInstance("SHA-256")
                val connection = URL("${entry.getString("url")}/$name").openConnection() as javax.net.ssl.HttpsURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                try {
                    connection.inputStream.use { source ->
                        target.outputStream().use { sink ->
                            val buffer = ByteArray(65536)
                            var count = 0L
                            while (true) {
                                val n = source.read(buffer)
                                if (n < 0) break
                                count += n
                                if (count > size) throw IOException("Unexpected model size.")
                                sink.write(buffer, 0, n)
                                digest.update(buffer, 0, n)
                                received += n
                                val progress = (100 * received / expected).toInt()
                                if (progress != percent) {
                                    percent = progress
                                    main.post { status = "Downloading ${model.title} · $progress%"; notifyChanged() }
                                }
                            }
                            if (count != size) throw IOException("Incomplete model download.")
                        }
                    }
                } finally {
                    connection.disconnect()
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                if (hash != file.getString("sha256")) throw IOException("Model verification failed.")
            }
            if (!staging.renameTo(destination)) throw IOException("Cannot save model.")
        } finally {
            staging.deleteRecursively()
        }
    }
}
