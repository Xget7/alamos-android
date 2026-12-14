package app.alamos.keyboard.domain

object KeyLabels {
    const val NUMBERS = "123"
    const val LETTERS = "abc"
    const val SYMBOLS = "#+="
    const val SHIFT = "shift"
    const val DELETE = "delete"
    const val SPACE = " "
    const val ENTER = "enter"
}

object KeyLayers {
    private const val LETTER_TOP = "qwertyuiop"
    private const val LETTER_MIDDLE = "asdfghjkl"
    private const val LETTER_BOTTOM = "zxcvbnm"
    private const val NUMBER_TOP = "1234567890"
    private val NUMBER_MIDDLE = listOf("-", "/", ":", ";", "(", ")", "$", "&", "@", "\"")
    private val SYMBOL_TOP = listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "=")
    private val SYMBOL_MIDDLE = listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "•")
    private val PUNCTUATION = listOf(".", ",", "?", "!", "'")

    val letters = KeyLayer(
        LayerName.LETTERS,
        listOf(
            full(0, chars(LETTER_TOP)),
            indented(1, chars(LETTER_MIDDLE)),
            sides(2, Key(KeyKind.SHIFT, KeyLabels.SHIFT, KeyGrid.SIDE, y(2), KeyGrid.SIDE_KEY), narrow(2, chars(LETTER_BOTTOM))),
            bottom(KeyLabels.NUMBERS, LayerName.NUMBERS),
        ),
    )

    val numbers = KeyLayer(
        LayerName.NUMBERS,
        listOf(
            full(0, chars(NUMBER_TOP)),
            full(1, NUMBER_MIDDLE),
            sides(2, layerKey(KeyLabels.SYMBOLS, LayerName.SYMBOLS), wide(2, PUNCTUATION)),
            bottom(KeyLabels.LETTERS, LayerName.LETTERS),
        ),
    )

    val symbols = KeyLayer(
        LayerName.SYMBOLS,
        listOf(
            full(0, SYMBOL_TOP),
            full(1, SYMBOL_MIDDLE),
            sides(2, layerKey(KeyLabels.NUMBERS, LayerName.NUMBERS), wide(2, PUNCTUATION)),
            bottom(KeyLabels.LETTERS, LayerName.LETTERS),
        ),
    )

    val all = listOf(letters, numbers, symbols)

    fun of(name: LayerName) = all.first { it.name == name }

    private fun chars(text: String) = text.map(Char::toString)

    private fun y(row: Int) = KeyGrid.TOP + row * KeyGrid.PITCH_DOWN

    private fun keyRow(row: Int, labels: List<String>, start: Int, width: Int) =
        labels.mapIndexed { i, label -> Key(KeyKind.LETTER, label, start + i * (width + KeyGrid.GAP_ACROSS), y(row), width) }

    private fun full(row: Int, labels: List<String>) = keyRow(row, labels, KeyGrid.SIDE, KeyGrid.KEY_WIDTH)

    private fun indented(row: Int, labels: List<String>): List<Key> {
        val span = labels.size * KeyGrid.KEY_WIDTH + (labels.size - 1) * KeyGrid.GAP_ACROSS
        return keyRow(row, labels, (KeyGrid.WIDTH - span) / 2, KeyGrid.KEY_WIDTH)
    }

    private fun middleStart() = KeyGrid.SIDE + KeyGrid.SIDE_KEY + KeyGrid.SIDE_GAP

    private fun narrow(row: Int, labels: List<String>) = keyRow(row, labels, middleStart(), KeyGrid.KEY_WIDTH)

    private fun wide(row: Int, labels: List<String>) = keyRow(row, labels, middleStart(), KeyGrid.WIDE_KEY)

    private fun layerKey(label: String, goes: LayerName) = Key(KeyKind.LAYER, label, KeyGrid.SIDE, y(2), KeyGrid.SIDE_KEY, goes)

    private fun sides(row: Int, first: Key, middle: List<Key>) =
        listOf(first) + middle + Key(KeyKind.DELETE, KeyLabels.DELETE, KeyGrid.WIDTH - KeyGrid.SIDE - KeyGrid.SIDE_KEY, y(row), KeyGrid.SIDE_KEY)

    private fun bottom(label: String, goes: LayerName): List<Key> {
        val space = KeyGrid.WIDTH - 2 * KeyGrid.SIDE - 2 * KeyGrid.BOTTOM_KEY - 2 * KeyGrid.GAP_ACROSS
        val spaceX = KeyGrid.SIDE + KeyGrid.BOTTOM_KEY + KeyGrid.GAP_ACROSS
        return listOf(
            Key(KeyKind.LAYER, label, KeyGrid.SIDE, y(3), KeyGrid.BOTTOM_KEY, goes),
            Key(KeyKind.SPACE, KeyLabels.SPACE, spaceX, y(3), space),
            Key(KeyKind.ENTER, KeyLabels.ENTER, spaceX + space + KeyGrid.GAP_ACROSS, y(3), KeyGrid.BOTTOM_KEY),
        )
    }
}
