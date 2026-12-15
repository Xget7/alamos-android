package app.alamos.agent.domain.command

internal object RepairSchema {
    const val STEP = "step"
    const val NAME = "name"
    const val DESCRIPTION = "description"
    const val KEYS = "keys"

    private val descriptions = mapOf(
        Verb.TAP to "Tap the element of at. goal is what the screen shows after the tap. class is read, reversible or irreversible.",
        Verb.TYPE to "Type text into the edit field of at. The text replaces the text of the field. Empty text clears the field.",
        Verb.SCROLL to "Scroll the list forward or backward until the screen shows the label of goal.",
        Verb.LONG_PRESS to "Touch and hold the element of at. Use it on an element with the flag long, such as a row that opens a menu.",
        Verb.DOUBLE_TAP to "Tap the element of at two times quickly.",
        Verb.SWIPE to "Move a finger across the element of at toward a direction. left shows the page after it in a pager. up shows more of a list.",
        Verb.DRAG to "Move the element of at onto the element of to, such as the hand of a clock dial onto a number.",
        Verb.SET to "Move the slider or range control of at to level. The screen block shows level=N range=A..B for that control.",
        Verb.KEY to "Press the back key or the enter key. Enter can send a form, so it needs irreversible.",
        Verb.DONE to "The repair steps that already ran with the result done reached the purpose of the failed step. The phone ends the failed step and continues the plan. done never ends a reach step: the phone ends a reach step when its goal shows. For a peek step, answer done when the screens that its purpose names showed. done ends the look, and the phone goes back to the list.",
        Verb.ESCALATE to "Stop and give the step back to the planner, with why as the cause.",
    )

    val verbs: List<Verb> = verbs(Language.LAST_VERSION)
    val answer: Map<String, Any?> = answer(Language.LAST_VERSION)
    val guide: List<Map<String, Any?>> = guide(Language.LAST_VERSION)

    fun verbs(version: Int): List<Verb> = Verb.forVersion(version).filter { Writer.LOCAL in it.writers && it != Verb.OPEN }

    fun answer(version: Int): Map<String, Any?> =
        StepSchema.closed(linkedMapOf(STEP to StepSchema.anyOf(StepSchema.steps(Writer.LOCAL, version, verbs(version)::contains))))

    fun guide(version: Int): List<Map<String, Any?>> = StepSchema.fields(Writer.LOCAL, version).filterKeys(verbs(version)::contains).map { (verb, fields) ->
        linkedMapOf(NAME to verb.wire, DESCRIPTION to descriptions.getValue(verb), KEYS to StepSchema.closed(fields))
    }
}
