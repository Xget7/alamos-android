package app.alamos.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ColumnMotionTest {
    @Test
    fun `a row slides up when the row above it leaves`() {
        val motion = ColumnMotion(scrolled = 0)
        assertEquals(120, motion.slide(from = ColumnSpan(top = 400, height = 30), to = ColumnSpan(top = 280, height = 30)))
    }

    @Test
    fun `a row slides down to make room for a new row`() {
        val motion = ColumnMotion(scrolled = 0)
        assertEquals(0, motion.slide(from = ColumnSpan(0, 50), to = ColumnSpan(0, 50)))
        assertEquals(-80, motion.slide(from = ColumnSpan(50, 30), to = ColumnSpan(130, 30)))
    }

    @Test
    fun `a row below an answer that grows moves with the end of the answer and not over it`() {
        val motion = ColumnMotion(scrolled = 0)
        assertEquals(0, motion.slide(from = ColumnSpan(0, 50), to = ColumnSpan(0, 250)))
        assertEquals(0, motion.slide(from = ColumnSpan(50, 30), to = ColumnSpan(250, 30)))
        assertEquals(0, motion.slide(from = ColumnSpan(80, 30), to = ColumnSpan(280, 30)))
    }

    @Test
    fun `a new row below an answer that grows is the only room that the next row makes`() {
        val motion = ColumnMotion(scrolled = 0)
        motion.slide(from = ColumnSpan(0, 50), to = ColumnSpan(0, 250))
        assertEquals(-40, motion.slide(from = ColumnSpan(50, 30), to = ColumnSpan(290, 30)))
    }

    @Test
    fun `each row keeps its place on the screen when a shorter column scrolls back`() {
        val motion = ColumnMotion(scrolled = 50)
        assertEquals(-50, motion.slide(from = ColumnSpan(0, 100), to = ColumnSpan(0, 100)))
        assertEquals(70, motion.slide(from = ColumnSpan(400, 30), to = ColumnSpan(280, 30)))
    }
}
