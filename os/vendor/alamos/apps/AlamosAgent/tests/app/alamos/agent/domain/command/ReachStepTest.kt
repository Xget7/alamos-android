package app.alamos.agent.domain.command

import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.orchestrator.CloudPlanWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ReachStepTest {
    private val clock = "com.android.deskclock"
    private val check = PlanCheck({ setOf(clock) })
    private val alarm = "{\"do\":\"reach\",\"goal\":{\"shown\":\"7:30 AM\"},\"class\":\"reversible\"}"

    private fun purposed(step: String) = step.dropLast(1) + ",\"id\":\"s${step.hashCode().toUInt()}\",\"screen\":\"main\",\"after\":[],\"purpose\":\"Set an alarm for 7:30 AM and save it\"}"

    private fun plan(vararg steps: String, version: Int = Language.REACH_VERSION) = JsonText.read(
        "{\"v\":$version,\"task\":\"Set an alarm\",\"steps\":[${(listOf(open()) + steps).joinToString(",", transform = ::purposed)}]}",
    )

    private fun open() = "{\"do\":\"open\",\"app\":\"$clock\"}"

    private fun valid(raw: Any?) = assertIs<PlanCheckResult.Valid>(check.check(raw)).plan

    private fun errors(raw: Any?) = assertIs<PlanCheckResult.Invalid>(check.check(raw)).errors

    private fun shown(text: String) = WrittenGoal.Shown(Label(text))

    @Test
    fun `reach names a goal and a class, and no control`() {
        val plan = valid(plan(alarm))

        assertEquals(Step.Reach(shown("7:30 AM"), StepClass.REVERSIBLE), plan.steps[1])
        assertEquals(Verb.REACH, plan.steps[1].verb)
        assertEquals("Set an alarm for 7:30 AM and save it", plan.graph.nodes[1].purpose)
    }

    @Test
    fun `reach has no at`() {
        val found = errors(plan("{\"do\":\"reach\",\"at\":\"Alarm\",\"goal\":{\"shown\":\"7:30 AM\"},\"class\":\"read\"}"))

        assertTrue(found.single().startsWith("steps[1]" + CheckText.UNKNOWN_KEY), found.toString())
    }

    @Test
    fun `reach refuses the class irreversible`() {
        val found = errors(plan("{\"do\":\"reach\",\"goal\":{\"gone\":\"Draft\"},\"class\":\"irreversible\"}"))

        assertEquals(listOf("steps[1].class" + CheckText.REACH_CLASS), found)
    }

    @Test
    fun `reach checks its goal and its class like a tap`() {
        val found = errors(plan("{\"do\":\"reach\",\"goal\":{\"near\":\"Alarm\"},\"class\":\"maybe\"}"))

        assertEquals(listOf("steps[1].goal" + CheckText.goals(Language.REACH_VERSION), "steps[1].class" + CheckText.REACH_CLASS), found)
    }

    @Test
    fun `reach to a switch state is reversible also when the plan writes read`() {
        val step = valid(plan("{\"do\":\"reach\",\"goal\":{\"on\":\"Wi-Fi\"},\"class\":\"read\"}")).steps[1]

        assertEquals(StepClass.REVERSIBLE, step.stepClass)
    }

    @Test
    fun `reach needs an open app on its screen`() {
        val found = errors(JsonText.read(
            "{\"v\":${Language.REACH_VERSION},\"task\":\"Set an alarm\",\"steps\":[${purposed(open())}," +
                "${alarm.dropLast(1)},\"id\":\"r\",\"screen\":\"other\",\"after\":[],\"purpose\":\"Set the alarm\"}]}",
        ))

        assertEquals(listOf("steps[1]" + CheckText.NEEDS_SCREEN_OPEN), found)
    }

    @Test
    fun `reach is not a step of version 8`() {
        val found = errors(plan(alarm, version = Language.REPAIR_VERSION))

        assertTrue(found.single().contains(CheckText.UNKNOWN_VERB), found.toString())
    }

    @Test
    fun `reach is refused in a plan with each_match or wait_code`() {
        val withCode = errors(JsonText.read(
            "{\"v\":${Language.REACH_VERSION},\"task\":\"Set an alarm\",\"steps\":[${purposed(open())},${purposed(alarm)}," +
                "{\"do\":\"wait_code\",\"id\":\"code\",\"after\":[],\"purpose\":\"Wait for the code\"}]}",
        ))

        assertEquals(listOf("steps[1]" + CheckText.REACH_ALONE), withCode)
    }

    @Test
    fun `a reach step round trips through the journal and the cloud wire`() {
        val plan = valid(plan(alarm, "{\"do\":\"reach\",\"goal\":{\"off\":\"Vibrate\"},\"class\":\"reversible\"}"))

        assertEquals(plan, PlanWire.read(PlanWire.storable(plan)))
        assertEquals(plan, valid(JsonText.read(JsonText.write(PlanWire.toWire(plan)))))
        val cloud = valid(CloudPlanWire.decode((plan(alarm) as Map<*, *>) + ("v" to 1L)))
        assertEquals(Language.LAST_VERSION, cloud.version)
        assertIs<Step.Reach>(cloud.steps[1])
    }

    @Test
    fun `the claude schema gives reach the classes read and reversible only`() {
        val schema = ClaudeSchema.plan(Language.REACH_VERSION)
        val steps = ((schema["properties"] as Map<*, *>)[Key.STEPS] as Map<*, *>)["items"] as Map<*, *>
        val reach = (steps["anyOf"] as List<*>).map { it as Map<*, *> }.single {
            ((it["properties"] as Map<*, *>)[Key.DO] as Map<*, *>)["const"] == Verb.REACH.wire
        }
        val properties = reach["properties"] as Map<*, *>

        assertEquals(listOf(Key.DO, Key.ID, Key.GOAL, Key.CLASS, Key.SCREEN, Key.AFTER, Key.PURPOSE), properties.keys.toList())
        assertEquals(listOf("read", "reversible"), (properties[Key.CLASS] as Map<*, *>)["enum"])
        assertFalse("\"reach\"" in JsonText.write(ClaudeSchema.plan(Language.REPAIR_VERSION)))
    }

    @Test
    fun `the table names reach with its two classes, and the local model never writes reach`() {
        val table = CommandTable.text(Language.REACH_VERSION)

        assertTrue("{\"do\":\"reach\",\"id\":ID,\"goal\":GOAL,\"class\":\"read\"|\"reversible\",\"screen\":SCREEN,\"after\":[ID,...],\"purpose\":PURPOSE}" in table, table)
        assertFalse("\"reach\"" in CommandTable.text(Language.REPAIR_VERSION))
        assertFalse(Verb.REACH in RepairSchema.verbs)
        assertFalse("\"reach\"" in JsonText.write(RepairSchema.answer))
    }

    @Test
    fun `the table keeps no recipe for one kind of screen`() {
        val table = CommandTable.text(Language.REACH_VERSION)

        assertFalse("time picker" in table, table)
        assertFalse("Switch to text input mode" in table, table)
    }

    @Test
    fun `done never completes a reach step`() {
        val screen = ScreenBlock.of(Screen(PackageName(clock), listOf(Element(1, Role.BTN, setOf(Flag.TAP), text = "Save"))))

        val reach = check.repair(JsonText.read("{\"do\":\"done\"}"), screen, PackageName(clock), StepClass.REVERSIBLE, repairDone = true, reach = true)
        val repair = check.repair(JsonText.read("{\"do\":\"done\"}"), screen, PackageName(clock), StepClass.REVERSIBLE, repairDone = true)

        assertEquals(RepairCheckResult.Invalid(listOf(RepairSchema.STEP + CheckText.REACH_DONE)), reach)
        assertEquals(RepairCheckResult.Done, repair)
    }
}
