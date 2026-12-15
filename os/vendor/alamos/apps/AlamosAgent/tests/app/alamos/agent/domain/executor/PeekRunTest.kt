package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.CheckText
import app.alamos.agent.domain.command.DeviceKey
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Key
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanCheck
import app.alamos.agent.domain.command.PlanCheckResult
import app.alamos.agent.domain.command.RepairSchema
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScreenBlock
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.Verb
import app.alamos.agent.domain.json.JsonText
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PeekRunTest {
    private val bank = PackageName("app.alamos.expense.mercury")
    private val photos = PackageName("app.alamos.expense.photos")

    private class Queue : Executor {
        private val tasks = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            tasks.addLast(command)
        }

        fun drain() {
            while (true) (tasks.removeFirstOrNull() ?: return).run()
        }
    }

    private class Timers : Deadlines {
        val steps = mutableListOf<Pair<Verb, () -> Unit>>()
        override fun forStep(verb: Verb, expired: () -> Unit): ScheduledDeadline {
            steps += verb to expired
            return ScheduledDeadline({ false }) {}
        }

        override fun forScreenRecovery(expired: () -> Unit) = ScheduledDeadline({ false }) {}
        override fun forFinalRead(expired: () -> Unit) = ScheduledDeadline({ false }) {}
        override fun recoverRead(attempt: Int, retry: () -> Unit): Deadline? = null
    }

    private class Repair : StepRepair {
        val requests = mutableListOf<StepRepairRequest>()
        val answers = ArrayDeque<String>()

        override fun repair(request: StepRepairRequest, done: (Any?) -> Unit): DecisionCall {
            requests += request
            done(answers.removeFirstOrNull()?.let(JsonText::read))
            return DecisionCall {}
        }
    }

    private class Records : Journal {
        val records = mutableListOf<JournalRecord>()

        override fun write(record: JournalRecord) {
            records += record
        }

        override fun dispatched(runId: String) = emptySet<Int>()
    }

    private inner class Gallery : HiddenScreen {
        private val texts = mapOf(
            "IMG_1.jpg" to listOf("Blue Bottle", "TOTAL \$6.75", "11/24/2026"),
            "IMG_2.jpg" to listOf("Sunset"),
            "IMG_3.jpg" to listOf("Grand Hotel", "Room 200.00", "Total 212.00", "Nov 26, 2026"),
        )
        private var screen = Screen(null, emptyList())

        override fun watch(changed: (ScreenEvent) -> Unit) = Watch {}

        override fun read(app: PackageName?, done: (Screen?) -> Unit) = done(screen)

        override fun readImage(app: PackageName, image: Element, done: (List<String>?) -> Unit): Deadline {
            done(texts[image.label])
            return Deadline {}
        }

        override fun verifyImage(app: PackageName, image: Element, goal: String, done: (ImageVerdict) -> Unit): Deadline {
            done(ImageVerdict.MATCH)
            return Deadline {}
        }

        override fun open(app: PackageName, done: (ActionResult) -> Unit) {
            screen = Screen(photos, texts.keys.mapIndexed { index, name -> picture(40 + index, name) })
            done(ActionResult.DONE)
        }

        override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)
    }

    private inner class Mercury : HiddenScreen {
        val actions = mutableListOf<String>()
        val changes = mutableListOf<String>()
        val seen = mutableListOf<Screen>()
        var rows = ROWS
        var rowsOpen = true
        var backWorks = true
        var screen = Screen(null, emptyList())
        private val path = mutableListOf<String>()
        private var changed: ((ScreenEvent) -> Unit)? = null

        override fun watch(changed: (ScreenEvent) -> Unit): Watch {
            this.changed = changed
            return Watch { this.changed = null }
        }

        override fun read(app: PackageName?, done: (Screen?) -> Unit) = done(screen)

        override fun open(app: PackageName, done: (ActionResult) -> Unit) {
            actions += "open"
            show(list())
            done(ActionResult.DONE)
        }

        override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) {
            val name = requireNotNull(element.label)
            actions += "tap $name"
            when {
                name in rows -> if (rowsOpen) path += name
                name == ATTACH -> path += PICKER
                name == CANCEL -> path.removeLastOrNull()
                name == MARK || element.role == Role.IMG -> changes += name
            }
            show(screenOf())
            done(ActionResult.DONE)
        }

        override fun press(app: PackageName, key: DeviceKey, done: (ActionResult) -> Unit) {
            actions += key.wire
            if (!backWorks) return done(ActionResult.FAILED)
            path.removeLastOrNull()
            show(screenOf())
            done(ActionResult.DONE)
        }

        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        private fun screenOf() = when (path.lastOrNull()) {
            null -> list()
            PICKER -> picker()
            else -> detail()
        }

        private fun show(next: Screen) {
            screen = next
            seen += next
            changed?.invoke(ScreenEvent(null))
        }

        fun list() = Screen(bank, rows.mapIndexed { index, text -> Element(index + 1, Role.ITEM, setOf(Flag.TAP), text = text) } + button(9, SUBMIT))

        fun detail() = Screen(
            bank,
            listOf(Element(10, Role.TXT, emptySet(), text = "Transaction"), button(11, ATTACH), button(12, MARK)),
        )

        fun picker() = Screen(
            bank,
            listOf(Element(20, Role.TXT, emptySet(), text = PICKER)) +
                listOf("IMG_1.jpg", "IMG_3.jpg").mapIndexed { index, name -> picture(21 + index, name) } + button(29, CANCEL),
        )
    }

    private fun picture(handle: Int, name: String) = Element(handle, Role.IMG, setOf(Flag.TAP), description = name)

    private fun button(handle: Int, text: String) = Element(handle, Role.BTN, setOf(Flag.TAP), text = text)

    private val serial = Queue()
    private val timers = Timers()
    private val journal = Records()
    private val repair = Repair()
    private val mercury = Mercury()
    private val gallery = Gallery()
    private val events = mutableListOf<RunEvent>()

    private fun plan(): Plan {
        val steps = listOf(
            "{\"do\":\"open\",\"id\":\"bank\",\"app\":\"${bank.name}\",\"screen\":\"bank\",\"after\":[],\"purpose\":\"Show the transactions\"}",
            "{\"do\":\"open\",\"id\":\"gallery\",\"app\":\"${photos.name}\",\"screen\":\"gallery\",\"after\":[],\"purpose\":\"Show the receipts\"}",
            "{\"do\":\"read_rows\",\"id\":\"rows\",\"screen\":\"bank\",\"after\":[],\"purpose\":\"Read the transactions\"}",
            "{\"do\":\"read_images\",\"id\":\"receipts\",\"screen\":\"gallery\",\"after\":[],\"purpose\":\"Read the receipts\"}",
            "{\"do\":\"match\",\"id\":\"pairs\",\"rows\":\"rows\",\"images\":\"receipts\",\"after\":[],\"purpose\":\"Pair the receipts\"}",
            "{\"do\":\"peek\",\"id\":\"look\",\"pairs\":\"pairs\",\"screen\":\"bank\",\"after\":[],\"purpose\":\"$PURPOSE\"}",
        )
        val raw = JsonText.read("{\"v\":${Language.LAST_VERSION},\"task\":\"$TASK\",\"steps\":[${steps.joinToString(",")}]}")
        return assertIs<PlanCheckResult.Valid>(PlanCheck({ setOf(bank.name, photos.name) }).check(raw)).plan
    }

    private fun start(stepRepair: StepRepair? = repair): PlanRun {
        val runner = PlanRunner(
            HiddenScreens { if (it.name == "bank") mercury else gallery }, timers, journal, serial, MemoryPendingTransfers(),
            today = { Day(2026, 11, 29) }, stepRepair = stepRepair,
        )
        return runner.run(RUN, plan(), TASK, events::add).also { serial.drain() }
    }

    private fun expire() {
        timers.steps.last().second()
        serial.drain()
    }

    private fun tap(at: String, goal: String) = "{\"do\":\"tap\",\"at\":$at,\"goal\":$goal,\"class\":\"read\"}"

    private val done = "{\"do\":\"done\"}"

    private val outcome get() = assertIs<RunEvent.Ended>(events.last()).outcome

    private val preview get() = events.filterIsInstance<RunEvent.Previewed>().single().also { assertEquals(PEEK, it.index) }.preview

    private fun block(screen: Screen) = ScreenBlock.of(screen).text

    private fun opened(verb: Verb, label: String, screen: Screen) = PreviewScreen(PreviewMove(verb, label), block(screen))

    @Test
    fun `peek opens the first pair, lets the step repair open the screens of the purpose, and goes back to the list`() {
        repair.answers += tap("\"$ATTACH\"", "{\"shown\":\"$PICKER\"}")
        repair.answers += done

        start()

        assertEquals(RunOutcome.Done, outcome)
        assertEquals(listOf("open", "tap ${ROWS[0]}", "tap $ATTACH", "back", "back"), mercury.actions)
        assertEquals(emptyList(), mercury.changes)
        assertEquals(
            Preview(
                2,
                listOf(
                    PreviewScreen(null, block(mercury.list())),
                    opened(Verb.TAP_ROW, ROWS[0], mercury.detail()),
                    opened(Verb.TAP, ATTACH, mercury.picker()),
                ),
                listShown = true,
            ),
            preview,
        )
        assertEquals(2, repair.requests.size)
        assertTrue(repair.requests.all { it.step == Step.Peek && it.cause == FailureReason.DELEGATED && it.purpose == PURPOSE })
        assertEquals(listOf(block(mercury.detail()), block(mercury.picker())), repair.requests.map { it.screen })
        assertEquals(2, events.count { it == RunEvent.ScreenAction(PEEK, StepRepair.PREVIEW_ACTIVITY) })
        assertEquals(RunEvent.StepDone(PEEK), events[events.size - 2])
    }

    @Test
    fun `peek asks the step repair at most three times`() {
        repair.answers += tap("\"$ATTACH\"", "{\"shown\":\"$PICKER\"}")
        repair.answers += tap("\"$CANCEL\"", "{\"gone\":\"$PICKER\"}")
        repair.answers += tap("\"$ATTACH\"", "{\"shown\":\"$PICKER\"}")
        repair.answers += done

        start()

        assertEquals(RunOutcome.Done, outcome)
        assertEquals(Preview.LOOKS, repair.requests.size)
        assertEquals(
            listOf("open", "tap ${ROWS[0]}", "tap $ATTACH", "tap $CANCEL", "tap $ATTACH", "back", "back"),
            mercury.actions,
        )
        assertEquals(5, preview.screens.size)
        assertEquals(PreviewMove(Verb.TAP, ATTACH), preview.screens.last().move)
        assertTrue(preview.listShown)
    }

    @Test
    fun `a repair answer in peek that selects a receipt picture or a change is refused, and nothing changes`() {
        repair.answers += tap("\"$ATTACH\"", "{\"shown\":\"$PICKER\"}")
        repair.answers += tap("\"IMG_1.jpg\"", "{\"gone\":\"$PICKER\"}")
        repair.answers += "{\"do\":\"tap\",\"at\":\"$CANCEL\",\"goal\":{\"shown\":\"Transaction\"},\"class\":\"reversible\"}"

        start()

        assertEquals(RunOutcome.Done, outcome)
        assertEquals(listOf("open", "tap ${ROWS[0]}", "tap $ATTACH", "back", "back"), mercury.actions)
        assertEquals(emptyList(), mercury.changes)
        val rejected = repair.requests.last().tried.filterIsInstance<RepairTry.Rejected>().map { it.errors }
        assertEquals(listOf(listOf(RepairSchema.STEP + "." + Key.AT + CheckText.RECEIPT_PICTURE)), rejected)
        assertEquals(3, preview.screens.size)
    }

    @Test
    fun `peek with no pairs ends done, opens nothing and asks nothing`() {
        mercury.rows = listOf("Gym Nov 20 \$40.00")

        start()

        assertEquals(RunOutcome.Done, outcome)
        assertEquals(Preview(0, emptyList(), listShown = true), preview)
        assertEquals(listOf("open"), mercury.actions)
        assertEquals(emptyList(), repair.requests)
    }

    @Test
    fun `an escalate answer ends the look, and peek presses back at most once more than the screens it opened`() {
        mercury.backWorks = false
        repair.answers += "{\"do\":\"escalate\",\"why\":\"no_way\"}"

        start()

        assertEquals(RunOutcome.Done, outcome)
        assertEquals(listOf("open", "tap ${ROWS[0]}", "back", "back"), mercury.actions)
        assertEquals(1, repair.requests.size)
        assertEquals(false, preview.listShown)
        assertEquals(listOf(null, PreviewMove(Verb.TAP_ROW, ROWS[0])), preview.screens.map { it.move })
    }

    @Test
    fun `without the step repair, peek keeps the list and the first item and goes back`() {
        start(stepRepair = null)

        assertEquals(RunOutcome.Done, outcome)
        assertEquals(listOf("open", "tap ${ROWS[0]}", "back"), mercury.actions)
        assertEquals(listOf(block(mercury.list()), block(mercury.detail())), preview.screens.map { it.block })
        assertTrue(preview.listShown)
    }

    @Test
    fun `a row tap that does not open the row fails the peek, and the step repair is not asked`() {
        mercury.rowsOpen = false

        start()
        expire()

        val failed = assertIs<RunOutcome.Failed>(outcome)
        assertEquals(PEEK, failed.index)
        assertEquals(FailureReason.TIMEOUT, failed.reason)
        assertEquals(emptyList(), repair.requests)
        assertTrue(events.none { it is RunEvent.Previewed })
    }

    private companion object {
        const val RUN = "run"
        const val PEEK = 5
        const val TASK = "Attach each receipt of the trip"
        const val PURPOSE = "Open the item and the receipt picker"
        val ROWS = listOf("Coffee Nov 24 \$6.75", "Lyft Nov 25 \$18.40", "Hotel Nov 26 \$212.00")
        const val ATTACH = "ATTACH RECEIPT"
        const val MARK = "MARK EXPENSED"
        const val SUBMIT = "SUBMIT REPORT"
        const val PICKER = "Select a receipt"
        const val CANCEL = "CANCEL"
    }
}
