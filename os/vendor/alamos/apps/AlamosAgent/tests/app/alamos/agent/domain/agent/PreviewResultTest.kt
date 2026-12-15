package app.alamos.agent.domain.agent

import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScreenBlock
import app.alamos.agent.domain.command.Verb
import app.alamos.agent.domain.executor.Preview
import app.alamos.agent.domain.executor.PreviewMove
import app.alamos.agent.domain.executor.PreviewScreen
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.json.JsonText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PreviewResultTest {
    private val bank = PackageName("app.alamos.expense.mercury")

    private fun button(handle: Int, text: String) = Element(handle, Role.BTN, setOf(Flag.TAP), text = text)

    private val list = ScreenBlock.of(
        Screen(bank, listOf(Element(1, Role.ITEM, setOf(Flag.TAP), text = LYFT), Element(2, Role.ITEM, setOf(Flag.TAP), text = "Hotel  Nov 24  \$212.00"))),
    ).text
    private val detail = ScreenBlock.of(Screen(bank, listOf(Element(10, Role.TXT, emptySet(), text = "Lyft"), button(11, ATTACH)))).text
    private val picker = ScreenBlock.of(Screen(bank, listOf(Element(20, Role.TXT, emptySet(), text = "Select a receipt"), button(21, "CANCEL")))).text

    private fun ended(preview: Preview) =
        JsonText.read(ToolResults.ended(TaskEnd.Ran(RunOutcome.Done, null, preview = preview))) as Map<*, *>

    @Test
    fun `a preview is confirmed and gives each screen under a heading that names the step before it`() {
        val preview = Preview(
            4,
            listOf(
                PreviewScreen(null, list),
                PreviewScreen(PreviewMove(Verb.TAP_ROW, LYFT), detail),
                PreviewScreen(PreviewMove(Verb.TAP, ATTACH), picker),
            ),
            listShown = true,
        )

        assertEquals(
            mapOf(
                "status" to "confirmed",
                "evidence" to "Previewed the first of 4 pairs in 3 screens. Nothing changed.",
                "screen" to "Screen 1 of 3: the list\n$list\nScreen 2 of 3: after tap_row \"$LYFT\"\n$detail\nScreen 3 of 3: after tap \"$ATTACH\"\n$picker",
            ),
            ended(preview),
        )
    }

    @Test
    fun `a preview with no pair says that no pair matched and gives no screen`() {
        assertEquals(
            mapOf("status" to "confirmed", "evidence" to "No row matched a picture. The phone opened no item and changed nothing."),
            ended(Preview(0, emptyList(), listShown = true)),
        )
    }

    @Test
    fun `a preview that does not show the list again says so`() {
        val preview = Preview(1, listOf(PreviewScreen(null, list), PreviewScreen(PreviewMove(Verb.TAP_ROW, LYFT), detail)), listShown = false)

        assertEquals(
            "Previewed the first of 1 pair in 2 screens. Nothing changed. The list did not show again after the back key presses.",
            ended(preview)["evidence"],
        )
    }

    @Test
    fun `a preview stays under the backend limit and drops the last screens first`() {
        val long = "x".repeat(ToolText.MAX_TURN_TOOL_RESULT_CHARS / 3)
        val screens = listOf(PreviewScreen(null, long)) + (1..3).map { PreviewScreen(PreviewMove(Verb.TAP, "Next $it"), long) }

        val result = ended(Preview(2, screens, listShown = true))

        val screen = result["screen"] as String
        assertTrue(screen.length <= ToolText.MAX_TURN_TOOL_RESULT_CHARS, screen.length.toString())
        assertEquals("Screen 1 of 4: the list\n$long\nScreen 2 of 4: after tap \"Next 1\"\n$long", screen)
        assertEquals(
            "Previewed the first of 2 pairs in 4 screens. Nothing changed. The size limit removed the last 2 screens from this result.",
            result["evidence"],
        )
    }

    @Test
    fun `a first screen above the backend limit is cut to the limit`() {
        val long = "x".repeat(ToolText.MAX_TURN_TOOL_RESULT_CHARS * 2)

        val screen = ended(Preview(1, listOf(PreviewScreen(null, long)), listShown = true))["screen"] as String

        assertEquals(ToolText.MAX_TURN_TOOL_RESULT_CHARS, screen.length)
        assertTrue(screen.startsWith("Screen 1 of 1: the list\nxxx"))
    }

    private companion object {
        const val LYFT = "Lyft  Nov 23  \$18.40"
        const val ATTACH = "ATTACH RECEIPT"
    }
}
