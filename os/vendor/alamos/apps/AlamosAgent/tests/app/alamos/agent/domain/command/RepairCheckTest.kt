package app.alamos.agent.domain.command

import app.alamos.agent.domain.json.JsonText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RepairCheckTest {
    private val clock = "com.android.deskclock"
    private val messaging = "com.google.android.apps.messaging"
    private val check = PlanCheck({ setOf(clock, messaging) })
    private val lane = PackageName(clock)

    private val picker = ScreenBlock.of(
        Screen(
            lane,
            listOf(
                Element(1, Role.BTN, setOf(Flag.TAP), text = "7"),
                Element(2, Role.CHK, setOf(Flag.TAP), text = "PM"),
                Element(3, Role.BTN, setOf(Flag.TAP), description = "Switch to text input mode for the time input."),
                Element(4, Role.EDIT, setOf(Flag.TAP, Flag.PASSWORD), hint = "PIN"),
                Element(5, Role.BTN, setOf(Flag.TAP), text = "Delete"),
                Element(6, Role.ITEM, setOf(Flag.TAP), text = "9:00 AM"),
                Element(7, Role.CHK, setOf(Flag.TAP, Flag.OFF)),
            ),
        ),
    )

    private fun repair(json: String, ceiling: StepClass = StepClass.REVERSIBLE, repairDone: Boolean = true) =
        check.repair(JsonText.read(json), picker, lane, ceiling, repairDone)

    private fun errors(json: String, ceiling: StepClass = StepClass.REVERSIBLE) =
        assertIs<RepairCheckResult.Invalid>(repair(json, ceiling)).errors

    @Test
    fun `a repair step uses an element number of the screen it was asked on`() {
        val step = assertIs<RepairCheckResult.Valid>(repair("""{"do":"tap","at":3,"goal":{"shown":"hour"},"class":"read"}""")).step

        assertEquals(At.Number(3, picker.numbered[2]), assertIs<Step.Tap>(step).at)
    }

    @Test
    fun `a repair step uses each local verb on the screen of its lane`() {
        listOf(
            """{"do":"tap","at":"PM","goal":{"on":"PM"},"class":"reversible"}""",
            """{"do":"type","at":"hour","text":"7"}""",
            """{"do":"scroll","direction":"forward","goal":{"shown":"Bedtime"}}""",
            """{"do":"long_press","at":"Alarm","goal":{"shown":"Delete"},"class":"read"}""",
            """{"do":"double_tap","at":"Map","goal":{"shown":"Zoom"},"class":"read"}""",
            """{"do":"swipe","at":"Alarms","toward":"up","goal":{"shown":"7:30 AM"},"class":"read"}""",
            """{"do":"drag","at":"Hand","to":"7","goal":{"selected":"7"},"class":"read"}""",
            """{"do":"set","at":"Volume","level":3}""",
            """{"do":"key","key":"back","goal":{"shown":"Alarms"},"class":"read"}""",
        ).forEach { assertIs<RepairCheckResult.Valid>(repair(it), it) }
    }

    @Test
    fun `an on or off goal needs one check box with that label on the screen, because the phone reads the state from it`() {
        val expected = "step.goal.on: no single check box of the screen has this label, so the phone cannot see its state. " +
            "Use a goal that the next screen shows, or escalate."

        assertEquals(listOf(expected), errors("""{"do":"tap","at":7,"goal":{"on":"9:00 AM"},"class":"reversible"}"""))
        assertEquals(listOf(expected.replace(".on:", ".off:")), errors("""{"do":"tap","at":7,"goal":{"off":"9:00 AM"},"class":"reversible"}"""))
        assertIs<RepairCheckResult.Valid>(repair("""{"do":"tap","at":2,"goal":{"on":"PM"},"class":"reversible"}"""))
    }

    @Test
    fun `escalate gives its cause and no step`() {
        assertEquals(Cause.NO_WAY, assertIs<RepairCheckResult.Escalate>(repair("""{"do":"escalate","why":"no_way"}""")).cause)
        assertEquals(Cause.UNSAFE, assertIs<RepairCheckResult.Escalate>(repair("""{"do":"escalate","why":"unsafe"}""")).cause)
        assertTrue(errors("""{"do":"escalate","why":"tired"}""").single().startsWith("step.why"))
    }

    @Test
    fun `done says that the repair steps reached the purpose of the failed step`() {
        assertIs<RepairCheckResult.Done>(repair("""{"do":"done"}"""))
        assertTrue(errors("""{"do":"done","why":"no_way"}""").single().startsWith("step: unknown key"))
    }

    @Test
    fun `done is rejected while no tried repair step has the result done`() {
        val errors = assertIs<RepairCheckResult.Invalid>(repair("""{"do":"done"}""", repairDone = false)).errors

        assertEquals(listOf("step: done needs a tried repair step with the result done."), errors)
    }

    @Test
    fun `a repair never opens an app, because the app of its lane is already in front`() {
        assertTrue(errors("""{"do":"open","app":"$clock"}""").single().startsWith("step.do"))
        assertTrue(errors("""{"do":"open","app":"$messaging"}""").single().startsWith("step.do"))
    }

    @Test
    fun `a repair writes only the verbs of the local model`() {
        listOf(
            """{"do":"read_rows"}""",
            """{"do":"call","app":"$clock","function":"f","args":[],"class":"read"}""",
            """{"do":"wait_code"}""",
        ).forEach { assertTrue(errors(it).single().startsWith("step.do"), it) }
    }

    @Test
    fun `a repair step has no graph keys`() {
        assertTrue(errors("""{"do":"tap","id":"a","at":"PM","goal":{"shown":"x"},"class":"read"}""").single().startsWith("step: unknown key"))
    }

    @Test
    fun `a repair step never has a higher class than its ceiling, also when the class rule raises it`() {
        assertIs<RepairCheckResult.Valid>(repair("""{"do":"tap","at":"PM","goal":{"shown":"x"},"class":"read"}""", StepClass.READ))
        assertTrue(errors("""{"do":"tap","at":"PM","goal":{"on":"PM"},"class":"read"}""", StepClass.READ).single().startsWith("step.class"))
        assertTrue(errors("""{"do":"type","at":"hour","text":"7"}""", StepClass.READ).single().startsWith("step.class"))
        assertTrue(errors("""{"do":"tap","at":5,"goal":{"shown":"x"},"class":"read"}""").single().startsWith("step.class"))
        assertTrue(errors("""{"do":"key","key":"enter","goal":{"shown":"x"},"class":"irreversible"}""").single().startsWith("step.class"))
    }

    @Test
    fun `a repair never taps a control that empties or discards, because its effect cannot be undone`() {
        listOf("Empty trash", "Discard draft", "Vaciar papelera", "Descartar borrador").forEach { label ->
            val screen = ScreenBlock.of(Screen(lane, listOf(Element(1, Role.BTN, setOf(Flag.TAP), text = label))))
            val result = check.repair(JsonText.read("""{"do":"tap","at":1,"goal":{"shown":"x"},"class":"read"}"""), screen, lane, StepClass.REVERSIBLE, true)

            assertTrue(assertIs<RepairCheckResult.Invalid>(result, label).errors.single().startsWith("step.class"), label)
        }
    }

    @Test
    fun `a repair never types into a password field and never orders or pays without Allow All`() {
        assertTrue(errors("""{"do":"type","at":4,"text":"1234"}""").single().startsWith("step.at"))
        assertTrue(errors("""{"do":"tap","at":"Pay now","goal":{"shown":"x"},"class":"irreversible"}""").first().startsWith("step.at"))
    }

    @Test
    fun `a repair answer that is not one step object is invalid`() {
        assertIs<RepairCheckResult.Invalid>(check.repair(listOf(1), picker, lane, StepClass.REVERSIBLE, true))
        assertIs<RepairCheckResult.Invalid>(check.repair(null, picker, lane, StepClass.REVERSIBLE, true))
    }
}
