package app.alamos.agent.domain.command

import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.orchestrator.CloudPlanWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GestureStepTest {
    private val clock = "com.android.deskclock"
    private val check = PlanCheck({ setOf(clock) })

    private fun purposed(step: String) = step.dropLast(1) + ",\"id\":\"s${step.hashCode().toUInt()}\",\"screen\":\"main\",\"after\":[],\"purpose\":\"Do the step\"}"

    private fun plan(vararg steps: String, version: Int = 7) = JsonText.read(
        "{\"v\":$version,\"task\":\"Set an alarm\",\"steps\":[${(listOf(open()) + steps).joinToString(",", transform = ::purposed)}]}",
    )

    private fun open() = "{\"do\":\"open\",\"app\":\"$clock\"}"

    private fun valid(raw: Any?) = assertIs<PlanCheckResult.Valid>(check.check(raw)).plan

    private fun errors(raw: Any?) = assertIs<PlanCheckResult.Invalid>(check.check(raw)).errors

    private fun second(raw: Any?) = valid(raw).steps[1]

    private fun label(text: String) = At.Named(Label(text))

    @Test
    fun `a long press acts on a label and gets its class by the rule of a tap`() {
        val step = second(plan("{\"do\":\"long_press\",\"at\":\"7:00 AM\",\"goal\":{\"shown\":\"Delete\"},\"class\":\"read\"}"))

        assertEquals(Step.Gesture(Motion.LongPress, label("7:00 AM"), WrittenGoal.Shown(Label("Delete")), StepClass.READ), step)
        assertEquals(Verb.LONG_PRESS, step.verb)
    }

    @Test
    fun `a gesture on a control that cannot be undone needs the class irreversible`() {
        val step = second(plan("{\"do\":\"double_tap\",\"at\":\"Delete\",\"goal\":{\"gone\":\"Delete\"},\"class\":\"read\"}"))

        assertEquals(StepClass.IRREVERSIBLE, step.stepClass)
    }

    @Test
    fun `a gesture goal that shows its own target is refused`() {
        val found = errors(plan("{\"do\":\"long_press\",\"at\":\"Alarm\",\"goal\":{\"shown\":\"Alarm\"},\"class\":\"read\"}"))

        assertTrue(found.single().endsWith(CheckText.SHOWS_TARGET))
    }

    @Test
    fun `a swipe names the element and the direction that the finger moves`() {
        val step = second(plan("{\"do\":\"swipe\",\"at\":\"Pages\",\"toward\":\"left\",\"goal\":{\"shown\":\"Timer\"},\"class\":\"read\"}"))

        assertEquals(Step.Gesture(Motion.Swipe(SwipeDirection.LEFT), label("Pages"), WrittenGoal.Shown(Label("Timer")), StepClass.READ), step)
    }

    @Test
    fun `a swipe needs one of the four directions`() {
        val found = errors(plan("{\"do\":\"swipe\",\"at\":\"Pages\",\"toward\":\"forward\",\"goal\":{\"shown\":\"Timer\"},\"class\":\"read\"}"))

        assertEquals(listOf("steps[1].toward" + CheckText.NEEDS_TOWARD), found)
    }

    @Test
    fun `a drag moves one element onto another element`() {
        val step = second(plan("{\"do\":\"drag\",\"at\":\"6\",\"to\":\"7\",\"goal\":{\"selected\":\"7\"},\"class\":\"read\"}"))

        assertEquals(Step.Gesture(Motion.Drag(label("7")), label("6"), WrittenGoal.Selected(Label("7")), StepClass.READ), step)
    }

    @Test
    fun `a drag onto a control that cannot be undone needs the class irreversible`() {
        val step = second(plan("{\"do\":\"drag\",\"at\":\"Old note\",\"to\":\"Delete\",\"goal\":{\"gone\":\"Old note\"},\"class\":\"read\"}"))

        assertEquals(StepClass.IRREVERSIBLE, step.stepClass)
    }

    @Test
    fun `set moves a range control to a whole number level and checks that level itself`() {
        val step = second(plan("{\"do\":\"set\",\"at\":\"Media volume\",\"level\":0}"))

        assertEquals(Step.SetLevel(label("Media volume"), 0), step)
        assertEquals(Goal.Level(0), step.goal)
        assertEquals(StepClass.REVERSIBLE, step.stepClass)
    }

    @Test
    fun `set needs a whole number level`() {
        val found = errors(plan("{\"do\":\"set\",\"at\":\"Brightness\",\"level\":\"high\"}"))

        assertEquals(listOf("steps[1].level" + CheckText.NEEDS_LEVEL), found)
    }

    @Test
    fun `back is a read key and enter can send so it is irreversible`() {
        val back = second(plan("{\"do\":\"key\",\"key\":\"back\",\"goal\":{\"shown\":\"Alarm\"},\"class\":\"read\"}"))
        val enter = second(plan("{\"do\":\"key\",\"key\":\"enter\",\"goal\":{\"shown\":\"Results\"},\"class\":\"read\"}"))

        assertEquals(Step.Press(DeviceKey.BACK, WrittenGoal.Shown(Label("Alarm")), StepClass.READ), back)
        assertEquals(StepClass.IRREVERSIBLE, enter.stepClass)
    }

    @Test
    fun `a tap can wait until its own target is selected`() {
        val step = second(plan("{\"do\":\"tap\",\"at\":\"35\",\"goal\":{\"selected\":\"35\"},\"class\":\"read\"}"))

        assertEquals(Step.Tap(label("35"), WrittenGoal.Selected(Label("35")), StepClass.READ), step)
    }

    @Test
    fun `type with empty text clears the field`() {
        val step = second(plan("{\"do\":\"type\",\"at\":\"Search\",\"text\":\"\"}"))

        assertEquals(Step.Type(label("Search"), ""), step)
    }

    @Test
    fun `version 6 keeps its verbs, its goals and its text rule`() {
        val gesture = errors(plan("{\"do\":\"long_press\",\"at\":\"Alarm\",\"goal\":{\"shown\":\"Delete\"},\"class\":\"read\"}", version = 6))
        val selected = errors(plan("{\"do\":\"tap\",\"at\":\"35\",\"goal\":{\"selected\":\"35\"},\"class\":\"read\"}", version = 6))
        val empty = errors(plan("{\"do\":\"type\",\"at\":\"Search\",\"text\":\"\"}", version = 6))

        assertTrue(gesture.single().contains(CheckText.UNKNOWN_VERB))
        assertEquals(listOf("steps[1].goal" + CheckText.goals(6)), selected)
        assertEquals(listOf("steps[1].text" + CheckText.NEEDS_TEXT), empty)
    }

    @Test
    fun `an order or pay label needs the order or pay right for every gesture`() {
        val found = errors(plan("{\"do\":\"drag\",\"at\":\"Item\",\"to\":\"Buy now\",\"goal\":{\"shown\":\"Cart\"},\"class\":\"irreversible\"}"))

        assertEquals(listOf("steps[1].to" + CheckText.ORDER_OR_PAY_REFUSED), found)
    }

    @Test
    fun `every version 7 step round trips through the journal`() {
        val plan = valid(plan(
            "{\"do\":\"long_press\",\"at\":\"7:00 AM\",\"goal\":{\"shown\":\"Delete\"},\"class\":\"read\"}",
            "{\"do\":\"double_tap\",\"at\":\"Map\",\"goal\":{\"shown\":\"Zoom out\"},\"class\":\"read\"}",
            "{\"do\":\"swipe\",\"at\":\"Pages\",\"toward\":\"up\",\"goal\":{\"shown\":\"Timer\"},\"class\":\"read\"}",
            "{\"do\":\"drag\",\"at\":\"6\",\"to\":\"7\",\"goal\":{\"selected\":\"7\"},\"class\":\"read\"}",
            "{\"do\":\"set\",\"at\":\"Media volume\",\"level\":3}",
            "{\"do\":\"key\",\"key\":\"back\",\"goal\":{\"shown\":\"Alarm\"},\"class\":\"read\"}",
            "{\"do\":\"type\",\"at\":\"Search\",\"text\":\"\"}",
        ))

        assertEquals(plan, PlanWire.read(PlanWire.storable(plan)))
        assertEquals(plan, valid(JsonText.read(JsonText.write(PlanWire.toWire(plan)))))
    }

    @Test
    fun `the cloud plan reads as the newest device version`() {
        val cloud = (plan("{\"do\":\"set\",\"at\":\"Media volume\",\"level\":3}") as Map<*, *>) + ("v" to 1L)

        val plan = valid(CloudPlanWire.decode(cloud))

        assertEquals(Language.LAST_VERSION, plan.version)
        assertEquals(1, CloudPlanWire.encode(plan)?.get("v"))
    }

    @Test
    fun `the table and the schema of version 7 name each gesture and the selected goal`() {
        val table = CommandTable.text(7)
        val schema = JsonText.write(ClaudeSchema.plan(7))

        listOf("long_press", "double_tap", "swipe", "drag", "set", "key", "selected", "toward", "level").forEach {
            assertTrue("\"$it\"" in table, it)
            assertTrue("\"$it\"" in schema, it)
        }
        assertTrue("\"selected\"" !in CommandTable.text(6))
        assertTrue("\"selected\"" !in JsonText.write(ClaudeSchema.plan(6)))
    }
}
