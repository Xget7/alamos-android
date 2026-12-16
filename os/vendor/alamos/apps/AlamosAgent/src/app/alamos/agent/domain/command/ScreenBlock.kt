package app.alamos.agent.domain.command

internal class ScreenBlock private constructor(val numbered: List<Element>, val lines: List<String>, val text: String) {
    companion object {
        private const val OPEN = "<screen untrusted=\"true\""
        private const val APP = " app=\""
        private const val CLOSE = "</screen>"
        private const val MORE = "more "
        private const val LEVEL = "level="
        private const val RANGE = "range="
        private const val THROUGH = ".."

        /** The labels match the targets and goals of a plan, so a long label is cut. */
        fun of(screen: Screen): ScreenBlock = block(screen, Element::label)

        /** The labels are evidence for a person or a model that reads the result, so each one is whole. */
        fun whole(screen: Screen): ScreenBlock = block(screen, Element::fullLabel)

        private fun block(screen: Screen, label: (Element) -> String?): ScreenBlock {
            val numbered = screen.listed.take(Limits.SCREEN_LINES)
            val lines = numbered.mapIndexed { index, element -> line(index + 1, element, label(element)) }
            val left = screen.listed.size - numbered.size
            val app = screen.app?.name?.let(LabelCleaner::clean)?.takeIf { it.isNotEmpty() }
            val all = buildList {
                add(OPEN + (app?.let { APP + it + "\"" } ?: "") + ">")
                addAll(lines)
                if (left > 0) add(MORE + left)
                add(CLOSE)
            }
            return ScreenBlock(numbered, lines, all.joinToString("\n"))
        }

        private fun line(number: Int, element: Element, label: String?): String {
            val fields = mutableListOf(number.toString(), element.role.wire)
            label?.let { fields += "\"$it\"" }
            val flags = Flag.entries.filter { it in element.flags }
            if (flags.isNotEmpty()) fields += flags.joinToString(",", "[", "]") { it.wire }
            element.range?.let { fields += LEVEL + number(it.now) + " " + RANGE + number(it.min) + THROUGH + number(it.max) }
            return fields.joinToString(" ")
        }

        private fun number(value: Float): String =
            if (value == Math.round(value).toFloat()) Math.round(value).toString() else value.toString()
    }
}
