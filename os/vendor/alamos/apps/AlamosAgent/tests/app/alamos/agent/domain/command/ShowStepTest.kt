package app.alamos.agent.domain.command

import app.alamos.agent.domain.json.JsonText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ShowStepTest {
    private val maps = "com.example.maps"
    private val notes = "com.example.notes"
    private val check = PlanCheck({ setOf(maps, notes) })
    private val show = "{\"do\":\"show\"}"
    private val search = "{\"do\":\"reach\",\"goal\":{\"shown\":\"Route\"},\"class\":\"read\"}"

    private fun open(app: String = maps) = "{\"do\":\"open\",\"app\":\"$app\"}"

    private fun noted(step: String, index: Int, screen: String) =
        step.dropLast(1) + ",\"id\":\"s$index\",\"screen\":\"$screen\",\"after\":[],\"purpose\":\"Show the route\"}"

    private fun plan(vararg steps: Pair<String, String>, version: Int = Language.SHOW_VERSION) = JsonText.read(
        "{\"v\":$version,\"task\":\"Show the route\",\"steps\":[" +
            steps.withIndex().joinToString(",") { (index, step) -> noted(step.first, index, step.second) } + "]}",
    )

    private fun valid(raw: Any?) = assertIs<PlanCheckResult.Valid>(check.check(raw)).plan

    private fun errors(raw: Any?) = assertIs<PlanCheckResult.Invalid>(check.check(raw)).errors

    @Test
    fun `show is the last step of a plan and names no control and no goal`() {
        val plan = valid(plan(open() to "main", search to "main", show to "main"))

        assertEquals(Step.Show, plan.steps[2])
        assertEquals(Verb.SHOW, plan.steps[2].verb)
        assertEquals(StepClass.READ, plan.steps[2].stepClass)
        assertTrue(plan.endsOnMainScreen)
    }

    @Test
    fun `show starts after each other step of the plan, also the steps of another screen`() {
        val plan = valid(plan(open() to "main", open(notes) to "second", search to "main", show to "second"))

        assertEquals(setOf(0, 1, 2), plan.graph.dependencies(3))
    }

    @Test
    fun `a plan refuses show before its last step`() {
        val found = errors(plan(open() to "main", show to "main", search to "main"))

        assertEquals(listOf("steps[1]" + CheckText.SHOW_LAST), found)
    }

    @Test
    fun `show needs an open app on its screen`() {
        val found = errors(plan(open() to "main", show to "second"))

        assertEquals(listOf("steps[1]" + CheckText.NEEDS_SCREEN_OPEN), found)
    }

    @Test
    fun `show has no at`() {
        val found = errors(plan(open() to "main", "{\"do\":\"show\",\"at\":\"Route\"}" to "main"))

        assertTrue(found.single().startsWith("steps[1]" + CheckText.UNKNOWN_KEY), found.toString())
    }

    @Test
    fun `language version 9 has no show`() {
        val found = errors(plan(open() to "main", show to "main", version = Language.REACH_VERSION))

        assertTrue(found.single().startsWith("steps[1].do" + CheckText.UNKNOWN_VERB), found.toString())
    }

    @Test
    fun `a plan without show does not end on the main screen`() {
        assertEquals(false, valid(plan(open() to "main", search to "main")).endsOnMainScreen)
    }

    @Test
    fun `the plan wire keeps a show step`() {
        val plan = valid(plan(open() to "main", show to "main"))

        assertEquals(plan, PlanWire.read(PlanWire.storable(plan)))
    }

    @Test
    fun `the command table tells the planner what show does`() {
        val table = CommandTable.text(Language.SHOW_VERSION)

        assertTrue("{\"do\":\"show\",\"id\":ID,\"screen\":SCREEN,\"after\":[ID,...],\"purpose\":PURPOSE}" in table, table)
        assertFalse("\"show\"" in CommandTable.text(Language.REACH_VERSION))
    }
}
