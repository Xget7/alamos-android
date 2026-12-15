package app.alamos.agent.domain.command

import app.alamos.agent.domain.json.JsonText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PeekStepTest {
    private val mercury = "app.alamos.expense.mercury"
    private val photos = "app.alamos.expense.photos"
    private val check = PlanCheck({ setOf(mercury, photos) })

    private fun step(json: String, screen: String = "bank") =
        json.dropLast(1) + ",\"screen\":\"$screen\",\"after\":[],\"purpose\":\"Do the step\"}"

    private val head = listOf(
        step("{\"do\":\"open\",\"id\":\"bank\",\"app\":\"$mercury\"}"),
        step("{\"do\":\"open\",\"id\":\"gallery\",\"app\":\"$photos\"}", "gallery"),
        step("{\"do\":\"read_rows\",\"id\":\"rows\"}"),
        step("{\"do\":\"read_images\",\"id\":\"receipts\"}", "gallery"),
        "{\"do\":\"match\",\"id\":\"pairs\",\"rows\":\"rows\",\"images\":\"receipts\",\"after\":[],\"purpose\":\"Pair the receipts\"}",
    )
    private val peek = step("{\"do\":\"peek\",\"id\":\"look\",\"pairs\":\"pairs\"}")

    private fun plan(steps: List<String>, version: Int = Language.LAST_VERSION) = JsonText.read(
        "{\"v\":$version,\"task\":\"Look at one transaction and its receipt picker\",\"steps\":[${steps.joinToString(",")}]}",
    )

    private fun valid(steps: List<String>) = assertIs<PlanCheckResult.Valid>(check.check(plan(steps))).plan

    private fun errors(steps: List<String>, version: Int = Language.LAST_VERSION) =
        assertIs<PlanCheckResult.Invalid>(check.check(plan(steps, version))).errors

    @Test
    fun `peek reads the pairs of a match step on the screen of the rows, and it is a read step`() {
        val plan = valid(head + peek)

        assertEquals(Step.Peek, plan.steps.last())
        assertEquals(Verb.PEEK, plan.steps.last().verb)
        assertEquals(StepClass.READ, plan.steps.last().stepClass)
        assertEquals(mapOf(ResultKind.PAIRS to 4), plan.graph.nodes.last().inputs)
        assertEquals(ScreenName("bank"), plan.graph.nodes.last().screen)
        assertTrue(plan.previews)
        assertFalse(plan.canResume)
    }

    @Test
    fun `peek is the last step of its plan`() {
        val found = errors(head + peek + step("{\"do\":\"tap\",\"id\":\"more\",\"at\":\"BACK\",\"goal\":{\"shown\":\"SUBMIT REPORT\"},\"class\":\"read\"}"))

        assertEquals(listOf("steps[5]" + CheckText.PEEK_LAST), found)
    }

    @Test
    fun `a plan with peek has no each_match, no wait_code and no show`() {
        val loop = step("{\"do\":\"each_match\",\"id\":\"loop\",\"pairs\":\"pairs\"}")
        val code = step("{\"do\":\"wait_code\",\"id\":\"code\"}").replace(",\"screen\":\"bank\"", "")
        val show = step("{\"do\":\"show\",\"id\":\"give\"}")

        assertEquals(listOf("steps[6]" + CheckText.notInLoop(listOf(Verb.TAP, Verb.TAP_ROW, Verb.TAP_IMAGE, Verb.SCROLL, Verb.REACH))), errors(head + loop + peek))
        assertEquals(listOf("steps[5]" + CheckText.PEEK_READ_ONLY), errors(head + code + peek))
        assertTrue("steps[1]" + CheckText.PEEK_READ_ONLY in errors(head.take(1) + show + head.drop(1) + peek))
    }

    @Test
    fun `each step of a plan with peek is open, read_rows, read_images, match, a read tap or peek`() {
        val readTap = step("{\"do\":\"tap\",\"id\":\"list\",\"at\":\"Transactions\",\"goal\":{\"shown\":\"SUBMIT REPORT\"},\"class\":\"read\"}")
        val reversibleTap = step("{\"do\":\"tap\",\"id\":\"filter\",\"at\":\"Business\",\"goal\":{\"on\":\"Business\"},\"class\":\"read\"}")
        val scroll = step("{\"do\":\"scroll\",\"id\":\"more\",\"direction\":\"forward\",\"goal\":{\"shown\":\"Lyft\"}}")
        val reach = step("{\"do\":\"reach\",\"id\":\"find\",\"goal\":{\"shown\":\"Lyft\"},\"class\":\"read\"}")

        assertEquals(Step.Peek, valid(head.take(1) + readTap + head.drop(1) + peek).steps.last())
        assertEquals(listOf("steps[1]" + CheckText.PEEK_READ_ONLY), errors(head.take(1) + reversibleTap + head.drop(1) + peek))
        assertEquals(listOf("steps[1]" + CheckText.PEEK_READ_ONLY), errors(head.take(1) + scroll + head.drop(1) + peek))
        assertEquals(listOf("steps[1]" + CheckText.PEEK_READ_ONLY), errors(head.take(1) + reach + head.drop(1) + peek))
    }

    @Test
    fun `peek needs the app of the rows in front on its screen`() {
        val found = errors(head + step("{\"do\":\"peek\",\"id\":\"look\",\"pairs\":\"pairs\"}", "gallery"))

        assertEquals(listOf("steps[5]" + CheckText.NEEDS_ROWS_APP), found)
    }

    @Test
    fun `peek has no class and needs the id of a match step in pairs`() {
        val classed = errors(head + step("{\"do\":\"peek\",\"id\":\"look\",\"pairs\":\"pairs\",\"class\":\"read\"}"))
        val unpaired = errors(head + step("{\"do\":\"peek\",\"id\":\"look\",\"pairs\":\"rows\"}"))

        assertTrue(classed.single().startsWith("steps[5]" + CheckText.UNKNOWN_KEY), classed.toString())
        assertEquals(listOf("steps[5].pairs" + CheckText.needs(ResultKind.PAIRS, Language.LAST_VERSION)), unpaired)
    }

    @Test
    fun `language version 10 has no peek`() {
        val found = errors(head + peek, Language.SHOW_VERSION)

        assertTrue(found.single().startsWith("steps[5].do" + CheckText.UNKNOWN_VERB), found.toString())
        assertEquals(Language.PEEK_VERSION, Language.LAST_VERSION)
    }

    @Test
    fun `the plan wire keeps a peek step`() {
        val plan = valid(head + peek)

        assertEquals(plan, PlanWire.read(PlanWire.storable(plan)))
        assertEquals(mapOf(Key.DO to Verb.PEEK.wire), PlanWire.step(Step.Peek))
    }

    @Test
    fun `the command table tells the planner what peek does`() {
        val table = CommandTable.text(Language.PEEK_VERSION)

        assertTrue("{\"do\":\"peek\",\"id\":ID,\"pairs\":ID,\"screen\":SCREEN,\"after\":[ID,...],\"purpose\":PURPOSE}" in table, table)
        assertTrue("peek opens the first matched item" in table, table)
        assertFalse("\"peek\"" in CommandTable.text(Language.SHOW_VERSION))
    }
}
