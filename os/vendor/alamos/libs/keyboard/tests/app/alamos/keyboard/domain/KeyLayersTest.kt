package app.alamos.keyboard.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class KeyLayersTest {
    private val grid = 4

    @Test
    fun everyKeyEdgeIsOnThe4dpGrid() {
        for (layer in KeyLayers.all) for (key in layer.keys) {
            for (edge in listOf(key.x, key.y, key.width, key.height)) assertEquals(0, edge % grid, "${layer.name} ${key.label} $edge")
        }
    }

    @Test
    fun eachRowStaysInsideTheSideMargins() {
        for (layer in KeyLayers.all) for (row in layer.rows) {
            assertTrue(row.first().x >= KeyGrid.SIDE, "${layer.name} ${row.first().label}")
            assertTrue(row.last().x + row.last().width <= KeyGrid.WIDTH - KeyGrid.SIDE, "${layer.name} ${row.last().label}")
        }
    }

    @Test
    fun keysInARowDoNotOverlap() {
        for (layer in KeyLayers.all) for (row in layer.rows) row.zipWithNext { a, b ->
            assertTrue(a.x + a.width + KeyGrid.GAP_ACROSS <= b.x, "${layer.name} ${a.label} ${b.label}")
        }
    }

    @Test
    fun noKeyLabelIsInCapitalsOnly() {
        for (layer in KeyLayers.all) for (key in layer.keys) {
            if (key.label.count(Char::isLetter) > 1) assertTrue(key.label != key.label.uppercase(), "${layer.name} ${key.label}")
        }
    }

    @Test
    fun aLetterKeyHasAPitchOf40dp() {
        val top = KeyLayers.letters.rows.first()
        top.zipWithNext { a, b -> assertEquals(40, b.x - a.x) }
        assertEquals(10, top.size)
    }

    @Test
    fun theFourRowsFitThePanel() {
        assertEquals(232, KeyGrid.PANEL)
        for (layer in KeyLayers.all) {
            assertEquals(4, layer.rows.size)
            assertEquals(KeyGrid.PANEL - KeyGrid.BOTTOM, layer.rows.last().first().let { it.y + it.height })
        }
    }

    @Test
    fun theLettersLayerHasTheQwertyLettersShiftDeleteAndTheBottomRow() {
        val letters = KeyLayers.letters.keys.filter { it.kind == KeyKind.LETTER }.joinToString("") { it.label }
        assertEquals("qwertyuiopasdfghjklzxcvbnm", letters)
        val kinds = KeyLayers.letters.keys.map { it.kind }.toSet()
        assertEquals(KeyKind.entries.toSet(), kinds)
    }

    @Test
    fun theLayerKeysGoToTheOtherLayers() {
        fun goes(layer: KeyLayer) = layer.keys.mapNotNull { it.goes }.toSet()
        assertEquals(setOf(LayerName.NUMBERS), goes(KeyLayers.letters))
        assertEquals(setOf(LayerName.LETTERS, LayerName.SYMBOLS), goes(KeyLayers.numbers))
        assertEquals(setOf(LayerName.LETTERS, LayerName.NUMBERS), goes(KeyLayers.symbols))
        for (name in LayerName.entries) assertEquals(name, KeyLayers.of(name).name)
    }

    @Test
    fun aTouchAtTheCentreOfAKeyFindsThatKey() {
        for (layer in KeyLayers.all) for (key in layer.keys) {
            assertSame(key, layer.keyAt(key.x + key.width / 2f, key.y + key.height / 2f), "${layer.name} ${key.label}")
        }
    }

    @Test
    fun noTouchOnThePanelFallsBetweenTwoKeys() {
        for (layer in KeyLayers.all) {
            var y = 0f
            while (y < KeyGrid.PANEL) {
                var x = 0f
                while (x < KeyGrid.WIDTH) {
                    assertNotNull(layer.keyAt(x, y), "${layer.name} at $x, $y")
                    x += 1f
                }
                y += 1f
            }
        }
    }

    @Test
    fun aTouchInAGapGoesToTheNearestKey() {
        val q = KeyLayers.letters.keys.first { it.label == "q" }
        val w = KeyLayers.letters.keys.first { it.label == "w" }
        val gapY = q.y + q.height + 1f
        assertSame(q, KeyLayers.letters.keyAt(q.x + q.width + 1f, q.y + 1f))
        assertSame(w, KeyLayers.letters.keyAt(w.x - 1f, w.y + 1f))
        assertSame(q, KeyLayers.letters.keyAt(q.x + 1f, gapY))
        assertSame(q, KeyLayers.letters.keyAt(0f, 0f))
    }

    @Test
    fun aTouchOutsideThePanelFindsNoKey() {
        assertEquals(null, KeyLayers.letters.keyAt(-1f, 10f))
        assertEquals(null, KeyLayers.letters.keyAt(10f, KeyGrid.PANEL.toFloat()))
    }
}
