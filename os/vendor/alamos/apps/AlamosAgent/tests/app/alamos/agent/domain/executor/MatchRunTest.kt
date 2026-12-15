package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.MatchSide
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.Verb
import app.alamos.agent.domain.command.WrittenGoal
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals

class MatchRunTest {
    private val bank = PackageName("app.bank")
    private val photos = PackageName("app.photos")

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
        val stepExpiries = mutableMapOf<Verb, () -> Unit>()
        val retries = ArrayDeque<() -> Unit>()
        var retriesAllowed = 0
        override fun forStep(verb: Verb, expired: () -> Unit): ScheduledDeadline {
            stepExpiries[verb] = expired
            return ScheduledDeadline({ false }) {}
        }

        override fun forScreenRecovery(expired: () -> Unit) = ScheduledDeadline({ false }) {}
        override fun forFinalRead(expired: () -> Unit) = ScheduledDeadline({ false }) {}

        override fun recoverRead(attempt: Int, retry: () -> Unit): Deadline? {
            if (attempt > retriesAllowed) return null
            retries.addLast(retry)
            return Deadline {}
        }
    }

    private inner class Phone : HiddenScreen {
        var screen = Screen(null, emptyList())
        val actions = mutableListOf<String>()
        val goals = mutableListOf<String>()
        val texts = mutableMapOf<String, List<String>?>()
        val verdicts = mutableMapOf<String, ImageVerdict>()
        val heldReads = ArrayDeque<Pair<String, (List<String>?) -> Unit>>()
        var holdReads = false
        var imageReads = 0
        var cancelled = 0
        var attached = setOf<String>()
        var expensed = setOf<String>()
        private var open: String? = null
        private var changed: ((ScreenEvent) -> Unit)? = null

        override fun watch(changed: (ScreenEvent) -> Unit): Watch {
            this.changed = changed
            return Watch { this.changed = null }
        }

        override fun read(app: PackageName?, done: (Screen?) -> Unit) = done(screen)

        override fun readImage(app: PackageName, image: Element, done: (List<String>?) -> Unit): Deadline {
            imageReads++
            val name = requireNotNull(image.label)
            if (holdReads) heldReads.addLast(name to done) else done(texts[name])
            return Deadline { cancelled++ }
        }

        override fun verifyImage(app: PackageName, image: Element, goal: String, done: (ImageVerdict) -> Unit): Deadline {
            goals += "${image.label} $goal"
            done(verdicts[image.label] ?: ImageVerdict.MATCH)
            return Deadline { cancelled++ }
        }

        override fun open(app: PackageName, done: (ActionResult) -> Unit) {
            actions += "open ${app.name}"
            show(if (app == bank) list() else gallery)
            done(ActionResult.DONE)
        }

        override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) {
            val name = requireNotNull(element.label)
            actions += "tap $name"
            when {
                name == ATTACH -> show(picker())
                name == MARK -> {
                    expensed = expensed + requireNotNull(open)
                    show(detail())
                }
                name == BACK -> {
                    open = null
                    show(list())
                }
                element.role == Role.IMG -> {
                    attached = attached + "${open} $name"
                    show(detail())
                }
                else -> {
                    open = name
                    show(detail())
                }
            }
            done(ActionResult.DONE)
        }

        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) = done(ActionResult.FAILED)

        fun show(next: Screen) {
            screen = next
            changed?.invoke(ScreenEvent(null))
        }

        var rows = listOf("Coffee Nov 24 \$6.75", "Lyft Nov 25 \$18.40", "Hotel Nov 26 \$212.00")
        var gallery = pictures("IMG_1.jpg", "IMG_2.jpg", "IMG_3.jpg")

        fun pictures(vararg names: String) = Screen(
            photos,
            names.mapIndexed { index, name -> Element(40 + index, Role.IMG, setOf(Flag.TAP), description = name) },
        )

        private fun list() = Screen(
            bank,
            rows.mapIndexed { index, text -> Element(index + 1, Role.ITEM, setOf(Flag.TAP), text = text) } + button(9, SUBMIT),
        )

        private fun detail() = Screen(
            bank,
            listOfNotNull(
                Element(10, Role.TXT, emptySet(), text = "Transaction"),
                button(11, ATTACH),
                button(12, MARK).takeUnless { open in expensed },
                button(13, BACK),
            ),
        )

        private fun picker() = Screen(
            bank,
            listOf(Element(20, Role.TXT, emptySet(), text = PICKER)) +
                gallery.elements.map { it.copy(handle = it.handle + 20) },
        )

        private fun button(handle: Int, text: String) = Element(handle, Role.BTN, setOf(Flag.TAP), text = text)
    }

    private val serial = Queue()
    private val timers = Timers()
    private val phone = Phone()
    private val events = mutableListOf<String>()
    private val journal = mutableListOf<String>()

    private fun shown(text: String) = WrittenGoal.Shown(Label(text))

    private fun gone(text: String) = WrittenGoal.Gone(Label(text))

    private fun tap(at: String, goal: WrittenGoal) = Step.Tap(At.Named(Label(at)), goal, StepClass.READ)

    private val plan = Plan(
        Language.CURRENT_VERSION,
        listOf(
            Step.Open(bank),
            Step.ReadRows,
            Step.Open(photos),
            Step.ReadImages,
            Step.Open(bank),
            Step.EachMatch,
            Step.TapMatch(MatchSide.ROW, shown(ATTACH), StepClass.READ),
            tap(ATTACH, shown(PICKER)),
            Step.TapMatch(MatchSide.IMAGE, gone(PICKER), StepClass.READ),
            tap(MARK, gone(MARK)),
            tap(BACK, shown(SUBMIT)),
        ),
    )

    private fun start(trace: ((String) -> Unit)? = null): PlanRun {
        val writer = Journal { record ->
            journal += when (record) {
                is JournalRecord.Before -> "before ${record.step.number} ${(record.action as? Step.Tap)?.at?.label}"
                is JournalRecord.After -> "after ${record.step.number} ${record.result}"
                is JournalRecord.NoAction -> "none ${record.step.number} ${record.result} images ${record.timing.imageReads}"
                is JournalRecord.LateAction, is JournalRecord.Escalated -> "other ${record.step.number}"
            }
        }
        val listener = RunListener { event ->
            when (event) {
                is RunEvent.ScreenAction -> Unit
                is RunEvent.Matched -> events += "matched ${event.count.matched}/${event.count.rows}"
                is RunEvent.Ended -> events += "end ${event.outcome}"
                is RunEvent.StepStarted -> if (event.step is Step.Tap) events += "start ${event.index + 1} ${(event.step as Step.Tap).at.label}"
                is RunEvent.StepDone, is RunEvent.StepSkipped, is RunEvent.Called, is RunEvent.Shown, is RunEvent.Previewed -> Unit
            }
        }
        val run = PlanRunner(phone, timers, writer, serial, MemoryPendingTransfers(), traceLine = trace).run("run", plan, listener)
        serial.drain()
        return run
    }

    private fun receipts() {
        phone.texts["IMG_1.jpg"] = listOf("Blue Bottle", "TOTAL \$6.75", "11/24/2026")
        phone.texts["IMG_2.jpg"] = listOf("Sunset")
        phone.texts["IMG_3.jpg"] = listOf("Grand Hotel", "Room 200.00", "Total 212.00", "Nov 26, 2026")
    }

    @Test
    fun `trace separates image reads from verification and closes every attempt`() {
        receipts()
        val lines = mutableListOf<String>()
        start(lines::add)
        val starts = lines.filter { " outcome=start " in it }
        val ends = lines.filterNot { " outcome=start " in it }
        fun keys(events: List<String>) = events.map { it.substringBefore(" at_ns=") }.sorted()
        assertEquals(keys(starts), keys(ends))
        assertEquals(3, starts.count { " op=image_read " in it })
        assertEquals(2, starts.count { " op=image_verify " in it })
        assertEquals(false, lines.any { "Coffee" in it || "IMG_1" in it })
    }

    @Test
    fun `each confirmed pair runs the steps after each_match one time, in row order, and a row with no picture stays`() {
        receipts()

        start()

        assertEquals(
            listOf(
                "open app.bank", "open app.photos", "open app.bank",
                "tap Coffee Nov 24 \$6.75", "tap $ATTACH", "tap IMG_1.jpg", "tap $MARK", "tap $BACK",
                "tap Hotel Nov 26 \$212.00", "tap $ATTACH", "tap IMG_3.jpg", "tap $MARK", "tap $BACK",
            ),
            phone.actions,
        )
        assertEquals(setOf("Coffee Nov 24 \$6.75 IMG_1.jpg", "Hotel Nov 26 \$212.00 IMG_3.jpg"), phone.attached)
        assertEquals(setOf("Coffee Nov 24 \$6.75", "Hotel Nov 26 \$212.00"), phone.expensed)
        assertEquals(listOf("IMG_1.jpg TOTAL \$6.75", "IMG_3.jpg Total 212.00"), phone.goals)
        assertEquals("matched 2/3", events.single { it.startsWith("matched") })
        assertEquals("end Done", events.last())
        assertEquals(1, events.count { it.startsWith("end") })
    }

    @Test
    fun `each turn of the loop has its own journal numbers, and the journal names the row and the picture`() {
        receipts()

        start()

        assertEquals("none 4 Done images 5", journal.single { it.startsWith("none 4 ") })
        assertEquals("none 6 Done images 0", journal.single { it.startsWith("none 6 ") })
        assertEquals(
            listOf("before 7 Coffee Nov 24 \$6.75", "before 9 IMG_1.jpg", "before 12 Hotel Nov 26 \$212.00", "before 14 IMG_3.jpg"),
            journal.filter { it.startsWith("before") && ("Nov" in it || "IMG" in it) },
        )
        assertEquals((7..16).map { "after $it Done" }, journal.filter { it.startsWith("after") }.takeLast(10))
        assertEquals(journal.size, journal.distinct().size)
    }

    @Test
    fun `no pair ends the run after each_match with no change`() {
        phone.texts["IMG_1.jpg"] = listOf("Sunset")
        phone.texts["IMG_2.jpg"] = listOf("TOTAL \$6.75", "Nov 30")
        phone.texts["IMG_3.jpg"] = emptyList()

        start()

        assertEquals(listOf("open app.bank", "open app.photos", "open app.bank"), phone.actions)
        assertEquals(listOf("matched 0/3", "end Done"), events)
        assertEquals("none 6 Done images 0", journal.last())
    }

    @Test
    fun `a mismatch verdict removes the pair, and the other pair runs`() {
        receipts()
        phone.verdicts["IMG_1.jpg"] = ImageVerdict.MISMATCH

        start()

        assertEquals(setOf("Hotel Nov 26 \$212.00"), phone.expensed)
        assertEquals("matched 1/3", events.first { it.startsWith("matched") })
    }

    @Test
    fun `an uncertain verdict never becomes a match, and the step fails at its deadline`() {
        receipts()
        phone.verdicts["IMG_3.jpg"] = ImageVerdict.UNCERTAIN

        start()
        assertEquals(emptyList(), events)
        timers.stepExpiries.getValue(Verb.READ_IMAGES).invoke()
        serial.drain()

        assertEquals(listOf("end Failed(index=3, reason=READ_FAILED, escalation=null)"), events)
        assertEquals(listOf("open app.bank", "open app.photos"), phone.actions)
    }

    @Test
    fun `a picture that cannot be read is read again, and then all pictures are read again`() {
        receipts()
        phone.texts["IMG_2.jpg"] = null
        timers.retriesAllowed = 1

        start()
        assertEquals(2, phone.imageReads)
        phone.texts["IMG_2.jpg"] = listOf("Sunset")
        timers.retries.removeFirst().invoke()
        serial.drain()

        assertEquals(5, phone.imageReads)
        assertEquals("matched 2/3", events.first { it.startsWith("matched") })
        assertEquals("end Done", events.last())
    }

    @Test
    fun `a screen change during the picture read drops the old answer and reads the new screen`() {
        receipts()
        phone.holdReads = true

        start()
        val (name, stale) = phone.heldReads.removeFirst()
        assertEquals("IMG_1.jpg", name)
        phone.gallery = phone.pictures("IMG_3.jpg")
        phone.show(phone.gallery)
        serial.drain()
        stale(listOf("TOTAL \$18.40", "Nov 25"))
        serial.drain()

        assertEquals(1, phone.cancelled)
        assertEquals(listOf("IMG_3.jpg"), phone.heldReads.map { it.first })
        phone.heldReads.removeFirst().second(phone.texts["IMG_3.jpg"])
        serial.drain()
        assertEquals("matched 1/3", events.first { it.startsWith("matched") })
        assertEquals(setOf("Hotel Nov 26 \$212.00 IMG_3.jpg"), phone.attached)
    }

    @Test
    fun `stop during the picture read cancels the read, and a late answer does nothing`() {
        receipts()
        phone.holdReads = true

        val run = start()
        run.stop()
        serial.drain()
        phone.heldReads.removeFirst().second(phone.texts["IMG_1.jpg"])
        serial.drain()

        assertEquals(listOf("end Stopped"), events)
        assertEquals(1, phone.cancelled)
        assertEquals(1, phone.imageReads)
    }

    @Test
    fun `a matched row whose name cannot be undone stops for the confirmation of the user`() {
        phone.rows = listOf("Delete fee Nov 24 \$6.75")
        receipts()

        start()

        assertEquals(listOf("open app.bank", "open app.photos", "open app.bank"), phone.actions)
        assertEquals("end Failed(index=6, reason=NEEDS_CONFIRMATION, escalation=null)", events.last())
    }

    private companion object {
        const val ATTACH = "Attach receipt"
        const val MARK = "Mark expensed"
        const val BACK = "Back"
        const val SUBMIT = "Submit report"
        const val PICKER = "Select a receipt"
    }
}
