package app.alamos.task

import org.junit.Assert.assertEquals
import org.junit.Test

class GreetingTest {
    @Test
    fun `the day part follows the local hour`() {
        val expected = mapOf(
            0 to DayPart.EVENING, 4 to DayPart.EVENING, 5 to DayPart.MORNING, 11 to DayPart.MORNING,
            12 to DayPart.AFTERNOON, 17 to DayPart.AFTERNOON, 18 to DayPart.EVENING, 23 to DayPart.EVENING,
        )
        for ((hour, part) in expected) assertEquals(hour.toString(), part, dayPartOf(hour))
    }
}
