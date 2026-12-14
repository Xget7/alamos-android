package app.alamos.keyboard.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class TypistTest {
    private class FakeEditor : Editor {
        val text = StringBuilder()
        val actions = mutableListOf<EditorAction>()
        var sentenceCaps = true
        var capsAsks = 0

        override fun type(text: String) {
            this.text.append(text)
        }

        override fun deleteBack() {
            if (text.isNotEmpty()) text.setLength(text.length - 1)
        }

        override fun newLine() {
            text.append(NEW_LINE)
        }

        override fun perform(action: EditorAction) {
            actions += action
        }

        override fun capsHere(): Boolean {
            capsAsks++
            return sentenceCaps && (text.isEmpty() || text.endsWith(". "))
        }
    }

    private val editor = FakeEditor()
    private val typist = Typist(editor, DOUBLE_TAP_MS)
    private var now = 0L

    private fun key(label: String) = typist.layer.keys.first { it.label == label }

    private fun kind(kind: KeyKind) = typist.layer.keys.first { it.kind == kind }

    private fun press(key: Key, afterMs: Long = SLOW_MS) {
        now += afterMs
        typist.press(key, now)
    }

    private fun type(word: String) = word.forEach { press(key(it.lowercase())) }

    @Test
    fun theFirstLetterOfTheTextIsUpperCase() {
        typist.start(EditorAction.SEND)
        assertEquals(Shift.ON, typist.shift)
        type("hi")
        assertEquals("Hi", editor.text.toString())
        assertEquals(Shift.OFF, typist.shift)
    }

    @Test
    fun aFieldWithNoCapsStartsInLowerCase() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        type("hi")
        assertEquals("hi", editor.text.toString())
    }

    @Test
    fun shiftMakesOneUpperCaseLetter() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        press(kind(KeyKind.SHIFT))
        assertEquals(Shift.ON, typist.shift)
        assertEquals("Q", typist.label(key("q")))
        type("ab")
        assertEquals("Ab", editor.text.toString())
    }

    @Test
    fun aDoubleTapOnShiftLocksTheCaps() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        press(kind(KeyKind.SHIFT))
        press(kind(KeyKind.SHIFT), FAST_MS)
        assertEquals(Shift.LOCKED, typist.shift)
        type("abc")
        assertEquals("ABC", editor.text.toString())
        press(kind(KeyKind.SHIFT))
        assertEquals(Shift.OFF, typist.shift)
    }

    @Test
    fun twoSlowTapsOnShiftTurnItOnAndOff() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        press(kind(KeyKind.SHIFT))
        press(kind(KeyKind.SHIFT))
        assertEquals(Shift.OFF, typist.shift)
    }

    @Test
    fun aNewSentenceStartsInUpperCase() {
        typist.start(EditorAction.SEND)
        type("ok")
        press(key("123"))
        press(key("."))
        press(kind(KeyKind.SPACE))
        press(key("abc"))
        assertEquals(Shift.ON, typist.shift)
        type("go")
        assertEquals("Ok. Go", editor.text.toString())
    }

    @Test
    fun deleteRemovesTheLetterBeforeTheCursorAndFollowsTheCaps() {
        typist.start(EditorAction.SEND)
        type("a")
        press(kind(KeyKind.DELETE))
        assertEquals("", editor.text.toString())
        assertEquals(Shift.ON, typist.shift)
    }

    @Test
    fun theLayerKeysChangeTheLayer() {
        typist.start(EditorAction.SEND)
        press(key("123"))
        assertEquals(LayerName.NUMBERS, typist.layer.name)
        press(key("#+="))
        assertEquals(LayerName.SYMBOLS, typist.layer.name)
        press(key("123"))
        assertEquals(LayerName.NUMBERS, typist.layer.name)
        press(key("abc"))
        assertEquals(LayerName.LETTERS, typist.layer.name)
    }

    @Test
    fun numberAndSymbolKeysTypeTheirLabel() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        press(key("123"))
        press(key("4"))
        press(key("@"))
        press(key("#+="))
        press(key("€"))
        assertEquals("4@€", editor.text.toString())
    }

    @Test
    fun theEnterKeyRunsTheActionOfTheField() {
        typist.start(EditorAction.SEND)
        type("hi")
        press(kind(KeyKind.ENTER))
        assertEquals(listOf(EditorAction.SEND), editor.actions)
        assertEquals("Hi", editor.text.toString())
    }

    @Test
    fun theEnterKeyTypesANewLineInAFieldWithNoAction() {
        editor.sentenceCaps = false
        typist.start(EditorAction.NEWLINE)
        type("a")
        press(kind(KeyKind.ENTER))
        assertEquals("a$NEW_LINE", editor.text.toString())
        assertEquals(emptyList(), editor.actions)
    }

    @Test
    fun aNewFieldStartsOnTheLettersLayer() {
        typist.start(EditorAction.SEND)
        press(key("123"))
        typist.start(EditorAction.GO)
        assertEquals(LayerName.LETTERS, typist.layer.name)
        assertEquals(EditorAction.GO, typist.action)
    }

    @Test
    fun aNumberFieldStartsOnTheNumbersLayer() {
        typist.start(EditorAction.DONE, LayerName.NUMBERS)
        assertEquals(LayerName.NUMBERS, typist.layer.name)
        assertEquals(Shift.OFF, typist.shift)
    }

    @Test
    fun aRestartOfTheFieldKeepsCapsLock() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        press(kind(KeyKind.SHIFT))
        press(kind(KeyKind.SHIFT), FAST_MS)
        typist.restart(EditorAction.SEND)
        assertEquals(Shift.LOCKED, typist.shift)
    }

    @Test
    fun aRestartOfTheFieldKeepsTheNumbersOrSymbolsLayer() {
        typist.start(EditorAction.SEND)
        press(key("123"))
        typist.restart(EditorAction.SEND)
        assertEquals(LayerName.NUMBERS, typist.layer.name)
        press(key("#+="))
        typist.restart(EditorAction.SEND)
        assertEquals(LayerName.SYMBOLS, typist.layer.name)
    }

    @Test
    fun aRestartTakesTheNewActionAndFollowsTheCaps() {
        typist.start(EditorAction.SEND)
        type("a")
        editor.text.setLength(0)
        typist.restart(EditorAction.GO)
        assertEquals(EditorAction.GO, typist.action)
        assertEquals(Shift.ON, typist.shift)
    }

    @Test
    fun aCursorMoveFollowsTheCapsAtTheNewPlace() {
        typist.start(EditorAction.SEND)
        type("a")
        editor.text.setLength(0)
        typist.selectionChanged(Selection(1, 1), Selection(0, 0))
        assertEquals(Shift.ON, typist.shift)
    }

    @Test
    fun theLateEchoOfATypedLetterKeepsAShiftTap() {
        typist.start(EditorAction.SEND)
        type("a")
        press(kind(KeyKind.SHIFT))
        typist.selectionChanged(Selection(0, 0), Selection(1, 1))
        assertEquals(Shift.ON, typist.shift)
    }

    @Test
    fun theLateEchoesOfTwoKeysKeepAShiftTap() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        type("ab")
        press(kind(KeyKind.SHIFT))
        typist.selectionChanged(Selection(0, 0), Selection(1, 1))
        typist.selectionChanged(Selection(1, 1), Selection(2, 2))
        assertEquals(Shift.ON, typist.shift)
    }

    @Test
    fun theLateEchoOfADeleteKeepsAShiftTap() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        type("ab")
        typist.selectionChanged(Selection(0, 0), Selection(1, 1))
        typist.selectionChanged(Selection(1, 1), Selection(2, 2))
        press(kind(KeyKind.DELETE))
        press(kind(KeyKind.SHIFT))
        typist.selectionChanged(Selection(2, 2), Selection(1, 1))
        assertEquals(Shift.ON, typist.shift)
    }

    @Test
    fun theLateEchoOfALetterOverASelectionKeepsAShiftTap() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        type("a")
        press(kind(KeyKind.SHIFT))
        typist.selectionChanged(Selection(4, 1), Selection(2, 2))
        assertEquals(Shift.ON, typist.shift)
    }

    @Test
    fun eachKeyPressAndItsEchoAskTheFieldForCapsOnce() {
        typist.start(EditorAction.SEND)
        val asks = editor.capsAsks
        type("a")
        typist.selectionChanged(Selection(0, 0), Selection(1, 1))
        press(kind(KeyKind.SPACE))
        typist.selectionChanged(Selection(1, 1), Selection(2, 2))
        press(kind(KeyKind.DELETE))
        typist.selectionChanged(Selection(2, 2), Selection(1, 1))
        assertEquals(asks + 3, editor.capsAsks)
    }

    @Test
    fun aMoveWhileTheKeyboardIsHiddenAsksTheFieldNothing() {
        typist.start(EditorAction.SEND)
        typist.stop()
        val asks = editor.capsAsks
        typist.selectionChanged(Selection(0, 0), Selection(3, 3))
        assertEquals(asks, editor.capsAsks)
    }

    @Test
    fun aMoveBeforeTheFirstFieldAsksTheFieldNothing() {
        typist.selectionChanged(Selection(0, 0), Selection(3, 3))
        assertEquals(0, editor.capsAsks)
    }

    @Test
    fun aMoveThatIsNotTheEchoFollowsTheCaps() {
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        type("a")
        typist.selectionChanged(Selection(0, 0), Selection(1, 1))
        press(kind(KeyKind.SHIFT))
        typist.selectionChanged(Selection(1, 1), Selection(3, 3))
        assertEquals(Shift.OFF, typist.shift)
    }

    @Test
    fun aChangeOfLayerOrShiftTellsTheView() {
        var changes = 0
        typist.onChange = { changes++ }
        editor.sentenceCaps = false
        typist.start(EditorAction.SEND)
        val afterStart = changes
        type("ab")
        assertEquals(afterStart, changes)
        press(kind(KeyKind.SHIFT))
        press(key("123"))
        assertEquals(afterStart + 2, changes)
    }

    private companion object {
        const val DOUBLE_TAP_MS = 300L
        const val FAST_MS = 200L
        const val SLOW_MS = 400L
        const val NEW_LINE = "<new line>"
    }
}
