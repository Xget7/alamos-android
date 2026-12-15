package app.alamos.agent.domain.command

import app.alamos.agent.domain.json.JsonText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PlanCheckTest {
    private val settings = "com.android.settings"
    private val messaging = "com.google.android.apps.messaging"
    private val check = PlanCheck({ setOf(settings, messaging, "com.android.chrome") })

    private fun plan(vararg steps: String) = JsonText.read("{\"v\":1,\"steps\":[${steps.joinToString(",")}]}")

    private fun valid(raw: Any?, seen: ScreenBlock? = null) = assertIs<PlanCheckResult.Valid>(check.check(raw, seen)).plan

    private fun errors(raw: Any?, seen: ScreenBlock? = null) = assertIs<PlanCheckResult.Invalid>(check.check(raw, seen)).errors

    private fun open(app: String = settings) = "{\"do\":\"open\",\"app\":\"$app\"}"

    private fun tap(at: String, goal: String = "{\"shown\":\"Done\"}", stepClass: String = "read") =
        "{\"do\":\"tap\",\"at\":$at,\"goal\":$goal,\"class\":\"$stepClass\"}"

    private fun type(at: String, text: String) = "{\"do\":\"type\",\"at\":$at,\"text\":\"$text\"}"

    private val chat = ScreenBlock.of(
        Screen(
            PackageName(messaging),
            listOf(
                Element(7, Role.EDIT, setOf(Flag.TAP), hint = "Text message"),
                Element(8, Role.BTN, setOf(Flag.TAP), text = "Send"),
                Element(9, Role.BTN, setOf(Flag.TAP), text = "Pay now"),
            ),
        ),
    )

    @Test
    fun `the example plan of the definition passes with its implicit goals and classes`() {
        val raw = JsonText.read(
            """
            {"v":1,"steps":[
             {"do":"open","app":"com.android.settings"},
             {"do":"tap","at":"Network & internet","goal":{"shown":"Internet"},"class":"read"},
             {"do":"tap","at":"Internet","goal":{"shown":"Wi-Fi"},"class":"read"},
             {"do":"tap","at":"Wi-Fi","goal":{"on":"Wi-Fi"},"class":"reversible"}
            ]}
            """,
        )

        val plan = valid(raw)

        assertEquals(
            Plan(
                1,
                listOf(
                    Step.Open(PackageName(settings)),
                    Step.Tap(At.Named(Label("Network & internet")), WrittenGoal.Shown(Label("Internet")), StepClass.READ),
                    Step.Tap(At.Named(Label("Internet")), WrittenGoal.Shown(Label("Wi-Fi")), StepClass.READ),
                    Step.Tap(At.Named(Label("Wi-Fi")), WrittenGoal.On(Label("Wi-Fi")), StepClass.REVERSIBLE),
                ),
            ),
            plan,
        )
        assertEquals(WrittenGoal.App(PackageName(settings)), plan.steps[0].goal)
        assertEquals(StepClass.READ, plan.steps[0].stepClass)
        assertEquals(listOf(PackageName(settings)), plan.apps)
    }

    @Test
    fun `a type step has the class reversible and the goal that its field holds the text`() {
        val step = valid(plan(open(messaging), type("\"Text message\"", "Hello"))).steps[1]

        assertEquals(Step.Type(At.Named(Label("Text message")), "Hello"), step)
        assertEquals(StepClass.REVERSIBLE, step.stepClass)
        assertEquals(Goal.Holds("Hello"), step.goal)
    }

    @Test
    fun `a plan has 1 to 50 steps`() {
        assertTrue(errors(plan()).single().startsWith("steps:"))
        assertEquals(50, valid(plan(*Array(50) { open() })).steps.size)
        assertTrue(errors(plan(*Array(51) { open() })).single().startsWith("steps:"))
    }

    @Test
    fun `a plan opens at most 2 apps`() {
        assertEquals(listOf(settings, messaging).map(::PackageName), valid(plan(open(), open(messaging), open())).apps)
        assertEquals(listOf("steps[2].app: a plan opens at most 2 apps."), errors(plan(open(), open(messaging), open("com.android.chrome"))))
    }

    @Test
    fun `a label in at and in goals has 1 to 49 characters after cleaning`() {
        assertTrue(errors(plan(tap("\" \\\"<> \""))).single().startsWith("steps[0].at:"))
        assertTrue(errors(plan(tap("\"OK\"", "{\"gone\":\"\\n\"}"))).single().startsWith("steps[0].goal.gone:"))
        val long = "a".repeat(60)
        val step = valid(plan(tap("\"$long\""))).steps.single() as Step.Tap

        assertEquals(Label("a".repeat(48) + "\u2026"), (step.at as At.Named).name)
        assertEquals(49, step.at.label!!.length)
    }

    @Test
    fun `the text of a type step has 1 to 2000 characters`() {
        assertEquals(2000, (valid(plan(type("\"Search\"", "x".repeat(2000)))).steps.single() as Step.Type).text.length)
        assertTrue(errors(plan(type("\"Search\"", ""))).single().startsWith("steps[0].text:"))
        assertTrue(errors(plan(type("\"Search\"", "x".repeat(2001)))).single().startsWith("steps[0].text:"))
    }

    @Test
    fun `an app is an installed package`() {
        assertEquals(listOf("steps[0].app: \"com.example.none\" is not installed, or resolve_apps did not return it for this request."), errors(plan(open("com.example.none"))))
        assertTrue(errors(plan(open("settings"))).single().startsWith("steps[0].app:"))
        assertTrue(errors(plan(tap("\"OK\"", "{\"app\":\"com.example.none\"}"))).single().startsWith("steps[0].goal.app:"))
    }

    @Test
    fun `a number names an element of the screen block that the writer got, in the first step only`() {
        val step = valid(plan(tap("2", stepClass = "irreversible")), chat).steps.single() as Step.Tap

        assertEquals(At.Number(2, chat.numbered[1]), step.at)
        assertTrue(errors(plan(tap("2"))).single().startsWith("steps[0].at:"))
        assertTrue(errors(plan(open(messaging), tap("2")), chat).single().startsWith("steps[1].at:"))
        assertTrue(errors(plan(tap("0")), chat).single().startsWith("steps[0].at:"))
        assertTrue(errors(plan(tap("4")), chat).single().startsWith("steps[0].at:"))
        assertTrue(errors(plan(tap("1.5")), chat).single().startsWith("steps[0].at:"))
        assertEquals(At.Number(1, chat.numbered[0]), (valid(plan(type("1", "Hi")), chat).steps.single() as Step.Type).at)
    }

    @Test
    fun `the class is the higher of the written and the computed class`() {
        fun classOf(at: String, goal: String, written: String, seen: ScreenBlock? = null) =
            valid(plan(tap(at, goal, written)), seen).steps.single().stepClass

        assertEquals(StepClass.READ, classOf("\"Internet\"", "{\"shown\":\"Wi-Fi\"}", "read"))
        assertEquals(StepClass.REVERSIBLE, classOf("\"Wi-Fi\"", "{\"on\":\"Wi-Fi\"}", "read"))
        assertEquals(StepClass.REVERSIBLE, classOf("\"Wi-Fi\"", "{\"off\":\"Wi-Fi\"}", "read"))
        assertEquals(StepClass.IRREVERSIBLE, classOf("\"SUBMIT REPORT\"", "{\"shown\":\"Done\"}", "read"))
        assertEquals(StepClass.IRREVERSIBLE, classOf("\"Send\"", "{\"gone\":\"Send\"}", "read"))
        assertEquals(StepClass.IRREVERSIBLE, classOf("\"Delete all\"", "{\"gone\":\"Photos\"}", "reversible"))
        assertEquals(StepClass.IRREVERSIBLE, classOf("2", "{\"gone\":\"Send\"}", "read", chat))
        assertEquals(StepClass.IRREVERSIBLE, classOf("\"Internet\"", "{\"shown\":\"Wi-Fi\"}", "irreversible"))
        assertEquals(StepClass.READ, classOf("\"Sender name\"", "{\"shown\":\"Name\"}", "read"))
    }

    @Test
    fun `a target whose label starts a call is irreversible, so the task card asks first and a repair never starts a call`() {
        listOf("Call", "Voice call", "Video call", "Llamar", "Llamada", "Llamada de voz", "Videollamada").forEach { label ->
            val step = valid(plan(tap("\"$label\"", "{\"shown\":\"x\"}", "read"))).steps.single()

            assertEquals(StepClass.IRREVERSIBLE, step.stepClass, label)
        }
        assertEquals(StepClass.READ, valid(plan(tap("\"Calls\"", "{\"shown\":\"x\"}", "read"))).steps.single().stepClass)
        assertEquals(StepClass.READ, valid(plan(tap("\"Llamadas\"", "{\"shown\":\"x\"}", "read"))).steps.single().stepClass)
    }

    @Test
    fun `a check with no order or pay right refuses a target whose label orders or pays`() {
        val refused = listOf("steps[0].at" + CheckText.ORDER_OR_PAY_REFUSED)

        assertEquals(refused, errors(plan(tap("\"Request UberX\""))))
        assertEquals(refused, errors(plan(tap("3")), chat))
        assertEquals(refused, errors(plan(type("\"Pagar ahora\"", "1"))))
    }

    @Test
    fun `a check with the order or pay right takes such a target as an irreversible step`() {
        val allowed = PlanCheck({ setOf(settings, messaging) }, ordersOrPays = { true })

        fun steps(raw: Any?, seen: ScreenBlock? = null) = assertIs<PlanCheckResult.Valid>(allowed.check(raw, seen)).plan.steps

        assertEquals(StepClass.IRREVERSIBLE, steps(plan(open(), tap("\"Request UberX\""))).last().stepClass)
        assertEquals(StepClass.IRREVERSIBLE, steps(plan(tap("3")), chat).single().stepClass)
        assertEquals(StepClass.IRREVERSIBLE, steps(plan(open(), tap("\"Pay now\"", stepClass = "reversible"))).last().stepClass)
    }

    @Test
    fun `version two scroll round trips as a read step`() {
        for (direction in ScrollDirection.entries) {
            val wire = mapOf(
                "v" to 2,
                "steps" to listOf(
                    mapOf("do" to "open", "app" to settings),
                    mapOf("do" to "scroll", "direction" to direction.wire, "goal" to mapOf("shown" to "Row")),
                ),
            )
            val result = valid(wire)
            val scroll = assertIs<Step.Scroll>(result.steps.last())
            assertEquals(direction, scroll.direction)
            assertEquals("Row", scroll.goal.label.text)
            assertEquals(StepClass.READ, scroll.stepClass)
            assertEquals(wire, PlanWire.toWire(result))
            assertTrue(errors(wire + ("v" to 1)).single().contains("unknown verb"))
        }
    }

    @Test
    fun `scroll requires a direction and exactly one shown goal`() {
        fun checkScroll(direction: String, goal: String) =
            errors(JsonText.read("""{"v":2,"steps":[{"do":"scroll","direction":"$direction","goal":$goal}]}"""))

        assertTrue(checkScroll("forward", """{"shown":"Row"}""").single().contains("earlier open"))
        assertTrue(checkScroll("down", """{"shown":"Row"}""").single().startsWith("steps[0].direction"))
        assertTrue(checkScroll("forward", """{"gone":"Row"}""").single().startsWith("steps[0].goal"))
        assertTrue(checkScroll("backward", """{"shown":"Row","gone":"Other"}""").single().startsWith("steps[0].goal"))
        assertTrue(checkScroll("forward", """{"shown":12}""").single().startsWith("steps[0].goal.shown"))
    }

    @Test
    fun `a transfer requires a value read in a different open app`() {
        val read = """{"do":"read_value","at":"Amount"}"""
        val type = """{"do":"type_value","at":"Match amount"}"""
        fun transfer(version: Int, vararg steps: String) =
            JsonText.read("""{"v":$version,"steps":[${steps.joinToString(",")}]}""")

        val accepted = valid(transfer(3, open(), read, open(messaging), type))
        assertIs<Step.ReadValue>(accepted.steps[1])
        assertIs<Step.TypeValue>(accepted.steps[3])
        assertTrue(errors(transfer(2, open(), read)).single().contains("unknown verb"))
        assertTrue(errors(transfer(3, open(), read, type)).single().contains("another app"))
        assertTrue(errors(transfer(3, open(messaging), type)).single().contains("another app"))
    }

    private val readRows = """{"do":"read_rows"}"""
    private val readImages = """{"do":"read_images"}"""
    private val eachMatch = """{"do":"each_match"}"""
    private val tapRow = """{"do":"tap_row","goal":{"shown":"Attach receipt"},"class":"read"}"""
    private val tapImage = """{"do":"tap_image","goal":{"gone":"Select a receipt"},"class":"read"}"""

    private fun matching(vararg steps: String, version: Int = 4) =
        JsonText.read("""{"v":$version,"steps":[${steps.joinToString(",")}]}""")

    @Test
    fun `version four match steps round trip, and the steps after each_match keep their order`() {
        val wire = matching(open(), readRows, open(messaging), readImages, open(), eachMatch, tapRow, tap("\"Attach receipt\""), tapImage)

        val result = valid(wire)

        assertEquals(
            listOf(Step.ReadRows, Step.ReadImages, Step.EachMatch),
            listOf(result.steps[1], result.steps[3], result.steps[5]),
        )
        assertEquals(MatchSide.ROW, assertIs<Step.TapMatch>(result.steps[6]).side)
        assertEquals(MatchSide.IMAGE, assertIs<Step.TapMatch>(result.steps[8]).side)
        assertEquals(StepClass.READ, result.steps[6].stepClass)
        assertEquals(JsonText.write(wire), JsonText.write(PlanWire.toWire(result)))
        assertTrue(errors(matching(open(), readRows, version = 3)).single().contains("unknown verb"))
    }

    @Test
    fun `match steps need rows and pictures from two apps, and the app of the rows in front`() {
        assertEquals(listOf("steps[0] requires an earlier open step."), errors(matching(readRows)))
        assertEquals(listOf("steps[1] requires a read_rows step in another app."), errors(matching(open(), readImages)))
        assertEquals(listOf("steps[2] requires a read_rows step in another app."), errors(matching(open(), readRows, readImages)))
        assertEquals(
            listOf("steps[4] requires a read_images step, and the app of read_rows in front."),
            errors(matching(open(), readRows, open(messaging), readImages, eachMatch, tapRow)),
        )
        assertEquals(
            listOf("steps[2] requires a read_images step, and the app of read_rows in front."),
            errors(matching(open(), readRows, eachMatch, tapRow)),
        )
    }

    @Test
    fun `each_match is written one time, has steps after it, and those steps only tap or scroll`() {
        val head = arrayOf(open(), readRows, open(messaging), readImages, open(), eachMatch)

        assertEquals(listOf("steps: each_match needs at least one step after it."), errors(matching(*head)))
        assertEquals(
            listOf("steps[7]: after each_match, use tap, tap_row, tap_image and scroll only."),
            errors(matching(*head, tapRow, eachMatch)),
        )
        assertEquals(
            listOf("steps[6]: after each_match, use tap, tap_row, tap_image and scroll only."),
            errors(matching(*head, open(messaging))),
        )
        assertEquals(listOf("steps[1] requires an earlier each_match step."), errors(matching(open(), tapRow)))
        assertEquals(
            listOf("steps[6].class: needs read, reversible or irreversible."),
            errors(matching(*head, tapRow.replace("\"read\"", "\"none\""))),
        )
    }

    @Test
    fun `a match tap takes the class of its goal when the written class is lower`() {
        val toggled = tapRow.replace("{\"shown\":\"Attach receipt\"}", "{\"on\":\"Expensed\"}")
        val result = valid(matching(open(), readRows, open(messaging), readImages, open(), eachMatch, toggled))

        assertEquals(StepClass.REVERSIBLE, result.steps.last().stepClass)
    }

    @Test
    fun `the expense demo plan passes with the two fixture apps resolved`() {
        val mercury = "app.alamos.expense.mercury"
        val photos = "app.alamos.expense.photos"
        val demo = PlanCheck({ setOf(mercury, photos) })
        val raw = JsonText.read(
            """
            {"v":4,"steps":[
             {"do":"open","app":"app.alamos.expense.mercury"},
             {"do":"read_rows"},
             {"do":"open","app":"app.alamos.expense.photos"},
             {"do":"read_images"},
             {"do":"open","app":"app.alamos.expense.mercury"},
             {"do":"each_match"},
             {"do":"tap_row","goal":{"shown":"Attach receipt"},"class":"read"},
             {"do":"tap","at":"Attach receipt","goal":{"shown":"Select a receipt"},"class":"read"},
             {"do":"tap_image","goal":{"gone":"Select a receipt"},"class":"read"},
             {"do":"tap","at":"Mark expensed","goal":{"gone":"Mark expensed"},"class":"read"},
             {"do":"tap","at":"Back","goal":{"shown":"Submit report"},"class":"read"}
            ]}
            """,
        )

        val plan = assertIs<PlanCheckResult.Valid>(demo.check(raw)).plan

        assertEquals(11, plan.steps.size)
        assertEquals(Step.EachMatch, plan.steps[5])
        assertEquals(MatchSide.ROW, assertIs<Step.TapMatch>(plan.steps[6]).side)
        assertEquals(MatchSide.IMAGE, assertIs<Step.TapMatch>(plan.steps[8]).side)
        assertEquals(3, plan.steps.count { it is Step.Tap })
        assertEquals(2, plan.steps.count { it is Step.TapMatch })
        assertTrue(plan.steps.none { (it as? Step.Tap)?.at?.label == "Submit report" })
    }

    @Test
    fun `the checker refuses a version that it does not know`() {
        assertEquals(listOf("v: use a supported language version (1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)."), errors(JsonText.read("{\"v\":12,\"steps\":[${open()}]}")))
        assertEquals(listOf("v: use a supported language version (1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)."), errors(JsonText.read("{\"steps\":[${open()}]}")))
        assertEquals(listOf("plan: needs an object with v and steps."), errors(listOf(1)))
    }

    @Test
    fun `the checker refuses unknown keys, unknown verbs, escalate, and a goal without exactly one known key`() {
        assertTrue(errors(JsonText.read("{\"v\":1,\"steps\":[${open()}],\"lanes\":[]}")).single().startsWith("plan: unknown key \"lanes\""))
        assertTrue(errors(plan("{\"do\":\"open\",\"app\":\"$settings\",\"timeout_ms\":5}")).single().startsWith("steps[0]: unknown key \"timeout_ms\""))
        assertTrue(errors(plan("{\"do\":\"swipe\"}")).single().startsWith("steps[0].do: unknown verb \"swipe\""))
        assertEquals(listOf("steps[0].do: only the local model writes escalate."), errors(plan("{\"do\":\"escalate\",\"why\":\"blocked\"}")))
        assertTrue(errors(plan(tap("\"OK\"", "{\"shown\":\"A\",\"gone\":\"B\"}"))).single().startsWith("steps[0].goal:"))
        assertTrue(errors(plan(tap("\"OK\"", "{\"checked\":\"A\"}"))).single().startsWith("steps[0].goal:"))
        assertTrue(errors(plan(tap("\"OK\"", stepClass = "maybe"))).single().startsWith("steps[0].class:"))
        assertTrue(errors(plan("{\"do\":\"tap\",\"at\":\"OK\"}")).all { it.startsWith("steps[0].") })
    }

    @Test
    fun `a tap whose goal only shows its own target is refused, because the goal holds before the tap`() {
        assertEquals(
            listOf("steps[1].goal.shown: shows the target of the tap, so it holds before the tap and the step is skipped. Name a label that only the next screen shows."),
            errors(plan(open(), tap("\"Timer\"", "{\"shown\":\"Timer\"}"))),
        )
        assertEquals(1, errors(plan(open(), tap("\"Timer\"", "{\"shown\":\"Tim…\"}"))).size)
        valid(plan(open(), tap("\"Timer\"", "{\"gone\":\"Timer\"}")))
        valid(plan(open(), tap("\"Timer\"", "{\"shown\":\"Start\"}")))
    }

    @Test
    fun `the checker reports each broken step`() {
        assertEquals(
            listOf("steps[0].app: \"com.example.none\" is not installed, or resolve_apps did not return it for this request.", "steps[2].text: needs text of 1 to 2000 characters."),
            errors(plan(open("com.example.none"), open(), type("\"Search\"", ""))),
        )
    }
}
