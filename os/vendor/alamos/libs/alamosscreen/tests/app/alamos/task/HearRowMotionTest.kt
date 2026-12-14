package app.alamos.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HearRowMotionTest {
    @Test
    fun `the text field shows at the start and the hearing row shows at the end`() {
        assertEquals(1f, HearRowMotion.text(0f), 0f)
        assertEquals(0f, HearRowMotion.text(HearRowMotion.TOTAL_MS), 0f)
        for (i in 0 until HearRowMotion.PARTS) {
            assertEquals(0f, HearRowMotion.part(0f, i), 0f)
            assertEquals(1f, HearRowMotion.part(HearRowMotion.TOTAL_MS, i), 0f)
        }
    }

    @Test
    fun `the parts of the row come in one after the other`() {
        var at = 0f
        while (at <= HearRowMotion.TOTAL_MS) {
            for (i in 1 until HearRowMotion.PARTS) assertTrue(HearRowMotion.part(at, i - 1) >= HearRowMotion.part(at, i))
            at += 5f
        }
    }

    @Test
    fun `the row starts to come in before the text field is gone`() {
        val first = HearRowMotion.ROW_AT_MS + 20f
        assertTrue(HearRowMotion.part(first, 0) > 0f)
        assertTrue(HearRowMotion.text(first) > 0f)
    }

    @Test
    fun `the row looks in place within 500 ms`() {
        assertTrue(HearRowMotion.part(500f, HearRowMotion.PARTS - 1) >= 0.9f)
        assertTrue(HearRowMotion.text(500f) <= 0.1f)
    }
}
