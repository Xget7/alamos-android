package app.alamos.agent.platform.speech

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.alamos.agent.domain.audio.Pcm
import app.alamos.agent.domain.turn.CommandTurn
import app.alamos.agent.domain.turn.SpeechEndpoint
import app.alamos.agent.domain.turn.TurnStep
import app.alamos.agent.domain.turn.spokenCommand
import app.alamos.agent.domain.wake.WakeActivation
import app.alamos.agent.domain.wake.WakePhrase
import app.alamos.agent.platform.log.ActivationLog
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.Vad
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class CommandTranscriber(
    private val context: Context,
    private val levels: (Float) -> Unit,
    private val onStep: (turn: CommandTurn, step: TurnStep, text: String) -> Unit,
) {
    private val endpoint = object : ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, LinkedBlockingQueue(), { Thread(it, "AlamosEndpoint") },
    ) {
        override fun terminated() {
            speechDetector?.release()
            speechDetector = null
        }
    }
    private val recognition = ScheduledThreadPoolExecutor(1) { Thread(it, "AlamosCommand") }.apply {
        removeOnCancelPolicy = true
    }

    @Volatile
    private var active: CommandTurn? = null

    private var speechDetector: Vad? = null

    private var loadedModel: SpeechModel? = null
    private var recognizer: OfflineRecognizer? = null
    private var release: ScheduledFuture<*>? = null

    fun begin(activation: WakeActivation, phrase: WakePhrase, opened: (CommandTurn) -> Unit): CommandTurn? {
        if (active?.ended == false) return null
        val turn = CommandTurn(activation.detectedAtNanos, phrase.takeUnless { activation.touched }, levels)
        active = turn
        opened(turn)
        try {
            val selected = SpeechModels.selected(context)
            recognition.execute { guarded(turn) {
                if (!turn.ended) {
                    if (selected == SpeechModel.MOONSHINE) releaseRecognizer() else loaded(selected)
                }
            } }
            endpoint.execute { guarded(turn) {
                if (!turn.ended) {
                    val stream = if (selected == SpeechModel.MOONSHINE)
                        MoonshineCommand(SpeechModels.directory(context, selected)) else null
                    stream.use { listen(turn, selected, it) }
                }
            } }
        } catch (e: RejectedExecutionException) {
            turn.cancel()
            return null
        }
        return turn
    }

    fun releaseIdleModels() {
        try {
            recognition.execute { if (active?.ended != false) releaseRecognizer() }
        } catch (e: RejectedExecutionException) {
        }
    }

    fun shutdown() {
        endpoint.shutdown()
        recognition.execute(::releaseRecognizer)
        recognition.shutdown()
    }

    private fun listen(turn: CommandTurn, selected: SpeechModel, stream: MoonshineCommand?) {
        val detector = speechDetector ?: createSpeechDetector(context.assets).also { speechDetector = it }
        detector.reset()
        val first = turn.take()
        if (first == null) {
            turn.close()
            if (!turn.end()) return
            ActivationLog.noSpeech(turn.detectedAtNanos)
            onStep(turn, TurnStep.NO_SPEECH, "")
            return
        }
        val audio = if (stream == null) SampleBuffer(first) else null
        stream?.accept(first)
        val speech = SpeechEndpoint(NO_SPEECH_SAMPLES)
        while (true) {
            val samples = turn.take() ?: break
            audio?.append(samples)
            stream?.accept(samples)
            detector.acceptWaveform(samples)
            var segmentCompleted = false
            while (!detector.empty()) {
                detector.pop()
                segmentCompleted = true
            }
            if (!speech.heard(samples.size, segmentCompleted, detector.isSpeechDetected())) break
        }
        turn.close()
        if (turn.ended) return
        if (!speech.spoke) {
            if (!turn.end()) return
            ActivationLog.noSpeech(turn.detectedAtNanos)
            onStep(turn, TurnStep.NO_SPEECH, "")
            return
        }
        onStep(turn, TurnStep.TRANSCRIBING, "")
        if (stream != null) {
            confirm(turn, stream.finish())
        } else {
            val heard = checkNotNull(audio).copy()
            recognition.execute { guarded(turn) {
                if (!turn.ended) confirm(turn, transcribe(heard, selected))
            } }
        }
    }

    private fun confirm(turn: CommandTurn, transcript: String) {
        if (turn.ended) return
        val command = spokenCommand(transcript, turn.wakePhrase)
        if (!turn.end()) return
        ActivationLog.transcribed(turn.detectedAtNanos, command.text, command.afterWakePhrase)
        onStep(turn, command.step, command.text)
    }

    private fun transcribe(samples: FloatArray, selected: SpeechModel): String {
        val recognizer = loaded(selected)
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, Pcm.SAMPLE_RATE)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    private fun loaded(selected: SpeechModel): OfflineRecognizer {
        if (loadedModel != selected) releaseRecognizer()
        release?.cancel(false)
        release = recognition.schedule(::releaseRecognizer, IDLE_RELEASE_SECONDS, TimeUnit.SECONDS)
        recognizer?.let { return it }
        val startedAt = SystemClock.elapsedRealtimeNanos()
        return createCommandRecognizer(context, selected).also {
            loadedModel = selected
            recognizer = it
            ActivationLog.recognizerLoaded(SystemClock.elapsedRealtimeNanos() - startedAt)
        }
    }

    private fun releaseRecognizer() {
        release?.cancel(false)
        release = null
        recognizer?.release()
        recognizer = null
        loadedModel = null
    }

    private inline fun guarded(turn: CommandTurn, work: () -> Unit) {
        try {
            work()
        } catch (e: RuntimeException) {
            fail(turn, e)
        } catch (e: LinkageError) {
            fail(turn, e)
        }
    }

    private fun fail(turn: CommandTurn, cause: Throwable) {
        if (!turn.end()) return
        Log.e(ActivationLog.TAG, "Command not transcribed", cause)
        onStep(turn, TurnStep.FAILED, "")
    }

    private companion object {
        const val NO_SPEECH_SAMPLES = 3 * Pcm.SAMPLE_RATE

        const val IDLE_RELEASE_SECONDS = 60L
    }
}

private class SampleBuffer(first: FloatArray) {
    private var samples = first.copyOf(maxOf(first.size, 1) * 4)
    var size = first.size
        private set

    fun append(more: FloatArray) {
        if (size + more.size > samples.size) samples = samples.copyOf(2 * (size + more.size))
        more.copyInto(samples, size)
        size += more.size
    }

    fun copy(): FloatArray = samples.copyOf(size)
}
