package app.alamos.ui.tokens

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SweepTest {
    private val sweep = Sweep(1000)
    private val width = 300f
    private val band = 120f

    @Test
    fun theBandStartsFullyBeforeTheText() {
        assertEquals(-band, sweep.left(0f, width, band), 0f)
    }

    @Test
    fun theBandEndsFullyAfterTheText() {
        assertTrue(sweep.left(999.9f, width, band) > width - 0.1f)
    }

    @Test
    fun theBandMovesForwardAtOnePace() {
        var before = sweep.left(0f, width, band)
        var at = 10f
        while (at < 1000f) {
            val now = sweep.left(at, width, band)
            assertEquals(10f / 1000f * (width + band), now - before, 1e-3f)
            before = now
            at += 10f
        }
    }

    @Test
    fun theSweepRepeatsEachPeriod() {
        assertEquals(sweep.left(250f, width, band), sweep.left(1250f, width, band), 1e-3f)
        assertEquals(sweep.left(0f, width, band), sweep.left(3000f, width, band), 1e-3f)
    }

    @Test
    fun theWorkSweepTravelsFor1350MsAndRestsFor1450Ms() {
        assertEquals(1350, Motion.work.travelMs)
        assertEquals(1450, Motion.work.restMs)
        assertEquals(2800, Motion.work.periodMs)
    }

    @Test
    fun theBandStaysPastTheTextWhileTheSweepRests() {
        val work = Sweep(1000, 500)
        assertEquals(-band, work.left(0f, width, band), 0f)
        assertEquals(width, work.left(1000f, width, band), 0f)
        assertEquals(width, work.left(1499f, width, band), 0f)
        assertEquals(-band, work.left(1500f, width, band), 0f)
    }

    @Test
    fun theShineIsBrightestAtItsCentreAndEndsAtTheMutedColour() {
        val dim = 0xFF656662.toInt()
        val bright = 0xFF191A18.toInt()
        val colors = Shine.colors(dim, bright)
        assertEquals(Shine.stops.size, colors.size)
        assertEquals(dim, colors.first())
        assertEquals(dim, colors.last())
        assertEquals(bright, colors[colors.size / 2])
        assertEquals(72, Shine.BAND)
    }
}
