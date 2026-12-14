package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Evidence
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.WrittenGoal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EvidenceGoalTest {
    private val mercury = PackageName("app.alamos.expense.mercury")
    private val lyft = "Lyft Nov 23 \$18.40"
    private val goal = WrittenGoal.Shown(Label("Attach receipt"), Evidence(Role.BTN, Label(lyft)))
    private val button = Element(2, Role.BTN, setOf(Flag.TAP), text = "Attach receipt")

    private fun detail(row: String, vararg controls: Element, app: PackageName = mercury) =
        Screen(app, listOf(Element(1, Role.TXT, emptySet(), text = row)) + controls)

    @Test
    fun `one enabled control of the role proves the goal in the app and beside the item only`() {
        val cases = listOf(
            Triple("actionable button", detail(lyft, button), true),
            Triple("toast", detail(lyft, button.copy(role = Role.TXT, flags = emptySet())), false),
            Triple("wrong transaction", detail("Cafe Nov 23 \$6.75", button), false),
            Triple("wrong app", detail(lyft, button, app = PackageName("other.app")), false),
            Triple("two controls", detail(lyft, button, button.copy(handle = 3)), false),
            Triple("disabled", detail(lyft, button.copy(flags = setOf(Flag.TAP, Flag.DISABLED))), false),
        )

        cases.forEach { (name, screen, expected) -> assertEquals(expected, ScreenMatch.holds(goal, screen, mercury), name) }
    }

    @Test
    fun `the control does not name its own item, and a goal with no evidence keeps the label rule`() {
        val plain = WrittenGoal.Shown(Label("Attach receipt"))
        val own = WrittenGoal.Shown(Label("Attach receipt"), Evidence(Role.BTN, Label("Attach receipt")))

        assertEquals(false, ScreenMatch.holds(own, Screen(mercury, listOf(button)), mercury))
        assertEquals(false, ScreenMatch.holds(goal, detail(lyft, button)))
        assertTrue(ScreenMatch.holds(plain, detail("Cafe Nov 23 \$6.75", button.copy(role = Role.TXT, flags = emptySet()))))
    }
}
