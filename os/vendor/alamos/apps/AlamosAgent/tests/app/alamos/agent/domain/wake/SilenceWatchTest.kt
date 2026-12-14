package app.alamos.agent.domain.wake

import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SilenceWatchTest {
    private fun chunk(samples: Int, loudAt: Int? = null): ByteBuffer =
        ByteBuffer.allocateDirect(samples * 2).also { if (loudAt != null) it.put(loudAt, 1) }

    @Test
    fun `zero samples after sound reach the limit`() {
        val watch = SilenceWatch(limitSamples = 30)
        watch.heard(chunk(10, loudAt = 3), 20)
        watch.heard(chunk(10), 20)
        watch.heard(chunk(10), 20)
        assertFalse(watch.limitReached)
        watch.heard(chunk(10), 20)
        assertTrue(watch.limitReached)
    }

    @Test
    fun `a stream that never gave sound does not reach the limit`() {
        val watch = SilenceWatch(limitSamples = 30)
        repeat(5) { watch.heard(chunk(10), 20) }
        assertFalse(watch.heardSound)
        assertFalse(watch.limitReached)
        watch.heard(chunk(10, loudAt = 3), 20)
        assertTrue(watch.heardSound)
    }

    @Test
    fun `one byte that is not zero starts the count again`() {
        for (loudAt in listOf(0, 7, 8, 17, 19)) {
            val watch = SilenceWatch(limitSamples = 20)
            watch.heard(chunk(10), 20)
            watch.heard(chunk(10, loudAt), 20)
            assertFalse(watch.limitReached, "byte $loudAt")
            watch.heard(chunk(10), 20)
            assertFalse(watch.limitReached, "byte $loudAt")
        }
    }

    @Test
    fun `bytes after the read count are ignored`() {
        val watch = SilenceWatch(limitSamples = 5)
        watch.heard(chunk(10, loudAt = 3), 20)
        watch.heard(chunk(10, loudAt = 12), 10)
        assertTrue(watch.limitReached)
    }

    @Test
    fun `the capture delay is the detection time minus the time the sample was captured`() {
        val nanos = captureToDetectionNanos(
            anchorFrame = 16_000, anchorNanos = 5_000_000_000, sampleIndex = 24_000,
            detectedAtNanos = 5_620_000_000, sampleRate = 16_000,
        )
        assertEquals(120_000_000L, nanos)
    }
}
