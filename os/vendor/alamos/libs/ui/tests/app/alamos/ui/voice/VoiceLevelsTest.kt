package app.alamos.ui.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceLevelsTest {
    @Test
    fun `the bars are dots when the user says nothing`() {
        val levels = VoiceLevels()
        repeat(120) { levels.step(level = 0f, seconds = 1f / 60, moves = true) }
        for (i in 0 until levels.count) assertEquals(0f, levels.height(i), 0f)
    }

    @Test
    fun `the middle bars grow more than the end bars`() {
        val levels = VoiceLevels()
        assertEquals(1f, levels.envelope(levels.count / 2), 1e-4f)
        assertTrue(levels.envelope(0) < 0.1f)
        assertTrue(levels.envelope(levels.count - 1) < 0.1f)
        assertEquals(levels.envelope(2), levels.envelope(levels.count - 3), 1e-5f)
    }

    @Test
    fun `the bars stay inside the row at full voice`() {
        val levels = VoiceLevels()
        repeat(600) {
            levels.step(level = 4f, seconds = 1f / 60, moves = true)
            for (i in 0 until levels.count) assertTrue(levels.height(i) in 0f..1f)
        }
    }

    @Test
    fun `the bars rise fast and fall slowly`() {
        val levels = VoiceLevels()
        val middle = levels.count / 2
        levels.step(level = 1f, seconds = 0.05f, moves = false)
        val risen = levels.height(middle)
        levels.step(level = 0f, seconds = 0.05f, moves = false)
        val fallen = risen - levels.height(middle)
        assertTrue(risen > fallen)
    }

    @Test
    fun `rest makes all bars dots again`() {
        val levels = VoiceLevels()
        repeat(30) { levels.step(level = 1f, seconds = 1f / 60, moves = true) }
        levels.rest()
        for (i in 0 until levels.count) assertEquals(0f, levels.height(i), 0f)
    }
}
