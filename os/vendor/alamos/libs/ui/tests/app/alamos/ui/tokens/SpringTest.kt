package app.alamos.ui.tokens

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpringTest {
    private val spring = Spring(500)

    @Test
    fun aSpringFromRestStartsAtZeroWithNoSpeed() {
        assertEquals(0f, spring.progress(0f), 0f)
        assertEquals(0f, spring.progress(-10f), 0f)
        assertTrue(spring.progress(1f) < 1e-3f)
    }

    @Test
    fun aSpringFromRestEndsAtOneAndNeverPassesIt() {
        var before = 0f
        var at = 0f
        while (at <= spring.restMs) {
            val now = spring.progress(at)
            assertTrue(now >= before, "falls back at $at ms")
            assertTrue(now <= 1f, "passes the target at $at ms")
            before = now
            at += 1f
        }
        assertEquals(1f, spring.progress(spring.restMs.toFloat()), 0f)
        assertTrue(abs(spring.offset(-1f, 0f, spring.restMs.toFloat())) <= Spring.REST_SHARE)
        assertTrue(abs(spring.offset(-1f, 0f, spring.restMs - 1f)) > Spring.REST_SHARE)
    }

    @Test
    fun theDurationIsThePaceOfTheSpring() {
        val slow = Spring(400)
        val fast = Spring(200)
        assertEquals(2 * fast.restMs.toFloat(), slow.restMs.toFloat(), 1f)
        assertEquals(fast.progress(100f), slow.progress(200f), 1e-5f)
    }

    @Test
    fun aRetargetKeepsThePositionAndTheSpeed() {
        val at = 120f
        val offset = spring.offset(-1f, 0f, at)
        val speed = spring.speed(-1f, 0f, at)
        val shift = 0.4f
        assertEquals(offset - shift, spring.offset(offset - shift, speed, 0f), 1e-6f)
        assertEquals(speed, spring.speed(offset - shift, speed, 0f), 1e-6f)
    }

    @Test
    fun theSpeedIsTheChangeOfTheOffset() {
        val step = 0.01f
        for (at in listOf(0f, 40f, 150f, 400f)) {
            val slope = (spring.offset(0.3f, 0.002f, at + step) - spring.offset(0.3f, 0.002f, at - step)) / (2 * step)
            assertEquals(slope, spring.speed(0.3f, 0.002f, at), 1e-5f)
        }
    }

    @Test
    fun aSpringRestsOnlyWhenItIsNearTheTargetAndSlow() {
        assertTrue(spring.rests(0f, 0f, 1f))
        assertTrue(!spring.rests(0.5f, 0f, 1f))
        assertTrue(!spring.rests(0f, 0.01f, 1f))
        val left = spring.offset(-1f, 0f, spring.restMs.toFloat())
        assertTrue(spring.rests(left, spring.speed(-1f, 0f, spring.restMs.toFloat()), 1f))
    }

    @Test
    fun theSpanOfAMotionCountsItsSpeed() {
        assertEquals(0.5f, spring.span(-0.5f, 0f), 0f)
        assertTrue(spring.span(0f, 0.01f) > 0f)
        assertTrue(spring.rests(0f, 0f, spring.span(0f, 0f)))
        assertTrue(!spring.rests(0f, 0.01f, spring.span(0f, 0.01f)))
    }

    @Test
    fun aSpringWithSpeedTowardTheTargetPassesItOnceAtMost() {
        var crossings = 0
        var before = spring.offset(-1f, 0.02f, 0f)
        var at = 1f
        while (at <= 3 * spring.restMs) {
            val now = spring.offset(-1f, 0.02f, at)
            if (before != 0f && now != 0f && (before < 0f) != (now < 0f)) crossings++
            before = now
            at += 1f
        }
        assertTrue(crossings <= 1)
        assertTrue(abs(spring.offset(-1f, 0.02f, 3f * spring.restMs)) < Spring.REST_SHARE)
    }

    @Test
    fun aCueStartsAtItsTimeAndFollowsItsSpring() {
        val cue = Cue(100f, spring)
        assertEquals(0f, cue.at(100f), 0f)
        assertEquals(spring.progress(60f), cue.at(160f), 0f)
        assertEquals(1f, cue.at(cue.endMs), 0f)
        assertEquals(100f + spring.restMs, cue.endMs, 0f)
        assertEquals(Cue(130f, spring).endMs, cue.after(30f).endMs, 0f)
    }
}
