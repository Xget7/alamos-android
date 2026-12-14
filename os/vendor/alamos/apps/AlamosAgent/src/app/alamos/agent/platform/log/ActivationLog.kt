package app.alamos.agent.platform.log

import android.os.SystemClock
import android.os.Trace
import android.util.Log
import app.alamos.agent.domain.wake.WakeActivation

object ActivationLog {
    const val TAG = "AlamosWake"
    private const val SLICE = "AlamosWake.detectionToFrame"

    fun detected(activation: WakeActivation) {
        Trace.beginAsyncSection(SLICE, cookie(activation.detectedAtNanos))
        if (activation.touched) {
            Log.i(TAG, "activation by touch")
            return
        }
        Log.i(
            TAG,
            "activation sample=${activation.sampleIndex}" +
                " captureToDetectionMs=${millis(activation.captureToDetectionNanos)}",
        )
    }

    fun frameCommitted(detectedAtNanos: Long, frameNanos: Long) {
        Trace.endAsyncSection(SLICE, cookie(detectedAtNanos))
        Log.i(TAG, "feedback frame detectionToFrameMs=${millis(frameNanos - detectedAtNanos)}")
    }

    fun recognizerLoaded(nanos: Long) {
        Log.i(TAG, "recognizer loaded loadMs=${millis(nanos)}")
    }

    fun transcribed(detectedAtNanos: Long, command: String, afterWakePhrase: Boolean) {
        Log.i(TAG, "transcript words=${words(command)} afterWakePhrase=$afterWakePhrase" +
            " detectionToTranscriptMs=${millis(since(detectedAtNanos))}")
    }

    fun noSpeech(detectedAtNanos: Long) {
        Log.i(TAG, "activation without speech detectionToEndMs=${millis(since(detectedAtNanos))}")
    }

    fun ignored(activation: WakeActivation) {
        Log.i(TAG, "activation ignored sample=${activation.sampleIndex}: a turn is in progress")
    }

    private fun since(nanos: Long) = SystemClock.elapsedRealtimeNanos() - nanos

    private fun words(text: String) = if (text.isEmpty()) 0 else text.split(' ').size

    private fun cookie(detectedAtNanos: Long) = detectedAtNanos.toInt()

    private fun millis(nanos: Long) = if (nanos < 0) "unknown" else "%.1f".format(nanos / 1e6)
}
