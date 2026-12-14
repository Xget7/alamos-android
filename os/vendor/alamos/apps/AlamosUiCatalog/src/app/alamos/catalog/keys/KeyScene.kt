package app.alamos.catalog.keys

import android.content.Context
import app.alamos.keyboard.domain.Editor
import app.alamos.keyboard.domain.EditorAction
import app.alamos.keyboard.domain.KeyLabels
import app.alamos.keyboard.domain.Typist
import app.alamos.keyboard.ui.KeyboardView

internal class KeyScene(
    val action: EditorAction = EditorAction.SEND,
    val presses: List<String> = emptyList(),
    val pressed: String? = null,
    val caps: Boolean = true,
)

internal object KeyPresses {
    val numbers = listOf(KeyLabels.NUMBERS)
    val symbols = listOf(KeyLabels.NUMBERS, KeyLabels.SYMBOLS)
    val locked = listOf(KeyLabels.SHIFT, KeyLabels.SHIFT)
}

internal class CatalogKeyboard(context: Context, scene: KeyScene) {
    private val editor = object : Editor {
        override fun type(text: String) = Unit

        override fun deleteBack() = Unit

        override fun newLine() = Unit

        override fun perform(action: EditorAction) = Unit

        override fun capsHere() = scene.caps
    }
    private val typist = Typist(editor, DOUBLE_TAP_MS)
    val view: KeyboardView

    init {
        typist.start(scene.action)
        for (label in scene.presses) typist.press(typist.layer.keys.first { it.label == label }, 0L)
        val keys = KeyboardView(context, typist)
        scene.pressed?.let { label -> keys.showPressed(typist.layer.keys.first { it.label == label }) }
        view = keys
    }

    private companion object {
        const val DOUBLE_TAP_MS = 300L
    }
}
