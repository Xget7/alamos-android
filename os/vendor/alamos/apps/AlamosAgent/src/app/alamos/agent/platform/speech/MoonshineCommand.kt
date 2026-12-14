package app.alamos.agent.platform.speech

import ai.moonshine.voice.JNI
import app.alamos.agent.domain.audio.Pcm
import java.io.File


internal class MoonshineCommand(directory: File) : AutoCloseable {
    private val model: Int
    private val stream: Int
    private var samplesSinceUpdate = 0

    init {
        JNI.ensureLibraryLoaded()
        model = checked(JNI.moonshineLoadTranscriberFromFiles(directory.path, JNI.MOONSHINE_MODEL_ARCH_MEDIUM_STREAMING, emptyArray()))
        try {
            stream = checked(JNI.moonshineCreateStream(model, 0))
            try {
                checked(JNI.moonshineStartStream(model, stream))
            } catch (failure: Throwable) {
                JNI.moonshineFreeStream(model, stream)
                throw failure
            }
        } catch (failure: Throwable) {
            JNI.moonshineFreeTranscriber(model)
            throw failure
        }
    }

    fun accept(samples: FloatArray) {
        checked(JNI.moonshineAddAudioToStream(model, stream, samples, Pcm.SAMPLE_RATE, 0))
        samplesSinceUpdate += samples.size
        if (samplesSinceUpdate >= Pcm.SAMPLE_RATE / 2) {
            JNI.moonshineTranscribeStream(model, stream, 0)
            samplesSinceUpdate = 0
        }
    }

    fun finish(): String {
        checked(JNI.moonshineStopStream(model, stream))
        val transcript = checkNotNull(JNI.moonshineTranscribeStream(model, stream, JNI.MOONSHINE_FLAG_FORCE_UPDATE))
        return transcript.lines.joinToString(" ") { it.text.trim() }.trim()
    }

    override fun close() {
        JNI.moonshineFreeStream(model, stream)
        JNI.moonshineFreeTranscriber(model)
    }

    private fun checked(code: Int): Int {
        check(code >= 0) { JNI.moonshineErrorToString(code) }
        return code
    }
}
