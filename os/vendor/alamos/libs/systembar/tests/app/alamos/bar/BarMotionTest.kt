package app.alamos.bar

import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.contrast
import app.alamos.ui.tokens.over
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarMotionTest {
    @Test
    fun `controls change both fill and icon and keep readable contrast`() {
        val light = BarThemes.control(true)
        val dark = BarThemes.control(false)
        assertTrue(light.solid != dark.solid && light.on != dark.on)
        for (style in listOf(light, dark)) {
            for (backdrop in listOf(Palette.WHITE, Palette.BLACK)) {
                assertTrue(contrast(style.on, over(style.solid, backdrop)) >= 4.5)
            }
        }
    }

    private val firstMs = GroupMotion.ENTER_DELAY_MS.toFloat()
    private val staggerMs = Motion.STAGGER.toFloat()

    @Test
    fun `each item of a group comes in one stagger after the item at its left`() {
        for (i in 0 until 4) {
            val start = firstMs + i * staggerMs
            assertEquals(0f, GroupMotion.enterAlpha(start, i), 0f)
            assertTrue(GroupMotion.enterAlpha(start + 20f, i) > 0f)
            for (at in listOf(50f, 150f, 400f)) {
                assertEquals(GroupMotion.enterAlpha(start + at, i), GroupMotion.enterAlpha(firstMs + at, 0), 0f)
                assertEquals(GroupMotion.enterMove(start + at, i), GroupMotion.enterMove(firstMs + at, 0), 0f)
            }
        }
    }

    @Test
    fun `a group comes in when its last item rests`() {
        val items = 4
        val end = GroupMotion.enterMillis(items).toFloat()
        for (i in 0 until items) {
            assertEquals(1f, GroupMotion.enterAlpha(end, i), 0f)
            assertEquals(1f, GroupMotion.enterMove(end, i), 0f)
        }
        assertTrue(GroupMotion.enterMove(end - 2f, items - 1) < 1f)
        assertEquals(0L, GroupMotion.enterMillis(0))
    }

    @Test
    fun `a group goes out and its items are clear before they stop`() {
        assertEquals(0f, GroupMotion.leaveAlpha(0f), 0f)
        assertEquals(0f, GroupMotion.leaveMove(0f), 0f)
        val end = GroupMotion.LEAVE_MS.toFloat()
        assertEquals(1f, GroupMotion.leaveMove(end), 0f)
        var at = 0f
        while (at <= end) {
            assertTrue(GroupMotion.leaveAlpha(at) >= GroupMotion.leaveMove(at))
            at += 5f
        }
    }

    @Test
    fun `no part of a timeline goes back`() {
        val parts = listOf<(Float) -> Float>(
            { GroupMotion.enterAlpha(it, 3) }, { GroupMotion.enterMove(it, 3) }, GroupMotion::leaveAlpha, GroupMotion::leaveMove,
            HearMotion.compress::at, HearMotion.pill::at, HearMotion.grow::at, { HearMotion.content(it, HearMotion.CONTENT_PARTS - 1) },
            HearMotion.closeContent::at, HearMotion.closeShrink::at, HearMotion.closeFade::at,
            ThinkMotion.absorb::at, ThinkMotion.card::at, ThinkMotion.crossfade::at,
        )
        for (part in parts) {
            var before = 0f
            var at = 0f
            while (at <= 1500f) {
                val now = part(at)
                assertTrue(now >= before && now in 0f..1f)
                before = now
                at += 1f
            }
            assertEquals(1f, before, 0f)
        }
    }

    @Test
    fun `the Hear panel opens and closes in full`() {
        val open = HearMotion.OPEN_MS.toFloat()
        for (step in listOf(HearMotion.compress, HearMotion.pill, HearMotion.grow)) assertEquals(1f, step.at(open), 0f)
        for (i in 0 until HearMotion.CONTENT_PARTS) assertEquals(1f, HearMotion.content(open, i), 0f)
        val before = open - 2f
        assertTrue(HearMotion.grow.at(before) < 1f || HearMotion.content(before, HearMotion.CONTENT_PARTS - 1) < 1f)
        val close = HearMotion.CLOSE_MS.toFloat()
        for (step in listOf(HearMotion.closeContent, HearMotion.closeShrink, HearMotion.closeFade)) assertEquals(1f, step.at(close), 0f)
    }

    @Test
    fun `the Hear panel grows after its pill shows and its content comes in last`() {
        assertTrue(HearMotion.pill.atMs < HearMotion.grow.atMs)
        assertTrue(HearMotion.grow.atMs < HearMotion.contentIn.atMs)
        for (i in 1 until HearMotion.CONTENT_PARTS) {
            assertTrue(HearMotion.content(HearMotion.contentIn.atMs + 100f, i - 1) >= HearMotion.content(HearMotion.contentIn.atMs + 100f, i))
        }
    }

    @Test
    fun `the thinking card takes the place of the Hear panel in full`() {
        val end = ThinkMotion.TOTAL_MS.toFloat()
        for (step in listOf(ThinkMotion.absorb, ThinkMotion.card, ThinkMotion.crossfade)) assertEquals(1f, step.at(end), 0f)
        assertTrue(ThinkMotion.card.atMs < ThinkMotion.absorb.endMs)
    }

    @Test
    fun `a theme blends each colour channel`() {
        assertEquals(0x80808080.toInt(), mix(0x00000000, 0xFFFFFFFF.toInt(), 0.5f) + 0)
        assertEquals(BarThemes.DARK_ITEM, BarThemes.dark.item.scrim)
        assertEquals(BarThemes.LIGHT_ITEM, BarThemes.light.item.scrim)
        assertEquals(true, BarThemes.light.blurs)
        assertEquals(true, BarThemes.at(0.99f).blurs)
    }

    @Test
    fun `the ink of an item has a contrast of 4,5 on each backdrop and in each step of a theme change`() {
        for (step in 0..10) {
            val theme = BarThemes.at(step / 10f)
            for (backdrop in listOf(Palette.BLACK, Palette.WHITE)) {
                for (base in listOf(theme.item.scrim, theme.item.solid)) {
                    val surface = over(theme.item.tintTop, over(base, backdrop))
                    assertTrue(contrast(theme.item.on, surface) >= 4.5)
                }
                assertTrue(contrast(theme.strong.on, over(theme.strong.solid, backdrop)) >= 4.5)
            }
        }
        assertTrue(contrast(BarThemes.inner.on, over(BarThemes.inner.solid, over(BarThemes.TINT_TOP, over(BarThemes.DARK_ITEM, Palette.BLACK)))) >= 4.5)
    }

    @Test
    fun `no colour of the bar has a hue`() {
        for (color in listOf(BarThemes.DARK_ITEM, BarThemes.LIGHT_ITEM, BarThemes.TRACK, BarThemes.TINT_TOP, BarThemes.TINT_BOTTOM)) {
            assertEquals(color shr 16 and 0xFF, color and 0xFF)
            assertEquals(color shr 8 and 0xFF, color and 0xFF)
        }
    }

    @Test
    fun `the no-heard shake is a chain of springs and none of them passes its target`() {
        var from = NoteMotion.REST_DP
        NoteMotion.steps.forEachIndexed { index, (to, cue) ->
            val until = NoteMotion.steps.getOrNull(index + 1)?.second?.atMs ?: NoteMotion.SHAKE_MS.toFloat()
            val low = minOf(from, to)
            val high = maxOf(from, to)
            var at = cue.atMs
            while (at <= until) {
                val dp = NoteMotion.shakeDp(at)
                assertTrue("$dp dp at $at ms is outside $from to $to", dp >= low - EPSILON_DP && dp <= high + EPSILON_DP)
                at += STEP_MS
            }
            from = to
        }
        assertEquals(NoteMotion.REST_DP, NoteMotion.shakeDp(NoteMotion.SHAKE_MS.toFloat()), 0f)
        assertEquals(NoteMotion.REST_DP, NoteMotion.shakeDp(0f), 0f)
    }

    @Test
    fun `the no-heard shake keeps the time of the keyframe shake`() {
        val keyframeShakeMs = NoteMotion.SHAKE_DELAY_MS + Motion.large.restMs
        assertTrue("${NoteMotion.SHAKE_MS} ms", NoteMotion.SHAKE_MS <= keyframeShakeMs)
        for (spring in listOf(NoteMotion.swing, NoteMotion.settle)) assertTrue("${spring.durationMs} ms", spring.durationMs in 100..500)
    }

    private companion object {
        const val STEP_MS = 1f
        const val EPSILON_DP = 1e-4f
    }
}
