package app.alamos.agent.domain.turn

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoiceLevelTest {
    @Test
    fun `silence and an empty block have the level zero`() {
        assertEquals(0f, VoiceLevel.of(FloatArray(160)))
        assertEquals(0f, VoiceLevel.of(FloatArray(0)))
    }

    @Test
    fun `sound below the floor has the level zero`() {
        assertEquals(0f, VoiceLevel.of(FloatArray(160) { 0.001f }))
    }

    @Test
    fun `a loud voice has the level one`() {
        assertEquals(1f, VoiceLevel.of(FloatArray(160) { if (it % 2 == 0) 0.9f else -0.9f }))
    }

    @Test
    fun `the level grows with the loudness between the floor and the full level`() {
        val quiet = VoiceLevel.of(FloatArray(160) { 0.01f })
        val normal = VoiceLevel.of(FloatArray(160) { 0.05f })
        assertTrue(0f < quiet && quiet < normal && normal < 1f, "$quiet $normal")
    }

    @Test
    fun `the level is half at the middle of the range in decibels`() {
        val middle = Math.pow(10.0, (VoiceLevel.FLOOR_DB + VoiceLevel.FULL_DB) / 40.0).toFloat()
        assertEquals(0.5f, VoiceLevel.of(FloatArray(160) { middle * sqrt(1f) }), 0.001f)
    }
}
