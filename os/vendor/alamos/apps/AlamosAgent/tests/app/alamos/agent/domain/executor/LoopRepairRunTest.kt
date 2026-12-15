package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.CheckText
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

class LoopRepairRunTest {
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
            done(JsonText.read(answers.removeFirst()))
            return DecisionCall {}
        }
    }

    private class Records : Journal {
        val records = mutableListOf<JournalRecord>()
        var earlier = emptySet<Int>()

        override fun write(record: JournalRecord) {
            records += record
        }

        override fun dispatched(runId: String) = earlier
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
        val attached = mutableSetOf<String>()
        val expensed = mutableSetOf<String>()
        var pickerPictures = listOf("IMG_1.jpg", "IMG_2.jpg", "IMG_3.jpg")
        var screen = Screen(null, emptyList())
        private var open: String? = null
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
                name == ATTACH -> show(picker())
                name == MARK -> expensed += requireNotNull(open)
                name == UNDO -> expensed -= requireNotNull(open)
                name == BACK -> open = null
                element.role == Role.IMG -> attached += "$open $name"
                else -> open = name
            }
            if (name != ATTACH) show(if (open == null) list() else detail())
            done(ActionResult.DONE)
        }

        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        private fun show(next: Screen) {
            screen = next
            changed?.invoke(ScreenEvent(null))
        }

        private fun list() = Screen(bank, ROWS.mapIndexed { index, text -> Element(index + 1, Role.ITEM, setOf(Flag.TAP), text = text) } + button(9, SUBMIT))

        private fun detail() = Screen(
            bank,
            listOfNotNull(
                Element(10, Role.TXT, emptySet(), text = "Transaction"),
                button(11, ATTACH),
                if (open in expensed) Element(12, Role.TXT, emptySet(), text = EXPENSED) else button(12, MARK),
                button(13, UNDO).takeIf { open in expensed },
                button(14, BACK),
            ),
        )

        private fun picker() = Screen(
            bank,
            listOf(Element(20, Role.TXT, emptySet(), text = PICKER)) +
                pickerPictures.mapIndexed { index, name -> picture(21 + index, name) } + button(29, CANCEL),
        )
    }

    private fun picture(handle: Int, name: String) = Element(handle, Role.IMG, setOf(Flag.TAP), description = name)

    private fun button(handle: Int, text: String) = Element(handle, Role.BTN, setOf(Flag.TAP), text = text)

    private val serial = Queue()
    private val timers = Timers()
    private val journal = Records()
    private val attachments = MemoryReceiptAttachments()
    private val repair = Repair()
    private val mercury = Mercury()
    private val gallery = Gallery()
    private val events = mutableListOf<RunEvent>()

    private fun step(json: String) = json.dropLast(1) + ",\"screen\":\"bank\",\"after\":[],\"purpose\":\"Do the step for the pair\"}"

    private fun tap(id: String, at: String, goal: String, stepClass: String = "read") =
        step("{\"do\":\"tap\",\"id\":\"$id\",\"at\":\"$at\",\"goal\":$goal,\"class\":\"$stepClass\"}")

    private val picker = tap("picker", ATTACH, "{\"shown\":\"$PICKER\"}")
    private val markAsExpensed = tap("expense", "Mark as expensed", "{\"shown\":\"$EXPENSED\"}", "reversible")
    private val reachExpensed = step("{\"do\":\"reach\",\"id\":\"expense\",\"goal\":{\"shown\":\"$EXPENSED\"},\"class\":\"reversible\"}")

    private val markExpensed = tap("expense", MARK, "{\"shown\":\"$EXPENSED\"}", "reversible")
    private val backToList = tap("list", BACK, "{\"shown\":\"$SUBMIT\"}")

    private fun plan(pickerStep: String = picker, expenseStep: String = markAsExpensed, listStep: String = backToList): Plan {
        val steps = listOf(
            "{\"do\":\"open\",\"id\":\"bank\",\"app\":\"${bank.name}\",\"screen\":\"bank\",\"after\":[],\"purpose\":\"Show the transactions\"}",
            "{\"do\":\"open\",\"id\":\"gallery\",\"app\":\"${photos.name}\",\"screen\":\"gallery\",\"after\":[],\"purpose\":\"Show the receipts\"}",
            "{\"do\":\"read_rows\",\"id\":\"rows\",\"screen\":\"bank\",\"after\":[],\"purpose\":\"Read the transactions\"}",
            "{\"do\":\"read_images\",\"id\":\"receipts\",\"screen\":\"gallery\",\"after\":[],\"purpose\":\"Read the receipts\"}",
            "{\"do\":\"match\",\"id\":\"pairs\",\"rows\":\"rows\",\"images\":\"receipts\",\"after\":[],\"purpose\":\"Pair the receipts\"}",
            step("{\"do\":\"each_match\",\"id\":\"loop\",\"pairs\":\"pairs\"}"),
            step("{\"do\":\"tap_row\",\"id\":\"detail\",\"goal\":{\"shown\":\"$ATTACH\"},\"class\":\"read\"}"),
            pickerStep,
            step("{\"do\":\"tap_image\",\"id\":\"attach\",\"goal\":{\"gone\":\"$PICKER\"},\"class\":\"reversible\"}"),
            expenseStep,
            listStep,
        )
        val raw = JsonText.read("{\"v\":${Language.LAST_VERSION},\"task\":\"$TASK\",\"steps\":[${steps.joinToString(",")}]}")
        return assertIs<PlanCheckResult.Valid>(PlanCheck({ setOf(bank.name, photos.name) }).check(raw)).plan
    }

    private fun start(plan: Plan): PlanRun {
        val runner = PlanRunner(
            HiddenScreens { if (it.name == "bank") mercury else gallery }, timers, journal, serial, MemoryPendingTransfers(),
            today = { Day(2026, 11, 29) }, attachments = attachments, stepRepair = repair,
        )
        return runner.run(RUN, plan, TASK, events::add).also { serial.drain() }
    }

    private fun expire() {
        timers.steps.last().second()
        serial.drain()
    }

    private fun answer(at: String, goal: String = "{\"shown\":\"$EXPENSED\"}", stepClass: String = "reversible") =
        "{\"do\":\"tap\",\"at\":$at,\"goal\":$goal,\"class\":\"$stepClass\"}"

    private val outcome get() = assertIs<RunEvent.Ended>(events.last()).outcome

    private fun repairTaps() = journal.records.filterIsInstance<JournalRecord.Before>().filter { it.repair != null }

    @Test
    fun `a loop tap with a guessed label gets a repair in each turn, and each pair runs`() {
        repair.answers += answer("\"$MARK\"")
        repair.answers += answer("\"$MARK\"")

        start(plan())
        assertEquals(emptyList(), repair.requests)
        expire()
        assertEquals(1, repair.requests.size)
        assertEquals(FailureReason.NOT_FOUND, repair.requests.single().cause)
        assertEquals(mapOf(0 to ReceiptAttachment(RUN, ROWS[0], "IMG_1.jpg"), 1 to ReceiptAttachment(RUN, ROWS[2], "IMG_3.jpg")), attachments.turns(RUN))
        expire()

        assertEquals(RunOutcome.Done, outcome)
        assertEquals(setOf(ROWS[0], ROWS[2]), mercury.expensed)
        assertEquals(setOf("${ROWS[0]} IMG_1.jpg", "${ROWS[2]} IMG_3.jpg"), mercury.attached)
        assertEquals(2, repair.requests.size)
        assertEquals(listOf(10, 15), repairTaps().map { it.step.number })
        assertEquals(emptyMap(), attachments.turns(RUN))
    }

    @Test
    fun `each turn has its own repair budget for a loop step`() {
        repeat(StepRepair.PER_STEP - 1) { repair.answers += answer("\"$MARK\"", stepClass = "irreversible") }
        repair.answers += answer("\"$MARK\"")
        repair.answers += answer("\"$MARK\"")

        start(plan())
        expire()
        assertEquals(StepRepair.PER_STEP, repair.requests.size)
        expire()

        assertEquals(RunOutcome.Done, outcome)
        assertEquals(StepRepair.PER_STEP + 1, repair.requests.size)
        assertEquals(emptyList(), repair.requests.last().tried)
        assertEquals(setOf(ROWS[0], ROWS[2]), mercury.expensed)
    }

    @Test
    fun `a reach step in the loop runs once for each pair with the step repair`() {
        repair.answers += answer("\"$MARK\"")
        repair.answers += answer("\"$MARK\"")

        start(plan(expenseStep = reachExpensed))

        assertEquals(RunOutcome.Done, outcome)
        assertEquals(2, repair.requests.size)
        assertTrue(repair.requests.all { it.step is Step.Reach && it.cause == FailureReason.DELEGATED })
        assertEquals(setOf(ROWS[0], ROWS[2]), mercury.expensed)
        assertEquals(2, events.count { it == RunEvent.ScreenAction(9, StepRepair.REACH_ACTIVITY) })
    }

    @Test
    fun `a repair answer that selects a receipt picture is refused, and no tap runs`() {
        start(plan(pickerStep = tap("picker", ATTACH, "{\"shown\":\"Choose a receipt\"}")))
        val number = ScreenBlock.of(mercury.screen).numbered.indexOfFirst { it.label == "IMG_1.jpg" } + 1
        repair.answers += answer("$number", "{\"gone\":\"$PICKER\"}")
        repair.answers += answer("\"IMG_3.jpg\"", "{\"gone\":\"$PICKER\"}")
        repair.answers += "{\"do\":\"escalate\",\"why\":\"no_way\"}"
        expire()

        val failed = assertIs<RunOutcome.Failed>(outcome)
        assertEquals(7, failed.index)
        assertEquals(3, repair.requests.size)
        val refusal = listOf(RepairSchema.STEP + "." + Key.AT + CheckText.RECEIPT_PICTURE)
        assertEquals(listOf(refusal, refusal), failed.escalation?.tried?.map { assertIs<RepairTry.Rejected>(it).errors })
        assertTrue(mercury.actions.none { "IMG" in it }, mercury.actions.toString())
        assertEquals(emptySet(), mercury.attached)
    }

    @Test
    fun `a repair answer that opens a row of read_rows is refused, and no row opens`() {
        repair.answers += answer("\"${ROWS[1]}\"", "{\"shown\":\"$ATTACH\"}", "read")
        repair.answers += "{\"do\":\"escalate\",\"why\":\"no_way\"}"

        start(plan(expenseStep = markExpensed, listStep = tap("list", BACK, "{\"shown\":\"Transactions\"}")))
        expire()

        val failed = assertIs<RunOutcome.Failed>(outcome)
        assertEquals(10, failed.index)
        assertEquals(2, repair.requests.size)
        val refusal = listOf(RepairSchema.STEP + "." + Key.AT + CheckText.MATCHED_ROW)
        assertEquals(listOf(refusal), failed.escalation?.tried?.map { assertIs<RepairTry.Rejected>(it).errors })
        assertEquals(listOf("tap ${ROWS[0]}"), mercury.actions.filter { it.removePrefix("tap ") in ROWS })
    }

    @Test
    fun `a tap_image step in the loop that fails gets no repair`() {
        mercury.pickerPictures = listOf("IMG_2.jpg")

        start(plan())
        expire()

        val failed = assertIs<RunOutcome.Failed>(outcome)
        assertEquals(8, failed.index)
        assertEquals(FailureReason.NOT_FOUND, failed.reason)
        assertEquals(emptyList(), repair.requests)
    }

    @Test
    fun `a gone goal in a loop turn needs its label on a screen of that turn`() {
        mercury.expensed += ROWS[2]

        start(plan(expenseStep = tap("expense", MARK, "{\"gone\":\"$MARK\"}", "reversible")))

        assertEquals(listOf("tap $MARK"), mercury.actions.filter { it == "tap $MARK" })
        assertEquals(1, events.count { it == RunEvent.StepDone(9) })
        assertEquals(0, events.count { it == RunEvent.StepSkipped(9) })
        assertTrue(events.none { it is RunEvent.Ended })
    }

    @Test
    fun `a resumed receipt run gets no repair`() {
        journal.earlier = setOf(7)
        attachments.started(0, ReceiptAttachment(RUN, ROWS[0], "IMG_1.jpg"))
        repair.answers += answer("\"$MARK\"")

        start(plan())
        expire()

        val failed = assertIs<RunOutcome.Failed>(outcome)
        assertEquals(9, failed.index)
        assertEquals(FailureReason.NOT_FOUND, failed.reason)
        assertEquals(emptyList(), repair.requests)
        assertEquals(emptySet(), mercury.expensed)
    }

    private companion object {
        const val RUN = "run"
        const val TASK = "Attach each receipt of the trip and expense each transaction"
        val ROWS = listOf("Coffee Nov 24 \$6.75", "Lyft Nov 25 \$18.40", "Hotel Nov 26 \$212.00")
        const val ATTACH = "ATTACH RECEIPT"
        const val MARK = "MARK EXPENSED"
        const val UNDO = "UNDO EXPENSE"
        const val EXPENSED = "Expensed"
        const val BACK = "BACK"
        const val SUBMIT = "SUBMIT REPORT"
        const val PICKER = "Select a receipt"
        const val CANCEL = "CANCEL"
    }
}
