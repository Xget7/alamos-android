package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanCheck
import app.alamos.agent.domain.command.PlanCheckResult
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScreenName
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.Verb
import app.alamos.agent.domain.function.FunctionCall
import app.alamos.agent.domain.function.FunctionCaller
import app.alamos.agent.domain.function.FunctionName
import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.agent.domain.json.JsonText
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GraphRunTest {
    private val screenActions = mutableListOf<RunEvent.ScreenAction>()

    private val bank = PackageName("app.bank")
    private val photos = PackageName("app.photos")
    private val notes = PackageName("app.notes")
    private val check = PlanCheck({ setOf(bank.name, photos.name, notes.name) })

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
        val stepExpiries = mutableListOf<Pair<Verb, () -> Unit>>()
        override fun forStep(verb: Verb, expired: () -> Unit): ScheduledDeadline {
            stepExpiries += verb to expired
            return ScheduledDeadline({ false }) {}
        }

        val recoveryExpiries = mutableListOf<() -> Unit>()
        override fun forScreenRecovery(expired: () -> Unit): ScheduledDeadline {
            recoveryExpiries += expired
            return ScheduledDeadline({ false }) {}
        }
        override fun forFinalRead(expired: () -> Unit) = ScheduledDeadline({ false }) {}

        override fun recoverRead(attempt: Int, retry: () -> Unit): Deadline? = null
    }

    private var serial = Queue()
    private val attachments = MemoryReceiptAttachments()
    private lateinit var lastPlan: Plan
    private val timers = Timers()
    private val log = mutableListOf<String>()
    private val events = mutableListOf<String>()
    private val records = mutableListOf<JournalRecord>()
    private val lines = mutableListOf<String>()
    private val sides = mutableMapOf<String, Side>()
    private var progress = RunProgress.START
    private var onStart: (Int) -> Unit = {}
    private var decision: ScreenDecision? = null
    private var now = 0L
    private var imagesInFlight = 0
    private var mostImages = 0

    private inner class Side(private val name: String) : HiddenScreen {
        var screen = Screen(null, emptyList())
        val pages = mutableMapOf<PackageName, Screen>()
        val taps = mutableMapOf<String, Screen>()
        val texts = mutableMapOf<String, List<String>>()
        val heldTree = ArrayDeque<() -> Unit>()
        val heldImages = ArrayDeque<() -> Unit>()
        var jpeg: String? = "fixture jpeg"
        var scrolled: Screen? = null
        var holdTree = false
        var holdImages = false
        var twice = false
        var holdTapOn: String? = null
        val heldTaps = ArrayDeque<() -> Unit>()
        var watching = false
        var shownOn: Int? = null
        private var changed: ((ScreenEvent) -> Unit)? = null

        override val display: Int? get() = shownOn

        init {
            sides[name] = this
        }

        override fun watch(changed: (ScreenEvent) -> Unit): Watch {
            this.changed = changed
            watching = true
            return Watch {
                watching = false
                this.changed = null
            }
        }

        override fun read(app: PackageName?, done: (Screen?) -> Unit) {
            val deliver = {
                val seen = screen
                done(seen)
                if (twice) done(seen)
            }
            if (holdTree) heldTree.addLast(deliver) else deliver()
        }

        override fun decisionFrame(app: PackageName, done: (String?) -> Unit): Deadline {
            done(jpeg)
            return Deadline {}
        }

        override fun readImage(app: PackageName, image: Element, done: (List<String>?) -> Unit): Deadline {
            log += "$name read ${image.label}"
            imagesInFlight++
            mostImages = maxOf(mostImages, imagesInFlight)
            val finish = {
                imagesInFlight--
                done(texts[image.label])
                if (twice) done(texts[image.label])
            }
            if (holdImages) heldImages.addLast(finish) else finish()
            return Deadline {}
        }

        val shownChecks = mutableListOf<String>()
        var shownVerdict = ImageVerdict.UNCERTAIN

        override fun verifyShown(app: PackageName, goal: String, context: StepContext?, done: (ImageVerdict) -> Unit): Deadline {
            shownChecks += "$goal / ${context?.task} / ${context?.purpose}"
            done(shownVerdict)
            return Deadline {}
        }

        override fun verifyImage(app: PackageName, image: Element, goal: String, done: (ImageVerdict) -> Unit): Deadline {
            log += "$name verify ${image.label} $goal"
            done(ImageVerdict.MATCH)
            return Deadline {}
        }

        override fun open(app: PackageName, done: (ActionResult) -> Unit) {
            log += "$name open ${app.name}"
            show(pages.getValue(app))
            done(ActionResult.DONE)
        }

        override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) {
            log += "$name tap ${element.label}"
            val finish = {
                taps[element.label]?.let(::show)
                done(ActionResult.DONE)
            }
            if (element.label == holdTapOn) heldTaps.addLast(finish) else finish()
        }

        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) {
            log += "$name scroll ${direction.wire}"
            val next = scrolled ?: return done(ActionResult.FAILED)
            show(next)
            done(ActionResult.DONE)
        }

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) {
            log += "$name type ${element.label}"
            show(Screen(screen.app, screen.elements.map { if (it.handle == element.handle) it.copy(text = text) else it }))
            done(ActionResult.DONE)
        }

        var shown: ActionResult? = ActionResult.DONE

        override fun show(done: (ActionResult) -> Unit) {
            log += "$name show"
            shown?.let(done)
        }

        fun show(next: Screen) {
            screen = next
            changed?.invoke(ScreenEvent(null))
        }

        fun releaseTree() {
            holdTree = false
            release(heldTree)
        }

        fun releaseImages() {
            holdImages = false
            release(heldImages)
        }

        private fun release(held: ArrayDeque<() -> Unit>) {
            while (true) (held.removeFirstOrNull() ?: break)()
            serial.drain()
        }
    }

    private fun row(handle: Int, text: String) = Element(handle, Role.ITEM, setOf(Flag.TAP), text = text)

    private fun button(handle: Int, text: String) = Element(handle, Role.BTN, setOf(Flag.TAP), text = text)

    private fun list(vararg rows: String) =
        Screen(bank, rows.mapIndexed { index, text -> row(index + 1, text) } + button(9, SUBMIT))

    private fun gallery(app: PackageName, vararg names: String) = Screen(
        app,
        names.mapIndexed { index, name -> Element(40 + index, Role.IMG, setOf(Flag.TAP), description = name) },
    )

    private fun after(ids: List<String>) = ids.joinToString(",", "[", "]") { "\"$it\"" }

    private fun open(id: String, screen: String, app: PackageName) =
        "{\"do\":\"open\",\"id\":\"$id\",\"app\":\"${app.name}\",\"screen\":\"$screen\",\"after\":[]}"

    private fun readRows(id: String, screen: String) = "{\"do\":\"read_rows\",\"id\":\"$id\",\"screen\":\"$screen\",\"after\":[]}"

    private fun readImages(id: String, screen: String) = "{\"do\":\"read_images\",\"id\":\"$id\",\"screen\":\"$screen\",\"after\":[]}"

    private fun match(id: String, rows: String, images: String) =
        "{\"do\":\"match\",\"id\":\"$id\",\"rows\":\"$rows\",\"images\":\"$images\",\"after\":[]}"

    private fun tap(id: String, screen: String, at: String, shown: String, after: List<String> = emptyList()) =
        "{\"do\":\"tap\",\"id\":\"$id\",\"at\":\"$at\",\"goal\":{\"shown\":\"$shown\"},\"class\":\"read\",\"screen\":\"$screen\",\"after\":${after(after)}}"

    private fun plan(vararg steps: String, version: Int = 5): Plan =
        assertIs<PlanCheckResult.Valid>(
            check.check(
                JsonText.read(
                    "{\"v\":$version,\"task\":\"File each receipt\",\"steps\":[" +
                        steps.joinToString(",") { it.dropLast(1) + ",\"purpose\":\"Do the step\"}" } + "]}",
                ),
                functions = listOf(SAVE, DELETE).map { PublishedFunction(it, it.app, it.app, it.function, emptyList(), null, null) },
            ),
        ).plan

    private fun call(id: String, function: FunctionName = SAVE) =
        "{\"do\":\"call\",\"id\":\"$id\",\"app\":\"${function.app}\",\"function\":\"${function.function}\"," +
            "\"args\":[{\"name\":\"text\",\"text\":\"Buy milk\"}],\"class\":\"reversible\",\"after\":[]}"

    private val calls = mutableListOf<FunctionCall>()
    private val answers = ArrayDeque<(FunctionOutcome) -> Unit>()
    private var cancelled = 0
    private val functions = FunctionCaller { call, done ->
        calls += call
        answers.addLast(done)
        AutoCloseable { cancelled++ }
    }

    private fun answer(outcome: FunctionOutcome) {
        answers.removeFirst()(outcome)
        serial.drain()
    }

    private fun start(plan: Plan, userGoal: String? = plan.task, screens: HiddenScreens = HiddenScreens { sides.getValue(it.name) }): PlanRun {
        val listener = RunListener { event ->
            progress = progress.after(event)
            events += when (event) {
                is RunEvent.StepStarted -> "start ${event.index}".also { onStart(event.index) }
                is RunEvent.StepDone -> "done ${event.index}"
                is RunEvent.StepSkipped -> "skip ${event.index}"
                is RunEvent.ScreenAction -> {
                    screenActions += event
                    return@RunListener
                }
                is RunEvent.Matched -> "matched ${event.count.matched}/${event.count.rows}"
                is RunEvent.Called -> return@RunListener
                is RunEvent.Shown -> "shown ${event.index}"
                is RunEvent.Previewed -> "previewed ${event.index}"
                is RunEvent.Ended -> "end ${event.outcome}"
            }
        }
        val runner = PlanRunner(
            screens, timers, records::add, serial, MemoryPendingTransfers(),
            nanoTime = { now * 1_000_000 }, traceLine = lines::add, today = { Day(2026, 11, 29) }, codeSince = { CODE },
            screenDecision = decision, functions = functions, attachments = attachments,
        )
        lastPlan = plan
        return runner.run("run", plan, userGoal, listener).also { serial.drain() }
    }

    private fun decide(choose: (ScreenDecisionRequest, (String?) -> Unit) -> Unit) = ScreenDecision { request, done ->
        choose(request, done)
        DecisionCall {}
    }

    private fun result(id: String) = records.filterIsInstance<JournalRecord.NoAction>().single { it.step.id == id }

    private fun expense(bankSide: Side, photoSide: Side) {
        bankSide.pages[bank] = list("Coffee Nov 24 \$6.75", "Lyft Nov 25 \$18.40", "Hotel Nov 26 \$212.00")
        photoSide.pages[photos] = gallery(photos, "IMG_1.jpg", "IMG_2.jpg", "IMG_3.jpg")
        photoSide.texts["IMG_1.jpg"] = listOf("Blue Bottle", "TOTAL \$6.75", "11/24/2026")
        photoSide.texts["IMG_2.jpg"] = listOf("Sunset")
        photoSide.texts["IMG_3.jpg"] = listOf("Grand Hotel", "Room 200.00", "Total 212.00", "Nov 26, 2026")
    }

    private val reads = arrayOf(
        open("bank", "bank", bank),
        open("gallery", "gallery", photos),
        readRows("rows", "bank"),
        readImages("receipts", "gallery"),
        match("pairs", "rows", "receipts"),
    )

    private val waiting = arrayOf(
        open("bank", "bank", bank),
        open("gallery", "gallery", photos),
        tap("missing", "bank", "Missing", "Done"),
        readImages("receipts", "gallery"),
    )

    private fun show(id: String, screen: String) = "{\"do\":\"show\",\"id\":\"$id\",\"screen\":\"$screen\",\"after\":[]}"

    private val shows = arrayOf(open("bank", "bank", bank), open("gallery", "gallery", photos), show("give", "gallery"))

    private fun twoApps(): Pair<Side, Side> {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        return bankSide to photoSide
    }

    @Test
    fun `show gives the app of its screen to the user after each other step, and the run ends`() {
        val (bankSide, _) = twoApps()
        bankSide.holdTree = true

        start(plan(*shows, version = Language.SHOW_VERSION))

        assertEquals(listOf("start 0", "start 1", "done 1"), events)
        assertFalse("gallery show" in log)

        bankSide.releaseTree()

        assertEquals("gallery show", log.last())
        assertEquals(listOf("done 0", "start 2", "shown 2", "done 2", "end ${RunOutcome.Done}"), events.takeLast(5))
        assertFalse("bank show" in log)
        assertTrue(progress.shown)
        val rows = records.filter { it.step.id == "give" }
        assertEquals(Step.Show, assertIs<JournalRecord.Before>(rows.first()).action)
        assertEquals(StepResult.Done, assertIs<JournalRecord.After>(rows.last()).result)
        assertEquals(2, rows.size)
    }

    @Test
    fun `a show step that the phone refuses ends the run with the cause`() {
        val (_, photoSide) = twoApps()
        photoSide.shown = ActionResult.FAILED

        start(plan(*shows, version = Language.SHOW_VERSION))

        assertEquals("end ${RunOutcome.Failed(2, FailureReason.ACTION_FAILED)}", events.last())
        assertEquals(1, log.count { it == "gallery show" })
    }

    @Test
    fun `a show step with no answer ends the run at its deadline`() {
        val (_, photoSide) = twoApps()
        photoSide.shown = null

        start(plan(*shows, version = Language.SHOW_VERSION))
        assertEquals("start 2", events.last())

        timers.stepExpiries.last { it.first == Verb.SHOW }.second()
        serial.drain()

        assertEquals("end ${RunOutcome.Failed(2, FailureReason.TIMEOUT)}", events.last())
    }

    @Test
    fun `two reads run at the same time on two screens and feed the local match`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        photoSide.holdImages = true
        onStart = { if (it == 2) bankSide.holdTree = true }

        start(plan(*reads))

        assertEquals(listOf("start 0", "start 1"), events.take(2))
        assertEquals(setOf(2, 3), progress.active)
        assertTrue("bank open ${bank.name}" in log && "gallery open ${photos.name}" in log)
        assertEquals("gallery read IMG_1.jpg", log.last())

        now = 300
        photoSide.releaseImages()
        assertEquals(setOf(2), progress.active)
        assertFalse(events.any { it.startsWith("matched") })

        now = 500
        bankSide.releaseTree()
        assertEquals(listOf("done 2", "start 4", "matched 2/3", "done 4", "end ${RunOutcome.Done}"), events.takeLast(5))

        val rows = result("rows")
        val receipts = result("receipts")
        val pairs = result("pairs")
        assertEquals(JournalStep("run", 5, 3, bank, ScreenName("bank"), "rows"), rows.step)
        assertEquals(JournalStep("run", 5, 4, photos, ScreenName("gallery"), "receipts"), receipts.step)
        assertEquals(JournalStep("run", 5, 5, null, null, "pairs"), pairs.step)
        assertEquals(listOf(0L, 500L), listOf(rows.timing.startMs, rows.timing.elapsedMs))
        assertEquals(listOf(0L, 300L), listOf(receipts.timing.startMs, receipts.timing.elapsedMs))
        assertEquals(500L, pairs.timing.startMs)
        assertEquals(5, receipts.timing.imageReads)
        assertFalse(bankSide.watching || photoSide.watching)
    }

    @Test
    fun `the trace gives the wait, the lane and the join of each step and closes each attempt`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        photoSide.holdImages = true

        start(plan(*reads))
        now = 300
        photoSide.releaseImages()

        val starts = lines.filter { " outcome=start " in it }
        val ends = lines.filterNot { " outcome=start " in it }
        fun keys(found: List<String>) = found.map { it.substringBefore(" at_ns=") }.sorted()
        assertEquals(keys(starts), keys(ends))
        assertEquals(
            listOf("screen=bank node=-", "screen=gallery node=-"),
            ends.filter { " op=lane " in it && " outcome=closed " in it }.map { it.substringAfter("duration_us=300000 ") },
        )
        assertEquals(
            "run=run step=5 app=- verb=MATCH op=dependency_wait attempt=1 at_ns=300000000 outcome=ready duration_us=300000 " +
                "screen=- node=pairs released_by=4",
            ends.single { " op=dependency_wait " in it && " node=pairs " in it },
        )
        assertTrue(ends.single { " op=join " in it }.endsWith(" outcome=matched duration_us=0 screen=- node=pairs rows=3 images=2 pairs=2"))
        assertEquals(3, ends.count { " op=image_read " in it && it.endsWith(" node=receipts provider=local") })
        assertEquals(2, ends.count { " op=image_verify " in it && " outcome=MATCH " in it })
        assertEquals(5, ends.count { " op=image_wait " in it && " outcome=ready " in it })
        assertFalse(lines.any { "Coffee" in it || "IMG_1" in it || "6.75" in it })
    }

    @Test
    fun `the trace gives the display of each screen on its steps and on its lane`() {
        val bankSide = Side("bank").also { it.shownOn = 12 }
        val photoSide = Side("gallery").also { it.shownOn = 13 }
        expense(bankSide, photoSide)

        start(plan(*reads))

        fun displays(operation: String, outcome: String) = lines
            .filter { " op=$operation " in it && " outcome=$outcome " in it && " display=" in it }
            .map { it.substringAfter(" screen=").substringBefore(" node=") + it.substringAfterLast(" display=", "") }
            .distinct().sorted()
        assertEquals(listOf("bank12", "gallery13"), displays("step", "start"))
        assertEquals(listOf("bank12", "gallery13"), displays("lane", "closed"))
        assertFalse(lines.any { " verb=MATCH " in it && " display=" in it })
    }

    @Test
    fun `a row stays pending when the picture has no sure total, another year or two days`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        bankSide.pages[bank] = list("Coffee Nov 24 \$5.75", "Lyft Nov 23 \$18.40", "Shoes Nov 30 \$54.20", "Hotel Nov 26 \$212.00")
        photoSide.pages[photos] = gallery(photos, "IMG_1.jpg", "IMG_2.jpg", "IMG_3.jpg", "IMG_4.jpg")
        photoSide.texts["IMG_1.jpg"] = listOf("LYFT", "Nov 23, 2025", "TOTAL \$18.40")
        photoSide.texts["IMG_2.jpg"] = listOf("BLUE BOTTLE", "Nov 24, 2026", "Latte 5.75", "Tax 1.00", "6.75")
        photoSide.texts["IMG_3.jpg"] = listOf("Grand Hotel", "Room 200.00", "Total 212.00", "Nov 26, 2026")
        photoSide.texts["IMG_4.jpg"] = listOf("SHOE STORE", "Nov 26, 2026", "Return by Nov 30", "TOTAL \$54.20")

        start(plan(*reads))

        assertEquals(listOf("matched 1/4", "done 4", "end ${RunOutcome.Done}"), events.takeLast(3))
        assertEquals(MatchCount(4, 1), progress.matches)
        assertEquals(3, progress.matches?.pending)
    }

    @Test
    fun `each matched pair runs the loop steps on the loop screen after the join`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        val rows = bankSide.pages.getValue(bank)
        val detail = Screen(bank, listOf(button(11, ATTACH), button(13, BACK)))
        rows.elements.filter { it.role == Role.ITEM }.forEach { bankSide.taps[requireNotNull(it.label)] = detail }
        bankSide.taps[BACK] = rows

        start(
            plan(
                *reads,
                "{\"do\":\"each_match\",\"id\":\"loop\",\"pairs\":\"pairs\",\"screen\":\"bank\",\"after\":[]}",
                "{\"do\":\"tap_row\",\"id\":\"row\",\"goal\":{\"shown\":\"$ATTACH\"},\"class\":\"read\",\"screen\":\"bank\",\"after\":[]}",
                tap("back", "bank", BACK, SUBMIT),
            ),
        )

        assertEquals(
            listOf("bank tap Coffee Nov 24 \$6.75", "bank tap $BACK", "bank tap Hotel Nov 26 \$212.00", "bank tap $BACK"),
            log.filter { it.startsWith("bank tap") },
        )
        assertEquals(listOf(7, 8, 9, 10), records.filterIsInstance<JournalRecord.After>().map { it.step.number }.takeLast(4))
        assertEquals("end ${RunOutcome.Done}", events.last())
    }

    @Test
    fun `a value read on one screen goes to a field on another screen, and a step with no screen does not wait`() {
        val bankSide = Side("bank")
        val noteSide = Side("notes")
        bankSide.pages[bank] = Screen(bank, listOf(Element(1, Role.TXT, emptySet(), text = "USD 95.17", description = "Amount")))
        noteSide.pages[notes] = Screen(notes, listOf(Element(2, Role.EDIT, setOf(Flag.TAP), hint = "Search")))

        start(
            plan(
                open("bank", "bank", bank),
                open("notes", "notes", notes),
                "{\"do\":\"read_value\",\"id\":\"amount\",\"at\":\"Amount\",\"screen\":\"bank\",\"after\":[]}",
                "{\"do\":\"type_value\",\"id\":\"paste\",\"at\":\"Search\",\"value\":\"amount\",\"screen\":\"notes\",\"after\":[]}",
                "{\"do\":\"wait_code\",\"id\":\"code\",\"after\":[]}",
            ),
        )

        assertEquals(listOf("start 0", "start 1", "start 4", "done 4"), events.take(4))
        assertTrue(events.indexOf("start 3") > maxOf(events.indexOf("done 2"), events.indexOf("done 1")))
        assertEquals("USD 95.17", noteSide.screen.elements.single().text)
        assertEquals("end ${RunOutcome.Done}", events.last())
    }

    @Test
    fun `a call step runs with no screen and is complete when the function returns`() {
        start(plan(call("save"), version = 6), screens = HiddenScreens { error("A call step has no screen.") })

        assertEquals(listOf(FunctionCall(SAVE, mapOf("text" to "Buy milk"))), calls)
        assertEquals(listOf("start 0"), events)
        assertEquals(listOf(Verb.CALL), timers.stepExpiries.map { it.first })
        assertIs<JournalRecord.Before>(records.single())

        answer(FunctionOutcome.Returned("note 7"))

        assertEquals(listOf("start 0", "done 0", "end ${RunOutcome.Done}"), events)
        assertEquals(mapOf(0 to FunctionOutcome.Returned("note 7")), progress.calls)
        val after = assertIs<JournalRecord.After>(records.last())
        assertEquals(StepResult.Done, after.result)
        assertEquals(null, after.step.app)
        assertEquals(1, cancelled)
    }

    @Test
    fun `the text that a function returned goes to a field on a screen`() {
        val noteSide = Side("notes")
        noteSide.pages[notes] = Screen(notes, listOf(Element(2, Role.EDIT, setOf(Flag.TAP), hint = "Search")))

        start(
            plan(
                call("save"),
                open("notes", "notes", notes),
                "{\"do\":\"type_value\",\"id\":\"paste\",\"at\":\"Search\",\"value\":\"save\",\"screen\":\"notes\",\"after\":[]}",
                version = 6,
            ),
        )
        assertEquals(listOf("start 0", "start 1", "done 1"), events)

        answer(FunctionOutcome.Returned("note 7"))

        assertEquals("note 7", noteSide.screen.elements.single().text)
        assertEquals("end ${RunOutcome.Done}", events.last())
    }

    @Test
    fun `a function that fails or is not available fails the step, and the run ends`() {
        start(plan(call("save"), version = 6))
        answer(FunctionOutcome.Failed(1003, "The function is not found."))

        assertEquals("end ${RunOutcome.Failed(0, FailureReason.ACTION_FAILED)}", events.last())
        assertEquals(mapOf(0 to FunctionOutcome.Failed(1003, "The function is not found.")), progress.calls)
        assertEquals(StepResult.Failed(FailureReason.ACTION_FAILED), assertIs<JournalRecord.After>(records.last()).result)
    }

    @Test
    fun `a function that has no answer at the deadline fails with a timeout, and a late answer is recorded`() {
        start(plan(call("save"), version = 6))

        timers.stepExpiries.single().second()
        serial.drain()

        assertEquals("end ${RunOutcome.Failed(0, FailureReason.TIMEOUT)}", events.last())
        assertEquals(1, cancelled)

        answer(FunctionOutcome.Returned(null))

        assertIs<JournalRecord.LateAction>(records.last())
        assertEquals(1, events.count { it.startsWith("end ") })
        assertEquals(emptyMap(), progress.calls)
    }

    @Test
    fun `stop cancels the call, and an irreversible call does not start`() {
        val run = start(plan(call("save"), version = 6))
        run.stop()
        serial.drain()

        assertEquals(1, cancelled)
        assertEquals("end ${RunOutcome.Stopped}", events.last())

        events.clear()
        calls.clear()
        start(plan(call("remove", DELETE), version = 6))

        assertEquals(emptyList(), calls)
        assertEquals("end ${RunOutcome.Failed(0, FailureReason.NEEDS_CONFIRMATION)}", events.last())
    }

    @Test
    fun `a call that was dispatched in an earlier run of the same id does not run again`() {
        val journal = object : Journal {
            override fun write(record: JournalRecord) {
                records += record
            }

            override fun dispatched(runId: String) = setOf(1)
        }
        val listener = RunListener { event -> if (event is RunEvent.Ended) events += "end ${event.outcome}" }
        PlanRunner(HiddenScreens { error("no screen") }, timers, journal, serial, MemoryPendingTransfers(), functions = functions)
            .run("run", plan(call("save"), version = 6), listener)
        serial.drain()

        assertEquals(emptyList(), calls)
        assertEquals(listOf("end ${RunOutcome.Failed(0, FailureReason.EFFECT_UNKNOWN)}"), events)
    }

    @Test
    fun `a goal with evidence waits for the control and takes no picture evidence`() {
        val bankSide = Side("bank")
        val lyft = "Lyft Nov 25 \$18.40"
        val logo = Element(5, Role.IMG, emptySet(), description = "Logo")
        val message = Element(6, Role.TXT, emptySet(), text = "Attach receipt")
        bankSide.pages[bank] = Screen(bank, listOf(row(1, lyft), logo))
        bankSide.taps[lyft] = Screen(bank, listOf(row(1, lyft), logo, message))
        val proven = "{\"shown\":\"Attach receipt\",\"as\":\"btn\",\"in\":\"$lyft\"}"
        start(plan(open("bank", "bank", bank), tap("detail", "bank", lyft, "Attach receipt").replace("{\"shown\":\"Attach receipt\"}", proven)))

        assertEquals(listOf("bank open ${bank.name}", "bank tap $lyft"), log)
        assertEquals(setOf(1), progress.active)
        assertEquals(emptyList(), bankSide.shownChecks)

        bankSide.show(Screen(bank, listOf(row(1, lyft), logo, button(7, "Attach receipt"))))
        serial.drain()

        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(emptyList(), bankSide.shownChecks)
    }

    @Test
    fun `a goal with no evidence asks for picture evidence with the task and the purpose of the step`() {
        val bankSide = Side("bank")
        bankSide.pages[bank] = Screen(bank, listOf(row(1, "Lyft"), Element(5, Role.IMG, emptySet(), description = "Logo")))
        start(plan(open("bank", "bank", bank), tap("detail", "bank", "Lyft", "Attach receipt")))

        assertEquals(listOf("Attach receipt / File each receipt / Do the step"), bankSide.shownChecks.take(1))
    }

    @Test
    fun `a failure on one screen stops the step on the other screen and starts no more steps`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        photoSide.holdImages = true
        start(plan(*waiting, readRows("rows", "bank")))
        assertEquals(setOf(2, 3), progress.active)

        timers.stepExpiries.last { it.first == Verb.TAP }.second()
        serial.drain()
        photoSide.releaseImages()

        assertEquals("end ${RunOutcome.Failed(2, FailureReason.NOT_FOUND)}", events.last())
        assertEquals(StepResult.Failed(FailureReason.NOT_FOUND), result("missing").result)
        assertEquals(StepResult.Stopped, result("receipts").result)
        assertFalse("start 4" in events)
        assertFalse(bankSide.watching || photoSide.watching)
    }

    @Test
    fun `stop closes each running step one time`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        photoSide.holdImages = true
        val run = start(plan(*waiting))

        run.stop()
        run.stop()
        serial.drain()

        assertEquals(listOf(StepResult.Stopped, StepResult.Stopped), listOf(result("missing").result, result("receipts").result))
        assertEquals(1, events.count { it == "end ${RunOutcome.Stopped}" })
        assertEquals(emptySet(), progress.active)
    }

    @Test
    fun `a pause releases the screens and does not end the run`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        photoSide.holdImages = true
        val run = start(plan(*waiting))
        var paused = false

        run.pause { paused = it }
        serial.drain()

        assertTrue(paused)
        assertFalse(events.any { it.startsWith("end") })
        assertFalse(bankSide.watching || photoSide.watching)
    }

    @Test
    fun `two screens of a plan on one display fail before a step starts`() {
        val shared = Side("shared")

        start(plan(*reads)) { shared }

        assertEquals(listOf("end ${RunOutcome.Failed(0, FailureReason.RUNNER_FAILED)}"), events)
        assertEquals(emptyList(), log)
        assertFalse(shared.watching)
    }

    @Test
    fun `three screens read pictures with two image calls at most, and the third call waits in order`() {
        val apps = listOf("one" to bank, "two" to photos, "three" to notes)
        val all = apps.map { (name, app) ->
            Side(name).also {
                it.pages[app] = gallery(app, "IMG_$name.jpg")
                it.texts["IMG_$name.jpg"] = listOf("TOTAL \$6.75", "Nov 24, 2026")
                it.holdImages = true
            }
        }

        start(plan(*apps.map { (name, app) -> open(name, name, app) }.toTypedArray(), *apps.map { (name, _) -> readImages("read_$name", name) }.toTypedArray()))

        assertEquals(setOf(3, 4, 5), progress.active)
        assertEquals(listOf("one read IMG_one.jpg", "two read IMG_two.jpg"), log.filter { " read " in it })
        now = 200
        all[0].releaseImages()
        assertEquals("three read IMG_three.jpg", log.last { " read " in it })
        all[1].releaseImages()
        all[2].releaseImages()

        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(2, mostImages)
        val waited = lines.filter { " op=image_wait " in it && " outcome=ready " in it && " node=read_three" in it }
        assertEquals("duration_us=200000", waited.first().substringAfter("outcome=ready ").substringBefore(" "))
    }

    @Test
    fun `executor accepts visible rows when a read navigation control is missing`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        lateinit var request: ScreenDecisionRequest
        decision = decide { input, done ->
            request = input
            done(ReadNavigation.READ)
        }
        start(plan(*waiting, readRows("rows", "bank")))
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(StepResult.Skipped, result("missing").result)
        assertEquals(StepResult.Done, result("rows").result)
        assertEquals(StepResult.Done, result("receipts").result)
        assertEquals(listOf(ReadNavigation.READ), request.actions)
        assertEquals("File each receipt", request.task)
        assertEquals("bank", request.screen)
        assertEquals("fixture jpeg", request.screenshotJpeg)
        assertFalse(log.any { " tap " in it })
    }

    @Test
    fun `return from detail through the offered back button then read rows`() {
        val side = Side("bank")
        side.pages[bank] = Screen(bank, listOf(button(1, "BACK"), button(2, SUBMIT)))
        side.taps["BACK"] = list("Coffee Nov 24 $6.75")
        var calls = 0
        decision = decide { input, done ->
            calls++
            assertEquals(listOf(ReadNavigation.BACK), input.actions)
            done(ReadNavigation.BACK)
        }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(1, calls)
        assertEquals(listOf("bank tap BACK"), log.filter { " tap " in it })
        assertTrue(records.any { it is JournalRecord.After && it.step.id == "rows" && it.result == StepResult.Done })
    }

    @Test
    fun `a delayed decision cannot tap a replaced detail even without a change event`() {
        val side = Side("bank")
        side.pages[bank] = Screen(bank, listOf(button(1, BACK)))
        lateinit var release: (String?) -> Unit
        decision = decide { _, done -> release = done }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        side.screen = list("Coffee Nov 24 $6.75")
        release(ReadNavigation.BACK)
        serial.drain()
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertFalse(log.any { " tap " in it })
    }

    @Test
    fun `an executor cannot select a write control on the detail screen`() {
        Side("bank").pages[bank] = Screen(bank, listOf(button(1, BACK), button(2, SUBMIT)))
        decision = decide { _, done -> done(SUBMIT) }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        assertEquals("end ${RunOutcome.Failed(1, FailureReason.NOT_FOUND)}", events.last())
        assertFalse(log.any { " tap " in it })
    }

    @Test
    fun `a denied capture withholds the decision request including accessibility text`() {
        val side = Side("bank")
        side.jpeg = null
        side.pages[bank] = Screen(bank, listOf(button(1, BACK)))
        decision = decide { _, _ -> error("private screen left the device") }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        assertEquals("end ${RunOutcome.Failed(1, FailureReason.READ_FAILED)}", events.last())
        assertFalse(log.any { " tap " in it })
    }

    @Test
    fun `cancelled screen decision ignores late answers`() {
        Side("bank").pages[bank] = Screen(bank, listOf(button(1, BACK)))
        lateinit var release: (String?) -> Unit
        decision = decide { _, done -> release = done }
        val run = start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        run.stop()
        serial.drain()
        release(ReadNavigation.BACK)
        serial.drain()
        assertEquals("end ${RunOutcome.Stopped}", events.last())
        assertFalse(log.any { " tap " in it })
    }

    @Test
    fun `executor can scroll one container to expose an image read`() {
        val side = Side("gallery")
        side.pages[photos] = Screen(photos, listOf(Element(1, Role.ITEM, setOf(Flag.SCROLL))))
        side.scrolled = gallery(photos, "IMG_1.jpg")
        side.texts["IMG_1.jpg"] = listOf("Coffee", "TOTAL $6.75", "11/24/2026")
        decision = decide { request, done ->
            assertEquals(listOf(ReadNavigation.FORWARD, ReadNavigation.BACKWARD), request.actions)
            done(ReadNavigation.FORWARD)
        }
        start(plan(open("gallery", "gallery", photos), readImages("images", "gallery")))
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(listOf(RunEvent.ScreenAction(1, null), RunEvent.ScreenAction(1, ReadNavigation.FORWARD)), screenActions)
        assertEquals(listOf("gallery scroll forward"), log.filter { " scroll " in it })
        assertTrue(records.any { it is JournalRecord.Before && it.step.id == "images" && it.navigation == ScrollDirection.FORWARD })
    }

    @Test
    fun `two detail screens can lead to the rows while another lane finishes once`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        val rows = bankSide.pages.getValue(bank)
        bankSide.pages[bank] = Screen(bank, listOf(button(1, "Navigate up")))
        bankSide.taps["Navigate up"] = Screen(bank, listOf(button(2, BACK)))
        bankSide.taps[BACK] = rows
        decision = decide { input, done ->
            assertEquals("bank", input.screen)
            done(ReadNavigation.BACK)
        }
        start(plan(*reads))
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(listOf("bank tap Navigate up", "bank tap Back"), log.filter { " tap " in it })
        assertEquals(1, events.count { it == "done 3" })
        assertEquals(2, records.count { it is JournalRecord.Before && it.step.id == "rows" })
        assertEquals(1, records.count { it is JournalRecord.After && it.step.id == "rows" })
        assertEquals(1, timers.recoveryExpiries.size)
    }

    @Test
    fun `a navigation action that leaves the same screen is never repeated`() {
        val side = Side("bank")
        side.pages[bank] = Screen(bank, listOf(button(1, BACK)))
        side.taps[BACK] = Screen(bank, listOf(button(20, BACK)))
        var decisions = 0
        decision = decide { _, done ->
            decisions++
            done(ReadNavigation.BACK)
        }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        assertEquals("end ${RunOutcome.Failed(1, FailureReason.NOT_FOUND)}", events.last())
        assertEquals(listOf("bank tap Back"), log.filter { " tap " in it })
        assertEquals(1, decisions)
    }

    @Test
    fun `a cycle never dispatches a second navigation on a visited screen`() {
        val side = Side("bank")
        val first = Screen(bank, listOf(button(1, BACK)))
        side.pages[bank] = first
        side.taps[BACK] = Screen(bank, listOf(button(2, "Navigate up")))
        side.taps["Navigate up"] = first
        decision = decide { _, done -> done(ReadNavigation.BACK) }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        assertEquals("end ${RunOutcome.Failed(1, FailureReason.NOT_FOUND)}", events.last())
        assertEquals(listOf("bank tap Back", "bank tap Navigate up"), log.filter { " tap " in it })
    }

    @Test
    fun `ordinary steps keep their deadline and an executor has one fixed recovery window`() {
        val side = Side("bank")
        side.pages[bank] = Screen(bank, listOf(button(1, BACK)))
        lateinit var deferred: (String?) -> Unit
        decision = decide { _, done -> deferred = done }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        timers.stepExpiries.single { it.first == Verb.READ_ROWS }.second()
        serial.drain()
        assertEquals(setOf(1), progress.active)
        timers.recoveryExpiries.single()()
        serial.drain()
        deferred(ReadNavigation.BACK)
        serial.drain()
        assertTrue(events.last().startsWith("end Failed"))
        assertFalse(log.any { " tap " in it })
    }

    @Test
    fun `distinct screens still stop at the decision budget`() {
        val side = Side("bank")
        fun detail(page: Int) = Screen(bank, listOf(button(1, BACK), Element(2, Role.TXT, emptySet(), text = "page $page")))
        side.pages[bank] = detail(0)
        var page = 0
        decision = decide { _, done ->
            side.taps[BACK] = detail(++page)
            done(ReadNavigation.BACK)
        }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        assertEquals("end ${RunOutcome.Failed(1, FailureReason.NOT_FOUND)}", events.last())
        assertEquals(ReadNavigation.MAX_DECISIONS, log.count { " tap " in it })
        assertEquals(1, timers.recoveryExpiries.size)
    }

    @Test
    fun `executor receives the user goal with its prohibition even when the plan summary omits it`() {
        val approvedGoal = "Find all receipts. Keep the report unsubmitted."
        val bankSide = Side("bank")
        bankSide.pages[bank] = Screen(bank, listOf(button(1, BACK)))
        bankSide.taps[BACK] = list("Coffee Nov 24 $6.75")
        var observed: ScreenDecisionRequest? = null
        decision = decide { request, done ->
            observed = request
            done(ReadNavigation.BACK)
        }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")), userGoal = approvedGoal)
        assertEquals(approvedGoal, observed?.task)
        assertEquals("Do the step", observed?.purpose)
        assertEquals("end ${RunOutcome.Done}", events.last())
    }

    @Test
    fun `stopping the run cancels a decision that waits for its provider`() {
        Side("bank").pages[bank] = Screen(bank, listOf(button(1, BACK)))
        var cancelled = 0
        lateinit var release: (String?) -> Unit
        decision = ScreenDecision { _, done ->
            release = done
            DecisionCall { cancelled++ }
        }
        val run = start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        assertEquals(0, cancelled)
        run.stop()
        serial.drain()
        assertEquals(1, cancelled)
        release(ReadNavigation.BACK)
        serial.drain()
        assertEquals("end ${RunOutcome.Stopped}", events.last())
        assertFalse(log.any { " tap " in it })
    }

    @Test
    fun `a decision that answers inside choose is used once and never cancelled`() {
        val side = Side("bank")
        side.pages[bank] = Screen(bank, listOf(button(1, BACK)))
        side.taps[BACK] = list("Coffee Nov 24 $6.75")
        var cancelled = 0
        decision = ScreenDecision { _, done ->
            done(ReadNavigation.BACK)
            done(ReadNavigation.BACK)
            DecisionCall { cancelled++ }
        }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")))
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(listOf("bank tap $BACK"), log.filter { " tap " in it })
        assertEquals(0, cancelled)
    }

    @Test
    fun `two full turns reach the executor with the goal and the latest correction`() {
        val side = Side("bank")
        side.pages[bank] = Screen(bank, listOf(button(1, BACK)))
        side.taps[BACK] = list("Coffee Nov 24 $6.75")
        val goal = "Find each receipt. " + "g".repeat(3_981)
        val correction = "Do not submit. " + "c".repeat(3_985)
        var observed: String? = null
        decision = decide { request, done ->
            observed = request.task
            done(ReadNavigation.BACK)
        }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")), userGoal = ExecutorGoal.of(goal, correction))
        assertEquals(4_000, goal.length)
        assertEquals(4_000, correction.length)
        assertEquals("$goal\n$correction", observed)
        assertEquals("end ${RunOutcome.Done}", events.last())
    }

    @Test
    fun `a goal above the provider limit is never truncated or sent`() {
        val side = Side("bank")
        side.pages[bank] = Screen(bank, listOf(button(1, BACK)))
        val goal = "x".repeat(ExecutorGoal.MAX_CHARS) + " Do not submit."
        decision = decide { _, _ -> error("oversize task left the device") }
        start(plan(open("bank", "bank", bank), readRows("rows", "bank")), userGoal = goal)
        assertEquals("end ${RunOutcome.Failed(1, FailureReason.REFUSED)}", events.last())
        assertTrue(timers.recoveryExpiries.isEmpty())
        assertFalse(log.any { " tap " in it })
    }

    private fun pickerRun(
        image: String = "IMG_1.jpg",
        openingClass: String = "read",
        attachmentGoal: String = """{"shown":"Receipt attached"}""",
    ): PlanRun {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        bankSide.pages[bank] = list("Coffee Nov 24 $6.75")
        bankSide.shownVerdict = ImageVerdict.MISMATCH
        photoSide.pages[photos] = gallery(photos, "IMG_1.jpg")
        photoSide.texts["IMG_1.jpg"] = listOf("Coffee", "TOTAL $6.75", "11/24/2026")
        bankSide.taps["Coffee Nov 24 $6.75"] = Screen(bank, listOf(button(5, ATTACH)))
        bankSide.taps[ATTACH] = gallery(bank, image)
        bankSide.taps["IMG_1.jpg"] = Screen(bank, listOf(Element(8, Role.TXT, emptySet(), text = "Receipt attached")))
        return start(plan(
            *reads,
            """{"do":"each_match","id":"loop","pairs":"pairs","screen":"bank","after":[]}""",
            """{"do":"tap_row","id":"row","goal":{"shown":"$ATTACH"},"class":"read","screen":"bank","after":[]}""",
            """{"do":"tap","id":"picker","at":"$ATTACH","goal":{"shown":"Missing picker title"},"class":"$openingClass","screen":"bank","after":[]}""",
            """{"do":"tap_image","id":"attach","goal":$attachmentGoal,"class":"reversible","screen":"bank","after":[]}""",
        ))
    }

    @Test
    fun `missing picker title can continue on a newly visible exact matched image`() {
        var calls = 0
        decision = decide { request, done ->
            calls++
            assertEquals(listOf(ReadNavigation.CONTINUE), request.actions)
            assertTrue(request.observation.contains("IMG_1.jpg"))
            done(ReadNavigation.CONTINUE)
        }
        pickerRun()
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(1, calls)
        assertEquals(listOf("bank tap Coffee Nov 24 $6.75", "bank tap $ATTACH", "bank tap IMG_1.jpg"),
            log.filter { " tap " in it })
        assertTrue(records.any { it is JournalRecord.After && it.step.id == "attach" && it.result == StepResult.Done })
    }

    @Test
    fun `a different visible picture cannot confirm the picker transition`() {
        decision = decide { _, _ -> error("wrong picture offered as evidence") }
        pickerRun(image = "IMG_2.jpg")
        assertEquals(setOf(7), progress.active)
        timers.stepExpiries.last { it.first == Verb.TAP }.second()
        serial.drain()
        assertFalse(log.any { it.contains("tap IMG") })
        assertEquals("end ${RunOutcome.Failed(7, FailureReason.TIMEOUT)}", events.last())
    }

    @Test
    fun `a visible receipt image cannot confirm a write step`() {
        decision = decide { _, _ -> error("write postcondition bypassed") }
        pickerRun(openingClass = "reversible")
        assertEquals(setOf(7), progress.active)
        assertFalse(log.any { it.contains("tap IMG") })
    }

    @Test
    fun `a picker cannot advance when its missing title would also skip attachment`() {
        decision = decide { _, _ -> error("vacuous attachment goal allowed") }
        pickerRun(attachmentGoal = """{"gone":"Missing picker title"}""")
        assertEquals(setOf(7), progress.active)
        assertFalse(log.any { it.contains("tap IMG") })
        assertFalse(records.any { it.step.id == "attach" })
    }

    /** The live planner supplied a missing picker title, the inverse goal for the attachment,
     * and no return to the list between iterations. */
    private val returnToList = "{\"do\":\"tap\",\"id\":\"list\",\"at\":\"$BACK\",\"goal\":{\"shown\":\"$SUBMIT\",\"as\":\"btn\"," +
        "\"in\":\"Lyft Nov 25 \$18.40\"},\"class\":\"read\",\"screen\":\"bank\",\"after\":[]}"

    private val detailStep = """{"do":"tap_row","id":"detail","goal":{"shown":"Attach receipt"},"class":"read","screen":"bank","after":[]}"""
    private val pickerStep = tap("picker", "bank", ATTACH, "Choose image")
    private val attachStep = """{"do":"tap_image","id":"attach","goal":{"gone":"Choose image"},"class":"reversible","screen":"bank","after":[]}"""
    private fun expenseStep(stepClass: String, goal: String = "{\"shown\":\"Expensed\"}") =
        """{"do":"tap","id":"expense","at":"Mark expensed","goal":$goal,"class":"$stepClass","screen":"bank","after":[]}"""

    private fun receiptLoop(
        firstResult: String = "Receipt IMG_1.jpg",
        firstDate: String = "Nov 24 $6.75",
        expenseClass: String = "reversible",
        returnStep: Boolean = false,
        loopSteps: List<String>? = null,
        prepare: (bankSide: Side, photoSide: Side) -> Unit = { _, _ -> },
    ): PlanRun {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        val rows = bankSide.pages.getValue(bank)
        val picker = gallery(bank, "IMG_1.jpg", "IMG_3.jpg")
        fun field(handle: Int, text: String) = Element(handle, Role.TXT, emptySet(), text = text)
        fun detail(date: String) = Screen(bank, listOf(field(1, date), field(2, "No receipt"), button(3, ATTACH)))
        fun attached(date: String, value: String) =
            Screen(bank, listOf(field(1, date), field(2, value), button(4, "Mark expensed"), button(5, BACK)))
        bankSide.taps["Coffee Nov 24 $6.75"] = detail("Nov 24 $6.75")
        bankSide.taps["Hotel Nov 26 $212.00"] = detail("Nov 26 $212.00")
        bankSide.taps[ATTACH] = picker
        bankSide.taps["IMG_1.jpg"] = attached(firstDate, firstResult)
        bankSide.taps["IMG_3.jpg"] = attached("Nov 26 $212.00", "Receipt IMG_3.jpg")
        bankSide.taps["Mark expensed"] = Screen(bank, listOf(field(4, "Expensed"), button(5, BACK)))
        bankSide.taps[BACK] = rows
        bankSide.shownVerdict = ImageVerdict.MISMATCH
        decision = decide { request, done -> done(request.actions.single()) }
        prepare(bankSide, photoSide)
        return start(plan(
            reads[0], reads[1], tap("trip", "bank", "Trip", "Trip details"), *reads.drop(2).toTypedArray(),
            """{"do":"each_match","id":"loop","pairs":"pairs","screen":"bank","after":[]}""",
            *(loopSteps ?: listOfNotNull(detailStep, pickerStep, attachStep, expenseStep(expenseClass),
                returnToList.takeIf { returnStep })).toTypedArray(),
        ))
    }

    @Test
    fun `live graph with a missing picker title and no return step executes each matched image once`() {
        receiptLoop()
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75", ATTACH, "IMG_1.jpg", "Mark expensed", BACK,
            "Hotel Nov 26 $212.00", ATTACH, "IMG_3.jpg", "Mark expensed"),
            log.filter { " tap " in it }.map { it.substringAfter(" tap ") })
        assertEquals(2, records.count { it is JournalRecord.After && it.step.id == "attach" && it.result == StepResult.Done })
    }

    @Test
    fun `a different filename that contains the selected filename cannot confirm the attachment`() {
        receiptLoop(firstResult = "Receipt IMG_1.jpg.thumb")
        timers.stepExpiries.last { it.first == Verb.TAP }.second()
        serial.drain()
        assertEquals("end ${RunOutcome.Failed(9, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(1, log.count { it == "bank tap IMG_1.jpg" })
        assertFalse(log.contains("bank tap Mark expensed"))
    }

    @Test
    fun `the correct filename on a different transaction never confirms attachment`() {
        receiptLoop(firstDate = "Nov 26 $212.00")
        timers.stepExpiries.last { it.first == Verb.TAP }.second()
        serial.drain()
        assertEquals("end ${RunOutcome.Failed(9, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertFalse(log.contains("bank tap Mark expensed"))
    }

    @Test
    fun `an error message containing the correct filename is not an attachment field`() {
        receiptLoop(firstResult = "Could not attach IMG_1.jpg")
        timers.stepExpiries.last { it.first == Verb.TAP }.second()
        serial.drain()
        assertEquals("end ${RunOutcome.Failed(9, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertFalse(log.contains("bank tap Mark expensed"))
    }

    private val dispatchedJournal = object : Journal {
        override fun write(record: JournalRecord) {
            records += record
        }

        override fun dispatched(runId: String) =
            records.filterIsInstance<JournalRecord.Before>().filter { it.step.runId == runId }.mapTo(mutableSetOf()) { it.step.number }
    }

    private fun restartAfterProcessDeath(): Int {
        serial = Queue()
        sides.values.forEach { it.screen = Screen(null, emptyList()) }
        val before = log.size
        val listener = RunListener { event ->
            events += when (event) {
                is RunEvent.StepStarted -> "start ${event.index}"
                is RunEvent.StepDone -> "done ${event.index}"
                is RunEvent.StepSkipped -> "skip ${event.index}"
                is RunEvent.ScreenAction -> {
                    screenActions += event
                    return@RunListener
                }
                is RunEvent.Matched -> "matched ${event.count.matched}/${event.count.rows}"
                is RunEvent.Called -> return@RunListener
                is RunEvent.Shown -> "shown ${event.index}"
                is RunEvent.Previewed -> "previewed ${event.index}"
                is RunEvent.Ended -> "end ${event.outcome}"
            }
        }
        PlanRunner(
            HiddenScreens { sides.getValue(it.name) }, timers, dispatchedJournal, serial, MemoryPendingTransfers(),
            nanoTime = { now * 1_000_000 }, today = { Day(2026, 11, 29) }, codeSince = { CODE },
            screenDecision = decision, functions = functions, attachments = attachments,
        ).run("run", lastPlan, lastPlan.task, listener)
        serial.drain()
        return before
    }

    private fun text(handle: Int, value: String) = Element(handle, Role.TXT, emptySet(), text = value)

    private fun interruptedAttach(
        holdOn: String = "IMG_1.jpg",
        expenseClass: String = "reversible",
        returnStep: Boolean = false,
        loopSteps: List<String>? = null,
        prepare: (Side) -> Unit = {},
    ): Side {
        lateinit var bankSide: Side
        receiptLoop(expenseClass = expenseClass, returnStep = returnStep, loopSteps = loopSteps) { bank, _ ->
            bankSide = bank
            bank.holdTapOn = holdOn
            prepare(bank)
        }
        assertEquals("bank tap $holdOn", log.last())
        assertEquals(listOf("receipt"), attachments.records.values.map { it.field }.distinct())
        bankSide.holdTapOn = null
        return bankSide
    }

    private fun tapsSince(start: Int) = log.drop(start).filter { " tap " in it }.map { it.substringAfter(" tap ") }

    private fun attachedCoffee(bankSide: Side, file: String = "IMG_1.jpg") {
        bankSide.taps["Coffee Nov 24 $6.75"] = Screen(bank, listOf(text(1, "Nov 24 $6.75"), text(2, "Receipt $file"),
            button(4, "Mark expensed"), button(5, BACK)))
    }

    @Test
    fun `after a restart an attachment that landed is confirmed on the screen and not sent again`() {
        attachedCoffee(interruptedAttach())
        val start = restartAfterProcessDeath()
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75", "Mark expensed", BACK, "Hotel Nov 26 $212.00", ATTACH, "IMG_3.jpg", "Mark expensed"),
            tapsSince(start))
        assertEquals(1, log.count { it == "bank tap IMG_1.jpg" })
        assertEquals(listOf("picker", "attach"),
            records.filter { it is JournalRecord.NoAction && it.result == StepResult.Reconciled }.map { it.step.id })
    }

    @Test
    fun `after a restart a row label that now names the receipt still finds the earlier attachment`() {
        val bankSide = interruptedAttach()
        val renamed = "Coffee Nov 24 $6.75 receipt"
        bankSide.pages[bank] = list(renamed, "Lyft Nov 25 \$18.40", "Hotel Nov 26 \$212.00")
        bankSide.taps[BACK] = bankSide.pages.getValue(bank)
        attachedCoffee(bankSide)
        bankSide.taps[renamed] = checkNotNull(bankSide.taps.remove("Coffee Nov 24 $6.75"))
        val start = restartAfterProcessDeath()
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(listOf(renamed, "Mark expensed", BACK, "Hotel Nov 26 $212.00", ATTACH, "IMG_3.jpg", "Mark expensed"), tapsSince(start))
        assertEquals(1, log.count { it == "bank tap IMG_1.jpg" })
    }

    @Test
    fun `after a restart a definite empty receipt field allows one new attach`() {
        interruptedAttach()
        val start = restartAfterProcessDeath()
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(receiptTaps, tapsSince(start))
        assertFalse(records.any { it is JournalRecord.NoAction && it.result == StepResult.Reconciled })
    }

    @Test
    fun `after a restart an unclear receipt field stops the run before any write`() {
        attachedCoffee(interruptedAttach(), file = "IMG_2.jpg")
        val start = restartAfterProcessDeath()
        assertEquals("end ${RunOutcome.Failed(7, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75"), tapsSince(start))
    }

    @Test
    fun `after a restart a confirmed attachment that the screen no longer shows stops the run`() {
        interruptedAttach(holdOn = "Mark expensed")
        val start = restartAfterProcessDeath()
        assertEquals("end ${RunOutcome.Failed(7, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75"), tapsSince(start))
    }

    @Test
    fun `after a restart a write that was sent and is not visible is not sent again`() {
        attachedCoffee(interruptedAttach(holdOn = "Mark expensed"))
        val start = restartAfterProcessDeath()
        assertEquals("end ${RunOutcome.Failed(10, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75"), tapsSince(start))
        assertEquals(1, log.count { it == "bank tap Mark expensed" })
    }

    @Test
    fun `after a restart a write that the plan calls a read is not sent again`() {
        attachedCoffee(interruptedAttach(holdOn = "Mark expensed", expenseClass = "read"))
        val start = restartAfterProcessDeath()
        assertEquals("end ${RunOutcome.Failed(10, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75"), tapsSince(start))
        assertEquals(1, log.count { it == "bank tap Mark expensed" })
    }

    @Test
    fun `after a restart a last write that the plan calls a read and that returns to the list is not sent again`() {
        val listGoal = "{\"shown\":\"$SUBMIT\",\"as\":\"btn\",\"in\":\"Lyft Nov 25 \$18.40\"}"
        attachedCoffee(interruptedAttach(holdOn = "Mark expensed",
            loopSteps = listOf(detailStep, pickerStep, attachStep, expenseStep("read", listGoal))) { bank ->
            bank.taps["Mark expensed"] = bank.pages.getValue(this.bank)
        })
        val start = restartAfterProcessDeath()
        assertEquals(1, log.count { it == "bank tap Mark expensed" })
        assertEquals("end ${RunOutcome.Failed(10, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75"), tapsSince(start))
    }

    @Test
    fun `after a restart an empty receipt field does not allow a write before the picker again`() {
        val bankSide = interruptedAttach(loopSteps = listOf(detailStep, expenseStep("reversible"), pickerStep, attachStep)) { bank ->
            bank.taps["Coffee Nov 24 $6.75"] = Screen(this.bank, listOf(text(1, "Nov 24 $6.75"), text(2, "No receipt"),
                button(3, "Mark expensed"), button(4, ATTACH)))
            bank.taps["Mark expensed"] = Screen(this.bank, listOf(text(1, "Nov 24 $6.75"), text(2, "No receipt"),
                text(3, "Expensed"), button(4, ATTACH)))
        }
        bankSide.taps["Coffee Nov 24 $6.75"] = Screen(bank, listOf(text(1, "Nov 24 $6.75"), text(2, "No receipt"),
            button(3, "Mark expensed"), button(4, ATTACH)))
        val start = restartAfterProcessDeath()
        assertEquals(1, log.count { it == "bank tap Mark expensed" })
        assertEquals("end ${RunOutcome.Failed(8, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75"), tapsSince(start))
    }

    @Test
    fun `after a restart a changed pair order stops before any tap in the loop`() {
        val bankSide = interruptedAttach(holdOn = "Mark expensed")
        bankSide.pages[bank] = list("Hotel Nov 26 \$212.00", "Lyft Nov 25 \$18.40", "Coffee Nov 24 \$6.75")
        bankSide.taps[BACK] = bankSide.pages.getValue(bank)
        attachedCoffee(bankSide)
        val start = restartAfterProcessDeath()
        assertEquals(emptyList<String>(), tapsSince(start))
        assertEquals("end ${RunOutcome.Failed(6, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(1, log.count { it == "bank tap Mark expensed" })
    }

    @Test
    fun `after a restart a different merchant with the same day and amount stops before any tap in the loop`() {
        val bankSide = interruptedAttach(holdOn = "Mark expensed")
        bankSide.pages[bank] = list("Bagel Nov 24 \$6.75", "Lyft Nov 25 \$18.40", "Hotel Nov 26 \$212.00")
        bankSide.taps[BACK] = bankSide.pages.getValue(bank)
        bankSide.taps["Bagel Nov 24 $6.75"] = Screen(bank, listOf(text(1, "Nov 24 $6.75"), text(2, "No receipt"), button(3, ATTACH)))
        val start = restartAfterProcessDeath()
        assertEquals(emptyList<String>(), tapsSince(start))
        assertEquals("end ${RunOutcome.Failed(6, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(1, log.count { it == "bank tap IMG_1.jpg" })
    }

    @Test
    fun `after a restart a dropped earlier pair stops before any tap in the loop`() {
        val bankSide = interruptedAttach(holdOn = "IMG_3.jpg", returnStep = true)
        bankSide.pages[bank] = list("Lyft Nov 25 \$18.40", "Hotel Nov 26 \$212.00")
        bankSide.taps[BACK] = bankSide.pages.getValue(bank)
        val start = restartAfterProcessDeath()
        assertEquals(emptyList<String>(), tapsSince(start))
        assertEquals("end ${RunOutcome.Failed(6, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(1, log.count { it == "bank tap IMG_3.jpg" })
    }

    @Test
    fun `after a restart in a later turn the earlier turn is confirmed on the screen and only its return tap runs again`() {
        val bankSide = interruptedAttach(holdOn = "IMG_3.jpg", returnStep = true)
        bankSide.taps["Coffee Nov 24 $6.75"] = Screen(bank, listOf(text(1, "Nov 24 $6.75"), text(2, "Receipt IMG_1.jpg"),
            text(3, "Expensed"), button(5, BACK)))
        bankSide.taps["Hotel Nov 26 $212.00"] = Screen(bank, listOf(text(1, "Nov 26 $212.00"), text(2, "Receipt IMG_3.jpg"),
            button(4, "Mark expensed"), button(5, BACK)))
        val start = restartAfterProcessDeath()
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75", BACK, "Hotel Nov 26 $212.00", "Mark expensed", BACK), tapsSince(start))
        assertEquals(2, log.count { it == "bank tap Mark expensed" })
        assertEquals(listOf("picker", "attach", "expense", "picker", "attach"),
            records.drop(records.indexOfLast { it is JournalRecord.Before && it.step.id == "attach" } + 1)
                .filter { it is JournalRecord.NoAction && it.result == StepResult.Reconciled }.map { it.step.id })
    }

    @Test
    fun `after a restart a return tap whose goal the list does not show is not sent again`() {
        val bankSide = interruptedAttach(holdOn = "IMG_3.jpg", returnStep = true)
        bankSide.taps["Coffee Nov 24 $6.75"] = Screen(bank, listOf(text(1, "Nov 24 $6.75"), text(2, "Receipt IMG_1.jpg"),
            text(3, "Expensed"), button(5, BACK)))
        bankSide.pages[bank] = list("Coffee Nov 24 \$6.75", "Lyft Nov 25 \$18.40", "Hotel Nov 26 \$212.00").let { list ->
            Screen(bank, list.elements.filterNot { it.text == SUBMIT })
        }
        val start = restartAfterProcessDeath()
        assertEquals("end ${RunOutcome.Failed(11, FailureReason.EFFECT_UNKNOWN)}", events.last())
        assertEquals(listOf("Coffee Nov 24 $6.75"), tapsSince(start))
    }

    /** The one-shot planner stopped its graph after the attachment. Keep that boundary here. */
    private fun shortAttach(ambiguous: Boolean = false, switchDetail: Boolean = false) {
        val mercury = Side("bank")
        val gallery = Side("photos")
        val row = "Lyft Nov 23 $18.40"
        val receipt = "IMG_1.jpg"
        fun text(id: Int, value: String) = Element(id, Role.TXT, emptySet(), text = value)
        val fields = listOf(text(1, "Lyft"), text(2, "Nov 23 $18.40"), text(3, "No receipt"))
        val buttons = listOf(button(4, "ATTACH RECEIPT")) + if (ambiguous) listOf(button(5, "ATTACH RECEIPT")) else emptyList()
        mercury.pages[bank] = list(row)
        gallery.pages[photos] = gallery(photos, receipt)
        gallery.texts[receipt] = listOf("Lyft", "TOTAL $18.40", "Nov 23, 2026")
        mercury.taps[row] = Screen(bank, fields + buttons)
        mercury.taps["ATTACH RECEIPT"] = gallery(bank, receipt)
        mercury.taps[receipt] = Screen(bank, listOf(text(2, "Nov 23 $18.40"), text(3, "Receipt IMG_1.jpg")))
        decision = decide { request, done ->
            assertEquals(listOf(ReadNavigation.CONTINUE), request.actions)
            log += "decide ${request.screen}"
            if (switchDetail) mercury.show(Screen(bank, listOf(text(1, "Other merchant")) + fields.drop(1) + buttons))
            done(ReadNavigation.CONTINUE)
        }
        start(plan(open("bank", "bank", bank), open("photos", "photos", photos),
            readRows("rows", "bank"), readImages("images", "photos"), match("pairs", "rows", "images"),
            """{"do":"each_match","id":"loop","pairs":"pairs","screen":"bank","after":[]}""",
            """{"do":"tap_row","id":"detail","goal":{"shown":"ATTACH"},"class":"read","screen":"bank","after":[]}""",
            tap("picker", "bank", "ATTACH", "Choose image"),
            """{"do":"tap_image","id":"attach","goal":{"gone":"Choose image"},"class":"reversible","screen":"bank","after":[]}"""))
    }

    @Test
    fun `the short ATTACH goal recovers from the matched Lyft detail without repeating a tap`() {
        shortAttach()
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(listOf("bank tap Lyft Nov 23 $18.40", "bank tap ATTACH RECEIPT", "bank tap IMG_1.jpg"),
            log.filter { " tap " in it })
        assertEquals(2, log.count { it.startsWith("decide ") })
    }

    @Test
    fun `duplicate receipt controls cannot recover the matched row`() {
        shortAttach(ambiguous = true)
        assertFalse(log.any { it.startsWith("decide ") })
        assertEquals(listOf("bank tap Lyft Nov 23 $18.40"), log.filter { " tap " in it })
    }

    @Test
    fun `a replaced detail rejects the delayed executor answer`() {
        shortAttach(switchDetail = true)
        assertEquals(1, log.count { it.startsWith("decide ") })
        assertEquals(listOf("bank tap Lyft Nov 23 $18.40"), log.filter { " tap " in it })
    }

    private val receiptTaps = listOf("Coffee Nov 24 $6.75", ATTACH, "IMG_1.jpg", "Mark expensed", BACK,
        "Hotel Nov 26 $212.00", ATTACH, "IMG_3.jpg", "Mark expensed")

    private fun lanesFinish(rowsFirst: Boolean) {
        lateinit var bankSide: Side
        lateinit var photoSide: Side
        receiptLoop { bank, gallery ->
            bankSide = bank
            photoSide = gallery
            bank.twice = true
            gallery.twice = true
            gallery.holdImages = true
            onStart = { if (it == 3) bank.holdTree = true }
        }
        assertEquals(setOf(3, 4), progress.active)
        if (rowsFirst) bankSide.releaseTree() else photoSide.releaseImages()
        assertFalse(events.any { it.startsWith("matched") })
        if (rowsFirst) photoSide.releaseImages() else bankSide.releaseTree()
        assertEquals(1, events.count { it.startsWith("matched") })
        assertEquals(1, records.count { it is JournalRecord.NoAction && it.step.id == "rows" })
        assertEquals(1, records.count { it is JournalRecord.NoAction && it.step.id == "receipts" })
    }

    @Test
    fun `rows that arrive before the pictures, each delivered twice, attach each matched image once`() {
        lanesFinish(rowsFirst = true)
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(receiptTaps, log.filter { " tap " in it }.map { it.substringAfter(" tap ") })
        assertEquals(2, records.count { it is JournalRecord.After && it.step.id == "attach" && it.result == StepResult.Done })
    }

    @Test
    fun `pictures that arrive before the rows, each delivered twice, attach each matched image once`() {
        lanesFinish(rowsFirst = false)
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(receiptTaps, log.filter { " tap " in it }.map { it.substringAfter(" tap ") })
        assertEquals(2, records.count { it is JournalRecord.After && it.step.id == "attach" && it.result == StepResult.Done })
    }

    @Test
    fun `a row with two equal receipts stays pending and gets no attachment`() {
        receiptLoop { _, gallery -> gallery.texts["IMG_2.jpg"] = gallery.texts.getValue("IMG_1.jpg") }
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertEquals(1, progress.matches?.matched)
        assertFalse(log.any { it.startsWith("bank tap Coffee") || it == "bank tap IMG_1.jpg" || it == "bank tap IMG_2.jpg" })
        assertEquals(1, log.count { it == "bank tap IMG_3.jpg" })
    }

    @Test
    fun `a stale decision on one screen taps nothing and keeps the finished reads of the other screen`() {
        val bankSide = Side("bank")
        val photoSide = Side("gallery")
        expense(bankSide, photoSide)
        bankSide.pages[bank] = Screen(bank, listOf(button(1, BACK)))
        lateinit var release: (String?) -> Unit
        decision = decide { _, done -> release = done }
        start(plan(*reads))
        assertEquals(1, records.count { it is JournalRecord.NoAction && it.step.id == "receipts" })
        val pictureReads = log.count { it.startsWith("gallery read") }
        bankSide.screen = list("Coffee Nov 24 \$6.75", "Lyft Nov 25 \$18.40", "Hotel Nov 26 \$212.00")
        release(ReadNavigation.BACK)
        serial.drain()
        assertEquals("end ${RunOutcome.Done}", events.last())
        assertFalse(log.any { " tap " in it })
        assertEquals(pictureReads, log.count { it.startsWith("gallery read") })
        assertEquals(1, records.count { it is JournalRecord.NoAction && it.step.id == "receipts" })
        assertEquals("matched 2/3", events.single { it.startsWith("matched") })
    }

    @Test
    fun `a stop after the attach tap and before its check records the late tap and acts no more`() {
        lateinit var bankSide: Side
        val run = receiptLoop { bank, _ ->
            bankSide = bank
            bank.holdTapOn = "IMG_1.jpg"
        }
        assertEquals("bank tap IMG_1.jpg", log.last())
        run.stop()
        serial.drain()
        val taps = log.size
        bankSide.heldTaps.removeFirst()()
        serial.drain()
        assertEquals("end ${RunOutcome.Stopped}", events.last())
        assertEquals(taps, log.size)
        assertEquals(1, records.count { it is JournalRecord.LateAction && it.step.id == "attach" })
        assertFalse(records.any { it is JournalRecord.After && it.step.id == "attach" && it.result == StepResult.Done })
    }

    private companion object {
        const val SUBMIT = "Submit"
        val SAVE = FunctionName("app.notes", "saveNote")
        val DELETE = FunctionName("app.notes", "deleteNote")
        const val ATTACH = "Attach receipt"
        const val BACK = "Back"
        const val CODE = "482913"
    }
}
