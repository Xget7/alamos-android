package app.alamos.agent.domain.command

import app.alamos.agent.domain.json.JsonText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StepGraphTest {
    private val mercury = "app.alamos.expense.mercury"
    private val photos = "app.alamos.expense.photos"
    private val notes = "app.alamos.notes"
    private val mail = "app.alamos.mail"
    private val check = PlanCheck({ setOf(mercury, photos, notes, mail) })

    private fun purposed(step: String) = if ("\"purpose\"" in step) step else step.dropLast(1) + ",\"purpose\":\"Do the step\"}"

    private fun plan(vararg steps: String, task: String = "\"File each receipt\"") =
        JsonText.read("{\"v\":5,\"task\":$task,\"steps\":[${steps.joinToString(",", transform = ::purposed)}]}")

    private fun valid(raw: Any?) = assertIs<PlanCheckResult.Valid>(check.check(raw)).plan

    private fun errors(raw: Any?) = assertIs<PlanCheckResult.Invalid>(check.check(raw)).errors

    private fun after(ids: List<String>) = ids.joinToString(",", "[", "]") { "\"$it\"" }

    private fun open(id: String, screen: String, app: String, after: List<String> = emptyList()) =
        "{\"do\":\"open\",\"id\":\"$id\",\"app\":\"$app\",\"screen\":\"$screen\",\"after\":${after(after)}}"

    private fun readRows(id: String, screen: String) = "{\"do\":\"read_rows\",\"id\":\"$id\",\"screen\":\"$screen\",\"after\":[]}"

    private fun readImages(id: String, screen: String) = "{\"do\":\"read_images\",\"id\":\"$id\",\"screen\":\"$screen\",\"after\":[]}"

    private fun match(id: String, rows: String, images: String) =
        "{\"do\":\"match\",\"id\":\"$id\",\"rows\":\"$rows\",\"images\":\"$images\",\"after\":[]}"

    private fun eachMatch(id: String, pairs: String, screen: String) =
        "{\"do\":\"each_match\",\"id\":\"$id\",\"pairs\":\"$pairs\",\"screen\":\"$screen\",\"after\":[]}"

    private fun tapRow(id: String, screen: String, after: List<String> = emptyList()) =
        "{\"do\":\"tap_row\",\"id\":\"$id\",\"goal\":{\"shown\":\"Attach receipt\"},\"class\":\"read\",\"screen\":\"$screen\",\"after\":${after(after)}}"

    private fun tap(id: String, screen: String, at: String, after: List<String> = emptyList()) =
        "{\"do\":\"tap\",\"id\":\"$id\",\"at\":\"$at\",\"goal\":{\"shown\":\"Done\"},\"class\":\"read\",\"screen\":\"$screen\",\"after\":${after(after)}}"

    private fun readValue(id: String, screen: String) =
        "{\"do\":\"read_value\",\"id\":\"$id\",\"at\":\"Amount\",\"screen\":\"$screen\",\"after\":[]}"

    private fun typeValue(id: String, screen: String, value: String) =
        "{\"do\":\"type_value\",\"id\":\"$id\",\"at\":\"Search\",\"value\":\"$value\",\"screen\":\"$screen\",\"after\":[]}"

    private val expense = arrayOf(
        open("bank", "bank", mercury),
        open("gallery", "gallery", photos),
        readRows("rows", "bank"),
        readImages("receipts", "gallery"),
        match("pairs", "rows", "receipts"),
        eachMatch("loop", "pairs", "bank"),
        tapRow("row", "bank"),
    )

    @Test
    fun `two reads on two screens feed one match step`() {
        val plan = valid(plan(*expense))

        assertEquals(listOf(ScreenName("bank"), ScreenName("gallery")), plan.screens)
        assertEquals(listOf(PackageName(mercury)), plan.apps(ScreenName("bank")))
        assertEquals(listOf(PackageName(photos)), plan.apps(ScreenName("gallery")))
        assertEquals(Step.Match, plan.steps[4])
        assertEquals(
            StepNode("pairs", null, emptySet(), mapOf(ResultKind.ROWS to 2, ResultKind.IMAGES to 3), "Do the step"),
            plan.graph.nodes[4],
        )
        assertEquals(setOf(0), plan.graph.dependencies(2))
        assertEquals(setOf(1), plan.graph.dependencies(3))
        assertEquals(setOf(2, 3), plan.graph.dependencies(4))
        assertEquals(setOf(2, 4), plan.graph.dependencies(5))
        assertEquals(setOf(5), plan.graph.dependencies(6))
        assertEquals(PackageName(photos), plan.laneApp(3))
        assertNull(plan.laneApp(4))
        assertFalse(plan.graph.sequential)
    }

    @Test
    fun `a plan uses more screens and apps than an earlier version allows`() {
        val plan = valid(
            plan(
                open("a", "one", mercury),
                open("b", "two", photos),
                open("c", "three", notes),
                open("d", "four", mail, after = listOf("a", "c")),
            ),
        )

        assertEquals(4, plan.screens.size)
        assertEquals(4, plan.apps.size)
        assertEquals(setOf(0, 2), plan.graph.dependencies(3))
    }

    @Test
    fun `an id is a short name that no other step has`() {
        assertEquals(
            listOf("steps[0].id: needs a name of lower case letters, digits and _ that starts with a letter, at most 24 characters."),
            errors(plan(open("Bank 1", "bank", mercury))),
        )
        assertEquals(
            listOf("steps[1].id: each step needs a different id."),
            errors(plan(open("bank", "bank", mercury), readRows("bank", "bank"))),
        )
        assertTrue(errors(plan("{\"do\":\"open\",\"app\":\"$mercury\"}")).any { it.startsWith("steps[0].id:") })
    }

    @Test
    fun `after names earlier steps only, so a cycle cannot be written`() {
        val needs = "steps[0].after: needs a list of ids of earlier steps."

        assertEquals(listOf(needs), errors(plan(open("a", "one", mercury, after = listOf("b")), open("b", "two", photos))))
        assertEquals(listOf(needs), errors(plan(open("a", "one", mercury, after = listOf("a")))))
        assertEquals(listOf(needs), errors(plan(open("a", "one", mercury, after = listOf("none")))))
        assertEquals(listOf(needs), errors(plan(open("a", "one", mercury).replace("\"after\":[]", "\"after\":\"a\""))))
    }

    @Test
    fun `a reference names an earlier step that gives the same kind of result`() {
        val head = arrayOf(open("bank", "bank", mercury), open("gallery", "gallery", photos), readRows("rows", "bank"))

        assertEquals(
            listOf("steps[3].images: needs the id of an earlier read_images step."),
            errors(plan(*head, match("pairs", "rows", "rows"))),
        )
        assertEquals(
            listOf("steps[3].rows: needs the id of an earlier read_rows step.", "steps[3].images: needs the id of an earlier read_images step."),
            errors(plan(*head, match("pairs", "later", "gallery"))),
        )
        assertEquals(
            "steps[4].pairs: needs the id of an earlier match step.",
            errors(plan(*head, readImages("receipts", "gallery"), eachMatch("loop", "receipts", "bank"), tapRow("row", "bank"))).first(),
        )
        assertEquals(
            listOf("steps[2].value: needs the id of an earlier wait_code or read_value step."),
            errors(plan(open("bank", "bank", mercury), open("gallery", "gallery", photos), typeValue("paste", "gallery", "bank"))),
        )
    }

    @Test
    fun `a value goes to another app, and a code goes to any app`() {
        val code = "{\"do\":\"wait_code\",\"id\":\"code\",\"after\":[]}"

        valid(plan(open("bank", "bank", mercury), open("gallery", "gallery", photos), readValue("amount", "bank"), typeValue("paste", "gallery", "amount")))
        valid(plan(open("bank", "bank", mercury), code, typeValue("paste", "bank", "code")))
        assertEquals(
            listOf("steps[2] requires a value read in another app."),
            errors(plan(open("bank", "bank", mercury), readValue("amount", "bank"), typeValue("paste", "bank", "amount"))),
        )
        assertTrue(errors(plan(open("bank", "bank", mercury), code.replace("\"after\"", "\"screen\":\"bank\",\"after\""))).single().startsWith("steps[1]: unknown key \"screen\""))
    }

    @Test
    fun `each screen starts with open, and an app is open on one screen only`() {
        assertEquals(
            listOf("steps[1] requires an earlier open step on its screen."),
            errors(plan(open("bank", "bank", mercury), readRows("rows", "gallery"))),
        )
        assertEquals(
            listOf("steps[1].app: \"$mercury\" is open on another screen. Open each app on one screen only."),
            errors(plan(open("bank", "bank", mercury), open("again", "gallery", mercury))),
        )
        assertEquals(listOf("steps: needs at least one open step."), errors(plan("{\"do\":\"wait_code\",\"id\":\"code\",\"after\":[]}")))
        assertTrue(errors(plan(open("bank", "bank", mercury).replace("\"screen\":\"bank\",", ""))).single().startsWith("steps[0].screen:"))
    }

    @Test
    fun `the loop runs on the screen of each_match, where the app of the rows is in front`() {
        val head = expense.take(6).toTypedArray()
        val loop = "after each_match, each step runs on the screen of each_match and has an empty after list."

        assertEquals(listOf("steps: each_match needs at least one step after it."), errors(plan(*head)))
        assertEquals(listOf("steps[6]: $loop"), errors(plan(*head, tapRow("row", "gallery"))))
        assertEquals(listOf("steps[6]: $loop"), errors(plan(*head, tapRow("row", "bank", after = listOf("gallery")))))
        assertEquals(
            listOf("steps[6]: after each_match, use tap, tap_row, tap_image and scroll only."),
            errors(plan(*head, readRows("more", "bank"))),
        )
        assertEquals(
            listOf("steps[5] requires the app of the rows in front on its screen."),
            errors(plan(*expense.take(5).toTypedArray(), eachMatch("loop", "pairs", "gallery"), tapRow("row", "gallery"))),
        )
        assertEquals(
            listOf("steps[1] requires an earlier each_match step."),
            errors(plan(open("bank", "bank", mercury), tapRow("row", "bank"))),
        )
    }

    @Test
    fun `an earlier version keeps its keys, its limits and one chain on one screen`() {
        val old = JsonText.read(
            """
            {"v":4,"steps":[
             {"do":"open","app":"$mercury"},{"do":"read_rows"},
             {"do":"open","app":"$photos"},{"do":"read_images"},
             {"do":"open","app":"$mercury"},{"do":"each_match"},
             {"do":"tap_row","goal":{"shown":"Attach receipt"},"class":"read"}
            ]}
            """,
        )

        val plan = valid(old)

        assertTrue(plan.graph.sequential)
        assertEquals(listOf(ScreenName.MAIN), plan.screens)
        assertEquals(
            listOf(setOf(0), setOf(1), setOf(1, 2), setOf(3), setOf(3, 4), setOf(5)),
            (1..6).map(plan.graph::dependencies),
        )
        assertEquals(mapOf(ResultKind.ROWS to 1), plan.graph.nodes[3].inputs)
        assertEquals(mapOf(ResultKind.PAIRS to 3), plan.graph.nodes[5].inputs)
        assertTrue(errors(JsonText.read("""{"v":4,"steps":[{"do":"open","app":"$mercury","id":"a"}]}""")).single().startsWith("steps[0]: unknown key \"id\""))
        assertTrue(errors(JsonText.read("""{"v":4,"steps":[{"do":"match"}]}""")).single().startsWith("steps[0].do: unknown verb \"match\""))
        assertEquals(
            listOf("steps[2].app: a plan opens at most 2 apps."),
            errors(JsonText.read("""{"v":4,"steps":[{"do":"open","app":"$mercury"},{"do":"open","app":"$photos"},{"do":"open","app":"$notes"},{"do":"open","app":"$mercury"}]}""")),
        )
    }

    @Test
    fun `a plan states its task and each step its purpose, and a goal can name the control and the item that prove it`() {
        val proven = """{"do":"tap","id":"detail","at":"Lyft","goal":{"shown":"Attach receipt","as":"btn","in":"Lyft Nov 23 ${'$'}18.40"},"class":"read","screen":"bank","after":[],"purpose":"Open the Lyft transaction"}"""
        val raw = plan(open("bank", "bank", mercury), proven)
        val plan = valid(raw)

        assertEquals("File each receipt", plan.task)
        assertEquals(listOf("Do the step", "Open the Lyft transaction"), plan.graph.nodes.map { it.purpose })
        assertEquals(
            WrittenGoal.Shown(Label("Attach receipt"), Evidence(Role.BTN, Label("Lyft Nov 23 ${'$'}18.40"))),
            plan.steps[1].goal,
        )
        assertEquals(raw, JsonText.read(JsonText.write(PlanWire.toWire(plan))))
        assertEquals(plan, PlanWire.read(PlanWire.storable(plan)))
        assertTrue(SchemaFit.fits(JsonText.read(JsonText.write(ClaudeSchema.plan(5))) as Map<*, *>, raw))
        assertTrue("\"task\"" in CommandTable.text(5) && "\"as\":ROLE" in CommandTable.text(5))
        assertFalse("\"task\"" in CommandTable.text(4) || "\"purpose\"" in CommandTable.text(4))

        assertEquals(listOf("task: needs one line of 1 to 120 characters."), errors(plan(open("bank", "bank", mercury), task = "\" \"")))
        assertEquals(
            listOf("steps[0].purpose: needs one line of 1 to 120 characters."),
            errors(plan(open("bank", "bank", mercury).dropLast(1) + ",\"purpose\":\"a\\nb\"}")),
        )
        assertTrue(
            errors(plan(open("bank", "bank", mercury), proven.replace("\"as\":\"btn\"", "\"as\":\"toast\""))).single()
                .startsWith("steps[1].goal.as: a goal with evidence has the keys shown, as and in."),
        )
        assertTrue(
            errors(plan(open("bank", "bank", mercury), proven.replace(",\"in\":\"Lyft Nov 23 ${'$'}18.40\"", ""))).single()
                .startsWith("steps[1].goal: a goal with evidence has the keys shown, as and in."),
        )
        assertTrue(
            errors(JsonText.read("""{"v":4,"steps":[{"do":"open","app":"$mercury"},{"do":"tap","at":"Lyft","goal":{"shown":"Attach receipt","as":"btn","in":"Lyft"},"class":"read"}]}"""))
                .single().startsWith("steps[1].goal: needs an object with one key"),
        )
        assertTrue(errors(JsonText.read("""{"v":4,"task":"File","steps":[{"do":"open","app":"$mercury"}]}""")).single().startsWith("plan: unknown key \"task\""))
    }

    @Test
    fun `a graph plan round trips through the wire form with its keys in order`() {
        val raw = plan(*expense)
        val plan = valid(raw)

        assertEquals(raw, JsonText.read(JsonText.write(PlanWire.toWire(plan))))
        assertEquals(plan, PlanWire.read(PlanWire.storable(plan)))
        assertEquals(
            listOf("do", "id", "rows", "images", "after", "purpose"),
            ((PlanWire.toWire(plan)["steps"] as List<*>)[4] as Map<*, *>).keys.toList(),
        )
        assertNull(PlanWire.read(JsonText.read("""{"v":5,"steps":[{"do":"open","app":"$mercury"}]}""")))
        assertNull(PlanWire.read(plan(open("a", "one", mercury, after = listOf("a")))))
    }

    @Test
    fun `the version 5 schema and table carry the graph keys for the cloud writer only`() {
        val schema = JsonText.read(JsonText.write(ClaudeSchema.plan(5))) as Map<*, *>
        val local = StepSchema.anyOf(StepSchema.steps(Writer.LOCAL, 5))
        val table = CommandTable.text(5)

        assertTrue(SchemaFit.fits(schema, plan(*expense)))
        assertFalse(SchemaFit.fits(schema, plan(open("bank", "bank", mercury).replace(",\"after\":[]", ""))))
        assertFalse(SchemaFit.fits(schema, JsonText.read("""{"v":5,"steps":[{"do":"open","app":"$mercury"}]}""")))
        assertTrue(SchemaFit.fits(local, JsonText.read("""{"do":"open","app":"$mercury"}""")))
        assertFalse(SchemaFit.fits(local, JsonText.read("""{"do":"match"}""")))
        assertTrue("""{"do":"match","id":ID,"rows":ID,"images":ID,"after":[ID,...],"purpose":PURPOSE}""" in table)
        assertTrue("""{"do":"read_images","id":ID,"screen":SCREEN,"after":[ID,...],"purpose":PURPOSE}""" in table)
        assertTrue("""{"do":"escalate","why":"off_screen"|"ambiguous"|"blocked"}   (local model only)""" in table)
        assertFalse("\"id\"" in CommandTable.text(4))
        assertFalse("match\"," in CommandTable.text(4).replace("each_match", ""))
        SchemaFit.walk(schema) { node ->
            val properties = node["properties"] as Map<*, *>? ?: return@walk
            if ("do" in properties) assertEquals(listOf("do", "id"), properties.keys.take(2))
        }
    }
}
