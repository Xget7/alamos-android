package app.alamos.agent.domain.command

import app.alamos.agent.domain.executor.ScreenMatch
import app.alamos.agent.domain.orchestrator.CloudPlanWire
import app.alamos.agent.domain.json.JsonText
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExpenseFixturePlanTest {
    private val mercury = PackageName("app.alamos.expense.mercury")
    private val photos = PackageName("app.alamos.expense.photos")
    private val bank = ScreenName("bank")
    private val gallery = ScreenName("gallery")
    private val check = PlanCheck({ setOf(mercury.name, photos.name) })
    private val fixtures = File(System.getProperty("alamos.test.fixtures", "tools/alamos/fixtures/expense"))

    private val firstRow = "Lyft  Nov 23  \$18.40"
    private val firstPicture = "IMG_1.jpg"
    private val list = shown(
        text("Mercury"), text("Business checking"), row(firstRow), row("Blue Bottle Coffee  Nov 24  \$6.75"),
        row("Grand Hotel  Nov 25  \$212.00"), row("Shell  Nov 26  \$54.20"), row("Bistro Nord  Nov 26  \$96.35"), button("SUBMIT REPORT"),
    )
    private val detail = shown(
        text("Lyft"), text("Nov 23  \$18.40"), text("No receipt"), button("MARK EXPENSED"), button("ATTACH RECEIPT"), button("BACK"),
    )
    private val picker = shown(
        text("Select a receipt"), picture(firstPicture), picture("IMG_2.jpg"), picture("IMG_3.jpg"), picture("IMG_4.jpg"),
    )
    private val attached = shown(
        text("Lyft"), text("Nov 23  \$18.40"), text("Receipt IMG_1.jpg"), button("MARK EXPENSED"), button("BACK"),
    )
    private val expensed = shown(
        text("Lyft"), text("Nov 23  \$18.40"), text("Receipt IMG_1.jpg"), text("Expensed"), button("BACK"),
    )
    private val listAfter = shown(
        text("Mercury"), text("Business checking"), row("$firstRow  receipt  expensed"), row("Blue Bottle Coffee  Nov 24  \$6.75"),
        row("Grand Hotel  Nov 25  \$212.00"), row("Shell  Nov 26  \$54.20"), row("Bistro Nord  Nov 26  \$96.35"), button("SUBMIT REPORT"),
    )
    private val loopWalk = listOf(list, detail, picker, attached, expensed, listAfter)

    private fun text(label: String) = Element(0, Role.TXT, emptySet(), text = label)

    private fun row(label: String) = Element(0, Role.ITEM, setOf(Flag.TAP), text = label)

    private fun button(label: String) = Element(0, Role.BTN, setOf(Flag.TAP), text = label)

    private fun picture(name: String) = Element(0, Role.IMG, setOf(Flag.TAP), description = name)

    private fun shown(vararg elements: Element) =
        Screen(mercury, elements.mapIndexed { index, element -> element.copy(handle = index + 1) })

    private fun pairLabel(shown: String) = assertNotNull(LabelCleaner.target(LabelCleaner.whole(shown)))

    private fun plan(version: Int): Plan {
        val raw = if (version == Language.GRAPH_VERSION) {
            val wire = JsonText.read(File(fixtures, "plan.json").readText()) as Map<*, *>
            assertNotNull(CloudPlanWire.decode(wire))
        } else JsonText.read(File(fixtures, "plan-v$version.json").readText())
        return assertIs<PlanCheckResult.Valid>(check.check(raw)).plan
    }

    @Test
    fun `only attaching a receipt and marking the expense write data in either fixture`() {
        for (version in listOf(4, 5)) {
            val loop = plan(version).steps.dropWhile { it != Step.EachMatch }.drop(1)
            assertEquals(listOf(StepClass.READ, StepClass.READ, StepClass.REVERSIBLE, StepClass.REVERSIBLE, StepClass.READ),
                loop.map { it.stepClass })
            val buttons = loop.filterIsInstance<Step.Tap>().map { it.at.label }
            assertEquals(listOf("ATTACH RECEIPT", "MARK EXPENSED", "BACK"), buttons)
        }
    }

    @Test
    fun `the receipt plan can resume after a restart, also from its stored copy, in both fixture versions`() {
        val plan = plan(5)
        val stored = assertIs<PlanCheckResult.Valid>(check.check(JsonText.read(JsonText.write(PlanWire.toWire(plan))))).plan

        assertTrue(plan.canReconcileReceipts && plan.canResume)
        assertTrue(stored.canReconcileReceipts && stored.canResume)
        assertTrue(plan(4).canReconcileReceipts)
    }

    @Test
    fun `the version 4 fixture plan passes the checker and uses one screen`() {
        val plan = plan(4)

        assertEquals(4, plan.version)
        assertEquals(listOf(ScreenName.MAIN), plan.screens)
        assertTrue(plan.graph.sequential)
        assertNull(plan.task)
    }

    @Test
    fun `the version 5 fixture plan reads two screens with no order between them and joins the results`() {
        val plan = plan(5)
        val ids = plan.graph.nodes.map { it.id }
        fun needs(id: String) = plan.graph.dependencies(ids.indexOf(id)).map { ids[it] }.toSet()

        assertEquals(listOf(bank, gallery), plan.screens)
        assertEquals(listOf(mercury), plan.apps(bank))
        assertEquals(listOf(photos), plan.apps(gallery))
        assertEquals(emptySet(), needs("bank"))
        assertEquals(emptySet(), needs("gallery"))
        assertEquals(setOf("bank"), needs("rows"))
        assertEquals(setOf("gallery"), needs("receipts"))
        assertEquals(setOf("rows", "receipts"), needs("pairs"))
        assertEquals(setOf("pairs", "rows"), needs("loop"))
        assertEquals(Step.Match, plan.steps[ids.indexOf("pairs")])
        assertEquals(plan, PlanWire.read(JsonText.read(JsonText.write(PlanWire.toWire(plan)))))
    }

    @Test
    fun `the version 5 fixture plan states the task, each purpose and the evidence of the screen changes`() {
        val plan = plan(5)
        val ids = plan.graph.nodes.map { it.id }
        fun goal(id: String) = plan.steps[ids.indexOf(id)].goal

        assertEquals("Attach each receipt of the trip to its Mercury transaction and mark it expensed", plan.task)
        assertTrue(plan.graph.nodes.all { !it.purpose.isNullOrBlank() })
        assertEquals(
            WrittenGoal.Shown(Label("ATTACH RECEIPT"), Evidence(Role.BTN, Label("No receipt"))),
            goal("detail"),
        )
        assertEquals(
            WrittenGoal.Shown(Label("SUBMIT REPORT"), Evidence(Role.BTN, Label("Business checking"))),
            goal("list"),
        )
    }

    @Test
    fun `each loop step of the fixture plans finds its target and proves its goal on the screens that the device reports`() {
        for (version in listOf(4, 5)) {
            val loop = plan(version).steps.dropWhile { it != Step.EachMatch }.drop(1)

            assertEquals(loopWalk.size - 1, loop.size)
            loop.forEachIndexed { index, written ->
                val step = when (written) {
                    is Step.TapMatch -> written.on(pairLabel(if (written.side == MatchSide.ROW) firstRow else firstPicture))
                    else -> assertIs<Step.Tap>(written)
                }
                val place = "version $version loop step ${index + 1}"

                assertEquals(1, ScreenMatch.targets(loopWalk[index], step.at, Verb.TAP).size, place)
                assertFalse(ScreenMatch.holds(step.goal, loopWalk[index], mercury), place)
                assertTrue(ScreenMatch.holds(step.goal, loopWalk[index + 1], mercury), place)
            }
        }
    }
}
