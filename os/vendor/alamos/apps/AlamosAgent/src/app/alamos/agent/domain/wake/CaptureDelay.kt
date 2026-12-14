package app.alamos.agent.domain.wake

fun captureToDetectionNanos(
    anchorFrame: Long,
    anchorNanos: Long,
    sampleIndex: Long,
    detectedAtNanos: Long,
    sampleRate: Int,
): Long {
    val capturedAt = anchorNanos + (sampleIndex - anchorFrame) * 1_000_000_000L / sampleRate
    return detectedAtNanos - capturedAt
}
