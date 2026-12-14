package app.alamos.keyboard.platform

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import app.alamos.keyboard.domain.Editor
import app.alamos.keyboard.domain.EditorAction
import app.alamos.keyboard.domain.LayerName
import app.alamos.keyboard.domain.Selection
import app.alamos.keyboard.domain.Typist
import app.alamos.keyboard.ui.KeyboardView

class AlamosInputMethod : InputMethodService() {
    private val typist = Typist(ConnectionEditor(), ViewConfiguration.getDoubleTapTimeout().toLong())
    private var keys: KeyboardView? = null
    private val at = IntArray(2)

    override fun onCreateInputView(): View = KeyboardView(this, typist).also { keys = it }

    override fun onEvaluateFullscreenMode() = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (restarting) typist.restart(action(info)) else typist.start(action(info), layer(info))
        keys?.useChatTheme(info.packageName == "app.alamos.agent")
        keys?.showPressed(null)
        keys?.redraw()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        typist.stop()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        typist.selectionChanged(Selection(oldSelStart, oldSelEnd), Selection(newSelStart, newSelEnd))
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val view = keys ?: return
        if (!view.isLaidOut || !view.isShown) return
        view.getLocationInWindow(at)
        val top = at[1] + view.panelTop
        outInsets.contentTopInsets = top
        outInsets.visibleTopInsets = top
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(at[0], top, at[0] + view.width, at[1] + view.height)
    }

    private fun action(info: EditorInfo): EditorAction {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EditorAction.NEWLINE
        val code = info.imeOptions and EditorInfo.IME_MASK_ACTION
        return ACTIONS.entries.firstOrNull { it.value == code }?.key ?: EditorAction.NEWLINE
    }

    private fun layer(info: EditorInfo) = when (info.inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> LayerName.NUMBERS
        else -> LayerName.LETTERS
    }

    private inner class ConnectionEditor : Editor {
        override fun type(text: String) {
            currentInputConnection?.commitText(text, 1)
        }

        override fun deleteBack() = sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)

        override fun newLine() = sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)

        override fun perform(action: EditorAction) {
            ACTIONS[action]?.let { currentInputConnection?.performEditorAction(it) }
        }

        override fun capsHere(): Boolean {
            val type = currentInputEditorInfo?.inputType ?: return false
            if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
            val connection = currentInputConnection ?: return false
            return connection.getCursorCapsMode(type) != 0
        }
    }

    private companion object {
        val ACTIONS = mapOf(
            EditorAction.SEND to EditorInfo.IME_ACTION_SEND,
            EditorAction.GO to EditorInfo.IME_ACTION_GO,
            EditorAction.SEARCH to EditorInfo.IME_ACTION_SEARCH,
            EditorAction.DONE to EditorInfo.IME_ACTION_DONE,
            EditorAction.NEXT to EditorInfo.IME_ACTION_NEXT,
            EditorAction.PREVIOUS to EditorInfo.IME_ACTION_PREVIOUS,
        )
    }
}
