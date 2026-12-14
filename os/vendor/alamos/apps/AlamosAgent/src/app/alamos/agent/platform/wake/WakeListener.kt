package app.alamos.agent.platform.wake

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.Process
import android.os.SystemClock
import android.util.Log
import app.alamos.agent.domain.audio.Pcm
import app.alamos.agent.domain.turn.CommandAudio
import app.alamos.agent.domain.wake.MicrophoneStop
import app.alamos.agent.domain.wake.SilenceWatch
import app.alamos.agent.domain.wake.WakeActivation
import app.alamos.agent.domain.wake.VoiceTouch
import app.alamos.agent.domain.wake.captureToDetectionNanos
import app.alamos.agent.platform.log.ActivationLog
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

class WakeListener(
    private val model: WakeModel,
    private val audioSource: Int,
    private val onActivation: (WakeActivation) -> CommandAudio?,
    private val onStopped: (MicrophoneStop) -> Unit,
) {
    @Volatile
    private var running = false
    private var thread: Thread? = null

    @Volatile
    private var activeRecord: AudioRecord? = null
    private var heardSound = false

    private val asked = AtomicReference<VoiceTouch?>()

    @Volatile
    var audioSession = AudioManager.AUDIO_SESSION_ID_GENERATE
        private set

    fun start() {
        check(thread == null) { "Already listening" }
        running = true
        thread = Thread(::capture, "AlamosWake").also { it.start() }
    }

    fun talk(request: VoiceTouch) {
        asked.set(request)
    }

    fun stop() {
        running = false
        try {
            activeRecord?.stop()
        } catch (e: IllegalStateException) {
        }
        thread = null
    }

    private fun capture() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val engine = try {
            WakeEngine(model)
        } catch (e: RuntimeException) {
            if (running) stopped(e.toString(), false)
            return
        } catch (e: LinkageError) {
            if (running) stopped(e.toString(), false)
            return
        }
        engine.use {
            val failure = try {
                readUntilStopped(it)
            } catch (e: SecurityException) {
                if (running) stopped(e.toString(), false)
                return
            } catch (e: RuntimeException) {
                e.toString()
            }
            if (running && failure != null) stopped(failure, true)
        }
    }

    private fun stopped(reason: String, retryable: Boolean) =
        onStopped(MicrophoneStop(reason, retryable, heardSound, audioSession))

    private fun readUntilStopped(engine: WakeEngine): String? {
        val chunk = ByteBuffer.allocateDirect(CHUNK_SAMPLES * 2).order(ByteOrder.nativeOrder())
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBytes = AudioRecord.getMinBufferSize(Pcm.SAMPLE_RATE, channel, encoding)
        if (minBytes <= 0) return "Unsupported wake microphone format ($minBytes)"
        val record = AudioRecord(audioSource, Pcm.SAMPLE_RATE, channel, encoding,
            maxOf(minBytes, BUFFER_CHUNKS * chunk.capacity()))
        val preRoll = ByteBuffer.allocateDirect(WakeEngine.PRE_ROLL_SAMPLES * 2)
            .order(ByteOrder.nativeOrder())
        val timestamp = AudioTimestamp()
        var command: CommandAudio? = null
        val silence = SilenceWatch(SILENCE_LIMIT_SAMPLES)
        try {
            audioSession = record.audioSessionId
            if (!running) return null
            record.startRecording()
            activeRecord = record
            if (!running) return null
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                return "The microphone stream did not start"
            }
            val sourceName = if (audioSource == MediaRecorder.AudioSource.HOTWORD) "HOTWORD" else "VOICE_RECOGNITION"
            Log.i(ActivationLog.TAG, "Listening for \"${model.wakeWord}\" source=$sourceName" +
                " cutoff=${model.probabilityCutoff} window=${model.slidingWindowSize}" +
                " verifier=${model.verifier?.threshold ?: "none"}")
            while (running) {
                val read = record.read(chunk, chunk.capacity())
                if (!running) return null
                if (read <= 0 || read % 2 != 0) return "Microphone read returned $read"

                if (command?.accept(chunk, read / 2) == false) command = null
                silence.heard(chunk, read)
                heardSound = silence.heardSound
                if (command == null && silence.limitReached) {
                    return "The microphone gave only digital silence for $SILENCE_LIMIT_SECONDS s after sound"
                }
                val sampleIndex = engine.feed(chunk, read / 2)
                if (command != null) continue
                if (sampleIndex == WakeEngine.NO_ACTIVATION && asked.get() == null) continue
                val request = asked.getAndSet(null)
                val detectedAt = SystemClock.elapsedRealtimeNanos()
                val activation = if (request != null) {
                    WakeActivation.touch(detectedAt, request)
                } else {
                    WakeActivation(sampleIndex, detectedAt, captureToDetection(record, timestamp, sampleIndex, detectedAt))
                }
                command = onActivation(activation)
                if (!activation.touched) command?.buffered(preRoll, engine.copyPreRoll(preRoll))
            }
            return null
        } finally {
            command?.interrupted()
            activeRecord = null
            record.release()
        }
    }

    private fun captureToDetection(
        record: AudioRecord,
        timestamp: AudioTimestamp,
        sampleIndex: Long,
        detectedAtNanos: Long,
    ): Long {
        val status = record.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_BOOTTIME)
        if (status != AudioRecord.SUCCESS) return -1
        return captureToDetectionNanos(
            timestamp.framePosition, timestamp.nanoTime, sampleIndex, detectedAtNanos, Pcm.SAMPLE_RATE,
        )
    }

    private companion object {
        const val CHUNK_SAMPLES = Pcm.SAMPLE_RATE / 100
        const val BUFFER_CHUNKS = 20
        const val SILENCE_LIMIT_SECONDS = 3
        const val SILENCE_LIMIT_SAMPLES = SILENCE_LIMIT_SECONDS * Pcm.SAMPLE_RATE
    }
}
