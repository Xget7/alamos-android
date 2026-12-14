package app.alamos.keyboard.domain

enum class EditorAction { NEWLINE, SEND, GO, SEARCH, DONE, NEXT, PREVIOUS }

interface Editor {
    fun type(text: String)

    fun deleteBack()

    fun newLine()

    fun perform(action: EditorAction)

    fun capsHere(): Boolean
}
