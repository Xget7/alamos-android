package app.alamos.agent.platform.wake

import app.alamos.agent.domain.audio.Pcm
import java.io.Closeable
import java.nio.ByteBuffer

class WakeEngine(model: WakeModel) : Closeable {
    private var handle: Long

    init {
        if (model.verifier != null) System.loadLibrary("onnxruntime")
        handle = nativeCreate(
            model.bytes,
            model.featureStepMs,
            model.probabilityCutoff,
            model.slidingWindowSize,
            COOLDOWN_MS,
            PRE_ROLL_MS,
            model.verifier?.bytes,
            model.verifier?.threshold ?: 0f,
        )
        check(handle != 0L) {
            "The wake model, its manifest settings or the verifier were rejected"
        }
    }

    fun feed(pcm: ByteBuffer, sampleCount: Int): Long = nativeFeed(handle, pcm, sampleCount)

    fun copyPreRoll(out: ByteBuffer): Int = nativeCopyPreRoll(handle, out)

    override fun close() {
        nativeDestroy(handle)
        handle = 0
    }

    companion object {
        const val NO_ACTIVATION = -1L

        private const val PRE_ROLL_MS = 2_000
        const val PRE_ROLL_SAMPLES = PRE_ROLL_MS * Pcm.SAMPLE_RATE / 1_000

        private const val COOLDOWN_MS = 1_500

        init {
            System.loadLibrary("alamos_wake_jni")
        }

        @JvmStatic
        private external fun nativeCreate(
            model: ByteBuffer,
            featureStepMs: Int,
            probabilityCutoff: Float,
            slidingWindowSize: Int,
            cooldownMs: Int,
            preRollMs: Int,
            verifierModel: ByteBuffer?,
            verifierThreshold: Float,
        ): Long

        @JvmStatic
        private external fun nativeDestroy(handle: Long)

        @JvmStatic
        private external fun nativeCopyPreRoll(handle: Long, out: ByteBuffer): Int

        @JvmStatic
        private external fun nativeFeed(handle: Long, pcm: ByteBuffer, sampleCount: Int): Long
    }
}
