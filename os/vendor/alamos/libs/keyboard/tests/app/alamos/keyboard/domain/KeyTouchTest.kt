package app.alamos.keyboard.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class KeyTouchTest {
    private val touch = KeyTouch()
    private val q = KeyLayers.letters.keys.first { it.label == "q" }
    private val w = KeyLayers.letters.keys.first { it.label == "w" }

    @Test
    fun theFingerSendsTheKeyItLiftsFrom() {
        touch.down(FINGER, q)
        touch.slide(w)
        assertSame(w, touch.pressed)
        assertSame(w, touch.lift())
        assertNull(touch.pressed)
        assertNull(touch.finger)
    }

    @Test
    fun aSlideAfterTheLiftPressesNothing() {
        touch.down(FINGER, q)
        touch.lift()
        touch.slide(w)
        assertNull(touch.pressed)
    }

    @Test
    fun aCancelledTouchSendsNoKey() {
        touch.down(FINGER, q)
        touch.cancel()
        assertNull(touch.finger)
        touch.slide(w)
        assertNull(touch.pressed)
        assertNull(touch.lift())
    }

    @Test
    fun aKeyShownFromOutsideEndsTheTouch() {
        touch.down(FINGER, q)
        touch.show(null)
        assertNull(touch.finger)
        touch.slide(w)
        assertNull(touch.pressed)
        assertNull(touch.lift())
    }

    @Test
    fun aShownKeyStaysUntilTheNextTouch() {
        touch.show(q)
        touch.slide(w)
        assertSame(q, touch.pressed)
        touch.down(FINGER, w)
        assertEquals(FINGER, touch.finger)
        assertSame(w, touch.pressed)
    }

    private companion object {
        const val FINGER = 3
    }
}
