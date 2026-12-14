package app.alamos.keyboard.domain

enum class KeyKind { LETTER, SHIFT, DELETE, LAYER, SPACE, ENTER }

enum class LayerName { LETTERS, NUMBERS, SYMBOLS }

enum class Shift { OFF, ON, LOCKED }

class Key(
    val kind: KeyKind,
    val label: String,
    val x: Int,
    val y: Int,
    val width: Int,
    val goes: LayerName? = null,
) {
    val height = KeyGrid.KEY_HEIGHT
}

class KeyLayer(val name: LayerName, val rows: List<List<Key>>) {
    val keys = rows.flatten()

    fun keyAt(x: Float, y: Float): Key? {
        if (x < 0f || x >= KeyGrid.WIDTH || y < 0f || y >= KeyGrid.PANEL) return null
        val row = rows.firstOrNull { y < it.first().y + KeyGrid.KEY_HEIGHT + KeyGrid.GAP_DOWN / 2f } ?: rows.last()
        return row.zipWithNext().firstOrNull { (key, next) -> x < (key.x + key.width + next.x) / 2f }?.first ?: row.last()
    }
}

object KeyGrid {
    const val WIDTH = 412
    const val SIDE = 8
    const val KEY_WIDTH = 36
    const val KEY_HEIGHT = 48
    const val GAP_ACROSS = 4
    const val GAP_DOWN = 8
    const val TOP = 8
    const val BOTTOM = 8
    const val ROWS = 4
    const val PITCH_DOWN = KEY_HEIGHT + GAP_DOWN
    const val PANEL = TOP + ROWS * KEY_HEIGHT + (ROWS - 1) * GAP_DOWN + BOTTOM
    const val SIDE_KEY = 48
    const val SIDE_GAP = 12
    const val WIDE_KEY = 52
    const val BOTTOM_KEY = 88
}
