package app.alamos.ui.tokens

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class HomeInksTest {
    private val launcherDarkText = 0xFF000000.toInt()
    private val launcherLightText = 0xFFFFFFFF.toInt()
    private val themeDarkTextWithAlpha = 0xDE000000.toInt()
    private val charcoal = 0xFF535350.toInt()

    @Test
    fun aLightWallpaperKeepsTheDarkInk() {
        assertSame(HomeInks.onLight, HomeInks.matching(launcherDarkText))
        assertSame(HomeInks.onLight, HomeInks.matching(themeDarkTextWithAlpha))
    }

    @Test
    fun aDarkWallpaperGetsTheLightInk() {
        assertSame(HomeInks.onDark, HomeInks.matching(launcherLightText))
    }

    @Test
    fun theDarkInkIsTheBlueInkAndCharcoal() {
        assertEquals(Palette.INK, HomeInks.onLight.clock)
        assertEquals(charcoal, HomeInks.onLight.date)
        assertEquals(Palette.INK, HomeInks.onLight.label)
    }
}
