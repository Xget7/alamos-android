package app.alamos.task

import org.junit.Assert.assertEquals
import org.junit.Test

class LevelTrailTest {
    @Test
    fun `each sample keeps the loudest level of its time and the newest sample has age zero`() {
        val trail = LevelTrail(capacity = 4, sampleSeconds = 0.1f)
        trail.step(0.2f, 0.04f)
        trail.step(0.9f, 0.04f)
        assertEquals(0f, trail.level(0), 0f)
        trail.step(0.1f, 0.04f)
        assertEquals(0.9f, trail.level(0), 0f)
        trail.step(0.3f, 0.1f)
        assertEquals(0.3f, trail.level(0), 0f)
        assertEquals(0.9f, trail.level(1), 0f)
    }

    @Test
    fun `the trail forgets the oldest sample and rest clears it`() {
        val trail = LevelTrail(capacity = 2, sampleSeconds = 0.1f)
        for (level in listOf(0.2f, 0.4f, 0.6f)) trail.step(level, 0.1f)
        assertEquals(0.6f, trail.level(0), 0f)
        assertEquals(0.4f, trail.level(1), 0f)
        assertEquals(0f, trail.level(2), 0f)
        trail.rest()
        assertEquals(0f, trail.level(0), 0f)
        assertEquals(0f, trail.phase, 0f)
    }

    @Test
    fun `a long gap fills no more than the capacity and a level stays in range`() {
        val trail = LevelTrail(capacity = 3, sampleSeconds = 0.1f)
        trail.step(7f, 60f)
        assertEquals(1f, trail.level(0), 0f)
        assertEquals(1f, trail.level(2), 0f)
        assertEquals(0f, trail.phase, 0f)
    }
}
