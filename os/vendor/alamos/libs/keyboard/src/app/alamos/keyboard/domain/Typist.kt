package app.alamos.keyboard.domain

class Typist(private val editor: Editor, private val doubleTapMs: Long) {
    var layer = KeyLayers.letters
        private set
    var shift = Shift.OFF
        private set
    var action = EditorAction.NEWLINE
        private set
    var onChange: () -> Unit = {}

    private var shiftOnAt: Long? = null
    private val echoes = ArrayDeque<Echo>()
    private var editing = false

    fun start(action: EditorAction, layer: LayerName = LayerName.LETTERS) = change {
        this.layer = KeyLayers.of(layer)
        shift = Shift.OFF
        open(action)
    }

    fun restart(action: EditorAction) = change { open(action) }

    fun stop() {
        editing = false
        echoes.clear()
    }

    fun selectionChanged(from: Selection, to: Selection) {
        if (!editing) return
        val echo = echoes.indexOfFirst { it.of(from, to) }
        if (echo >= 0) {
            repeat(echo + 1) { echoes.removeFirst() }
            return
        }
        echoes.clear()
        change { follow() }
    }

    fun label(key: Key) = if (key.kind == KeyKind.LETTER && layer.name == LayerName.LETTERS && shift != Shift.OFF) key.label.uppercase() else key.label

    fun press(key: Key, atMs: Long) = change {
        when (key.kind) {
            KeyKind.SHIFT -> tapShift(atMs)
            KeyKind.LETTER -> type(label(key))
            KeyKind.SPACE -> type(KeyLabels.SPACE)
            KeyKind.DELETE -> edit(Echo.DeletedBack) { editor.deleteBack() }
            KeyKind.ENTER -> enter()
            KeyKind.LAYER -> {
                layer = KeyLayers.of(key.goes ?: LayerName.LETTERS)
                follow()
            }
        }
    }

    private fun open(action: EditorAction) {
        this.action = action
        shiftOnAt = null
        echoes.clear()
        editing = true
        follow()
    }

    private fun tapShift(atMs: Long) {
        val quick = shiftOnAt?.let { atMs - it <= doubleTapMs } == true
        shiftOnAt = null
        shift = when (shift) {
            Shift.OFF -> Shift.ON.also { shiftOnAt = atMs }
            Shift.ON -> if (quick) Shift.LOCKED else Shift.OFF
            Shift.LOCKED -> Shift.OFF
        }
    }

    private fun type(text: String) = edit(Echo.Inserted(text.length)) { editor.type(text) }

    private fun enter() {
        if (action != EditorAction.NEWLINE) return edit(null) { editor.perform(action) }
        edit(Echo.Inserted(LINE_BREAK_LENGTH)) { editor.newLine() }
    }

    private inline fun edit(echo: Echo?, write: () -> Unit) {
        write()
        echo?.let(echoes::addLast)
        shiftOnAt = null
        follow()
    }

    private fun follow() {
        if (shift == Shift.LOCKED) return
        shift = if (layer.name == LayerName.LETTERS && editor.capsHere()) Shift.ON else Shift.OFF
    }

    private inline fun change(step: () -> Unit) {
        val before = layer to shift
        step()
        if (before != (layer to shift)) onChange()
    }

    private companion object {
        const val LINE_BREAK_LENGTH = 1
    }
}
