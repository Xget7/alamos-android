package app.alamos.agent.domain.wake

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class WakeSettingsTest {
    private val detector = DetectorManifest("micro", 2, "Hey Alamos", "hey_alamos.tflite", 10, 0.97f, 5)
    private val verifier = VerifierManifest("alamos-verifier", 1, "verifier.onnx", 0.23f, 0.5f, 3)

    @Test
    fun `the detector alone uses its own cutoff and window`() {
        val settings = WakeSettings.from(detector, null)
        assertEquals(0.97f, settings.probabilityCutoff)
        assertEquals(5, settings.slidingWindowSize)
        assertNull(settings.verifierModel)
    }

    @Test
    fun `a verifier replaces the detector cutoff and window and adds its threshold`() {
        val settings = WakeSettings.from(detector, verifier)
        assertEquals(0.5f, settings.probabilityCutoff)
        assertEquals(3, settings.slidingWindowSize)
        assertEquals("verifier.onnx", settings.verifierModel)
        assertEquals(0.23f, settings.verifierThreshold)
        assertEquals("Hey Alamos", settings.wakeWord)
        assertEquals("hey_alamos.tflite", settings.model)
        assertEquals(10, settings.featureStepMs)
    }

    @Test
    fun `a detector manifest that is not micro v2 is refused`() {
        assertFailsWith<IllegalStateException> { WakeSettings.from(detector.copy(version = 1), null) }
        assertFailsWith<IllegalStateException> { WakeSettings.from(detector.copy(type = "other"), null) }
    }

    @Test
    fun `a verifier manifest that is not alamos-verifier v1 is refused`() {
        assertFailsWith<IllegalStateException> { WakeSettings.from(detector, verifier.copy(version = 2)) }
        assertFailsWith<IllegalStateException> { WakeSettings.from(detector, verifier.copy(type = "micro")) }
    }
}
