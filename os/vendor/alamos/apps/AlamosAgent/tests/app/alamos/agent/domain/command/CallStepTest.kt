package app.alamos.agent.domain.command

import app.alamos.agent.domain.function.FunctionName
import app.alamos.agent.domain.function.FunctionParameter
import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.domain.json.JsonText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CallStepTest {
    private val notes = "app.alamos.notes"
    private val mail = "app.alamos.mail"
    private val clock = "app.alamos.clock"
    private val check = PlanCheck({ setOf(notes, mail) })
    private val published = listOf(
        legacy(notes, "saveNote"),
        legacy(notes, "deleteNote"),
        legacy(notes, "payInvoice"),
        legacy(mail, "sendMessage"),
        alamos(clock, "setAlarm", StepClass.REVERSIBLE, FunctionParameter("time", true, "The time. Format: HH:MM on the 24-hour clock."),
            FunctionParameter("label", false, "The label. Format: text of 1 to 2000 characters.")),
        alamos(clock, "getAlarms", StepClass.READ),
        alamos(clock, "stopTimers", StepClass.IRREVERSIBLE),
        alamos(clock, "showTimer", StepClass.REVERSIBLE).copy(shows = true),
    )

    private fun legacy(app: String, function: String) =
        PublishedFunction(FunctionName(app, function), app, app, "Does $function.", emptyList(), null, null)

    private fun alamos(app: String, function: String, alamosClass: StepClass, vararg parameters: FunctionParameter) =
        PublishedFunction(FunctionName(app, function), app, "Clock", "Does $function.", parameters.toList(), alamosClass, 1)

    private fun plan(vararg steps: String, version: Int = 6) = JsonText.read(
        "{\"v\":$version,\"task\":\"Save the note\",\"steps\":[" +
            steps.joinToString(",") { it.dropLast(1) + ",\"purpose\":\"Do the step\"}" } + "]}",
    )

    private fun call(
        id: String = "save",
        app: String = notes,
        function: String = "saveNote",
        args: String = "[{\"name\":\"text\",\"text\":\"Buy milk\"}]",
        stepClass: String = "reversible",
    ) = "{\"do\":\"call\",\"id\":\"$id\",\"app\":\"$app\",\"function\":\"$function\",\"args\":$args,\"class\":\"$stepClass\",\"after\":[]}"

    private fun valid(raw: Any?) = assertIs<PlanCheckResult.Valid>(check.check(raw, functions = published)).plan

    private fun errors(raw: Any?) = assertIs<PlanCheckResult.Invalid>(check.check(raw, functions = published)).errors

    @Test
    fun `a plan with one call step and no open step is valid and has no screen`() {
        val raw = plan(call())
        val plan = valid(raw)

        assertEquals(
            listOf<Step>(Step.Call(PackageName(notes), "saveNote", mapOf("text" to "Buy milk"), StepClass.REVERSIBLE)),
            plan.steps,
        )
        assertEquals(emptyList(), plan.screens)
        assertEquals(null, plan.graph.nodes.single().screen)
        assertEquals(raw, JsonText.read(JsonText.write(PlanWire.toWire(plan))))
        assertEquals(plan, PlanWire.read(PlanWire.storable(plan)))
        assertEquals(
            listOf("do", "id", "app", "function", "args", "class", "after", "purpose"),
            ((PlanWire.toWire(plan)["steps"] as List<*>).single() as Map<*, *>).keys.toList(),
        )
    }

    @Test
    fun `a call step shows its app when the function list says so, and the planner cannot write that`() {
        val shown = call(app = clock, function = "showTimer", args = "[]")

        assertEquals(
            listOf<Step>(Step.Call(PackageName(clock), "showTimer", emptyMap(), StepClass.REVERSIBLE, shows = true)),
            valid(plan(shown)).steps,
        )
        assertEquals(false, (valid(plan(call(app = clock, function = "getAlarms", args = "[]", stepClass = "read"))).steps.single() as Step.Call).shows)
        assertTrue(errors(plan(shown.dropLast(1) + ",\"shows\":true}")).single().contains("shows"))
    }

    @Test
    fun `the version 6 schema and table have the call step and version 5 does not`() {
        val schema = JsonText.read(JsonText.write(ClaudeSchema.plan(6))) as Map<*, *>
        val table = CommandTable.text(6)

        assertTrue(SchemaFit.fits(schema, plan(call())))
        assertTrue(SchemaFit.fits(schema, plan(call(args = "[]"))))
        assertFalse(SchemaFit.fits(schema, plan(call(args = "[{\"name\":\"text\"}]"))))
        assertFalse(SchemaFit.fits(JsonText.read(JsonText.write(ClaudeSchema.plan(5))) as Map<*, *>, plan(call(), version = 5)))
        assertTrue(
            """{"do":"call","id":ID,"app":PACKAGE,"function":FUNCTION,"args":[{"name":NAME,"text":TEXT},...],""" +
                """"class":"read"|"reversible"|"irreversible","after":[ID,...],"purpose":PURPOSE}""" in table,
        )
        assertTrue("call runs one FUNCTION" in table)
        assertFalse("\"call\"" in CommandTable.text(5) || "FUNCTION" in CommandTable.text(5))
        assertTrue(errors(plan(call(), version = 5)).first().startsWith("steps[0].do: unknown verb \"call\""))
    }

    @Test
    fun `a call step names an app and a function that the app publishes`() {
        assertEquals(
            listOf("steps[0].function: \"saveNote\" is not a function that this app publishes."),
            errors(plan(call(app = "app.alamos.other"))),
        )
        assertEquals(listOf("steps[0].app" + CheckText.NEEDS_PACKAGE), errors(plan(call(app = "other"))))
        assertEquals(
            listOf("steps[0].function: \"saveNote\" is not a function that this app publishes."),
            errors(plan(call(app = mail))),
        )
        assertEquals(
            listOf("steps[0].function: needs a function name of 1 to 200 characters."),
            errors(plan(call(function = ""))),
        )
        assertEquals(
            listOf("steps[0].function: \"saveNote\" is not a function that this app publishes."),
            assertIs<PlanCheckResult.Invalid>(check.check(plan(call()))).errors,
        )
    }

    @Test
    fun `each argument has one parameter name and one text`() {
        assertEquals(emptyMap(), assertIs<Step.Call>(valid(plan(call(args = "[]"))).steps.single()).args)
        assertEquals(
            listOf("steps[0].args: needs a list of at most 16 objects with the keys name and text."),
            errors(plan(call(args = "{\"text\":\"Buy milk\"}"))),
        )
        assertEquals(
            listOf("steps[0].args[0]: needs a list of at most 16 objects with the keys name and text."),
            errors(plan(call(args = "[{\"name\":\"text\",\"text\":\"a\",\"more\":1}]"))),
        )
        assertEquals(
            listOf("steps[0].args[0].name: needs a parameter name of letters, digits and _ that starts with a letter, at most 64 characters."),
            errors(plan(call(args = "[{\"name\":\"1 text\",\"text\":\"a\"}]"))),
        )
        assertEquals(
            listOf("steps[0].args[0].text: needs text of at most 2000 characters."),
            errors(plan(call(args = "[{\"name\":\"text\",\"text\":7}]"))),
        )
        assertEquals(
            listOf("steps[0].args[1].name: each parameter has one value."),
            errors(plan(call(args = "[{\"name\":\"text\",\"text\":\"a\"},{\"name\":\"text\",\"text\":\"b\"}]"))),
        )
    }

    @Test
    fun `a call is reversible at least, irreversible when its name says so, and orders or pays only with the order or pay right`() {
        assertEquals(StepClass.REVERSIBLE, valid(plan(call(stepClass = "read"))).steps.single().stepClass)
        assertEquals(StepClass.IRREVERSIBLE, valid(plan(call(function = "deleteNote", args = "[]"))).steps.single().stepClass)
        assertEquals(StepClass.IRREVERSIBLE, valid(plan(call(app = mail, function = "sendMessage", args = "[]"))).steps.single().stepClass)
        assertEquals(StepClass.IRREVERSIBLE, valid(plan(call(stepClass = "irreversible"))).steps.single().stepClass)
        assertEquals(
            listOf("steps[0].function" + CheckText.ORDER_OR_PAY_REFUSED),
            errors(plan(call(function = "payInvoice", args = "[]"))),
        )
        val allowed = PlanCheck({ setOf(notes, mail) }, ordersOrPays = { true }).check(plan(call(function = "payInvoice", args = "[]")), functions = published)
        assertEquals(StepClass.IRREVERSIBLE, assertIs<PlanCheckResult.Valid>(allowed).plan.steps.single().stepClass)
        assertEquals(listOf("steps[0].class: needs read, reversible or irreversible."), errors(plan(call(stepClass = "safe"))))
    }

    @Test
    fun `a plan needs an open step or a call step, and type_value can take the text that a call returned`() {
        val paste = "{\"do\":\"type_value\",\"id\":\"paste\",\"at\":\"Search\",\"value\":\"save\",\"screen\":\"mail\",\"after\":[]}"
        val open = "{\"do\":\"open\",\"id\":\"mail\",\"app\":\"$mail\",\"screen\":\"mail\",\"after\":[]}"

        val plan = valid(plan(call(), open, paste))

        assertEquals(mapOf(ResultKind.VALUE to 0), plan.graph.nodes[2].inputs)
        assertEquals(setOf(0, 1), plan.graph.dependencies(2))
        assertEquals(
            listOf("steps: needs at least one open step or call step."),
            errors(plan("{\"do\":\"wait_code\",\"id\":\"code\",\"after\":[]}")),
        )
        assertEquals(
            listOf("steps[0].value: needs the id of an earlier wait_code or read_value or call step."),
            errors(plan(paste.replace("\"screen\":\"mail\"", "\"screen\":\"main\""))).take(1),
        )
    }

    @Test
    fun `a call step needs no installed app when the function list has the function`() {
        val plan = valid(plan(call(app = clock, function = "setAlarm", args = "[{\"name\":\"time\",\"text\":\"07:30\"}]")))

        assertEquals(PackageName(clock), assertIs<Step.Call>(plan.steps.single()).app)
    }

    @Test
    fun `a call step to a Alamos function names only declared parameters and each required one`() {
        assertEquals(
            listOf("steps[0].args[1].name: \"days\" is not a parameter of this function."),
            errors(plan(call(app = clock, function = "setAlarm", args = "[{\"name\":\"time\",\"text\":\"07:30\"},{\"name\":\"days\",\"text\":\"mon\"}]"))),
        )
        assertEquals(
            listOf("steps[0].args: needs the required parameter \"time\"."),
            errors(plan(call(app = clock, function = "setAlarm", args = "[{\"name\":\"label\",\"text\":\"Gym\"}]"))),
        )
        assertEquals(
            mapOf("time" to "07:30", "label" to "Gym"),
            assertIs<Step.Call>(valid(plan(call(app = clock, function = "setAlarm",
                args = "[{\"name\":\"time\",\"text\":\"07:30\"},{\"name\":\"label\",\"text\":\"Gym\"}]"))).steps.single()).args,
        )
    }

    @Test
    fun `a function without Alamos properties keeps the free parameter names`() {
        val plan = valid(plan(call(args = "[{\"name\":\"anything\",\"text\":\"a\"}]")))

        assertEquals(mapOf("anything" to "a"), assertIs<Step.Call>(plan.steps.single()).args)
    }

    @Test
    fun `the class of a call step is the highest of the written class, the word rule and the Alamos class`() {
        assertEquals(StepClass.IRREVERSIBLE, valid(plan(call(app = clock, function = "stopTimers", args = "[]"))).steps.single().stepClass)
        assertEquals(StepClass.REVERSIBLE, valid(plan(call(app = clock, function = "getAlarms", args = "[]", stepClass = "read"))).steps.single().stepClass)
        assertEquals(
            StepClass.IRREVERSIBLE,
            valid(plan(call(app = clock, function = "getAlarms", args = "[]", stepClass = "irreversible"))).steps.single().stepClass,
        )
    }

    @Test
    fun `a label keeps its words when a function name splits at each capital letter`() {
        assertFalse(OrderOrPay.named("PayPal"))
        assertTrue(OrderOrPay.namedInIdentifier("payInvoice"))
        assertTrue(CannotUndo.namedInIdentifier("deleteNote"))
        assertFalse(CannotUndo.namedInIdentifier("saveNote"))
    }
}
