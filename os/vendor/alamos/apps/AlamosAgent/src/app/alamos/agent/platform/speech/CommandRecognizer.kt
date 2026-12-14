package app.alamos.agent.platform.speech

import android.content.Context
import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import app.alamos.agent.domain.audio.Pcm
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

internal fun createCommandRecognizer(context: Context, selected: SpeechModel): OfflineRecognizer {
    val directory = SpeechModels.directory(context, selected)
    fun path(name: String) = directory.resolve(name).path
    val model = OfflineModelConfig(numThreads = RECOGNIZER_THREADS, provider = "cpu")
    when (selected) {
        SpeechModel.CANARY -> {
            model.canary = OfflineCanaryModelConfig(encoder = "asr/encoder.onnx", decoder = "asr/decoder.onnx",
                srcLang = "en", tgtLang = "en", usePnc = true)
            model.tokens = "asr/tokens.txt"
        }
        SpeechModel.WHISPER -> {
            model.whisper = OfflineWhisperModelConfig(encoder = path("small.en-encoder.int8.onnx"),
                decoder = path("small.en-decoder.int8.onnx"), language = "en", task = "transcribe")
            model.tokens = path("small.en-tokens.txt")
        }
        SpeechModel.PARAKEET_CTC -> {
            model.nemo = OfflineNemoEncDecCtcModelConfig(model = path("model.int8.onnx"))
            model.tokens = path("tokens.txt")
        }
        SpeechModel.PARAKEET_TDT -> {
            model.transducer = OfflineTransducerModelConfig(encoder = path("encoder.int8.onnx"),
                decoder = path("decoder.int8.onnx"), joiner = path("joiner.int8.onnx"))
            model.modelType = "nemo_transducer"
            model.tokens = path("tokens.txt")
        }
        SpeechModel.MOONSHINE -> error("Moonshine needs a live stream")
    }
    val assets = if (selected == SpeechModel.CANARY) context.assets else null
    return OfflineRecognizer(assets, OfflineRecognizerConfig(modelConfig = model))
}

internal fun createSpeechDetector(assets: AssetManager): Vad {
    val silero = SileroVadModelConfig(
        model = "asr/vad.onnx",
        threshold = 0.5f,
        minSilenceDuration = END_OF_SPEECH_SECONDS,
        minSpeechDuration = SHORTEST_COMMAND_SECONDS,
        windowSize = 512,
    )
    return Vad(
        assets,
        VadModelConfig(
            sileroVadModelConfig = silero,
            sampleRate = Pcm.SAMPLE_RATE,
            numThreads = 1,
            provider = "cpu",
        ),
    )
}

private const val END_OF_SPEECH_SECONDS = 0.8f

private const val SHORTEST_COMMAND_SECONDS = 0.25f

private const val RECOGNIZER_THREADS = 4
