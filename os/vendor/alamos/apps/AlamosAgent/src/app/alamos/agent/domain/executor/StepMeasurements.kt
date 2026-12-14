package app.alamos.agent.domain.executor

internal class StepMeasurements(private val nanoTime: () -> Long, private val runStartedAt: Long) {
    private val startedAt = nanoTime()
    private var actionStarted: Long? = null
    private var verifyingSince: Long? = null
    private var actionNanos = 0L
    private var verifyNanos = 0L
    private var reads = 0
    private var readNanos = 0L
    private var imageReads = 0
    private var imageNanos = 0L

    fun startRead(): Long {
        reads++
        return nanoTime()
    }

    fun finishRead(started: Long) {
        readNanos += nanoTime() - started
    }

    fun startImageRead(): Long {
        imageReads++
        return nanoTime()
    }

    fun finishImageRead(started: Long) {
        imageNanos += nanoTime() - started
    }

    fun startAction() {
        val now = nanoTime()
        verifyingSince?.let { verifyNanos += now - it }
        verifyingSince = null
        actionStarted = now
    }

    fun startVerification() {
        val now = nanoTime()
        actionStarted?.let { actionNanos += now - it }
        actionStarted = null
        verifyingSince = now
    }

    fun snapshot(): StepTiming {
        val now = nanoTime()
        return StepTiming(
            (now - startedAt) / 1_000_000,
            (actionNanos + (actionStarted?.let { now - it } ?: 0)) / 1_000_000,
            (verifyNanos + (verifyingSince?.let { now - it } ?: 0)) / 1_000_000,
            reads, readNanos / 1_000_000, imageReads, imageNanos / 1_000_000,
            (startedAt - runStartedAt) / 1_000_000,
        )
    }
}
