package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.DeviceKey
import app.alamos.agent.domain.command.Motion
import app.alamos.agent.domain.command.Range
import app.alamos.agent.domain.command.SwipeDirection
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanCheck
import app.alamos.agent.domain.command.PlanCheckResult
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.json.JsonText
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PlanRunnerTest {
    private val settings = PackageName("com.android.settings")
    private val messaging = PackageName("com.google.android.apps.messaging")
    private val fakeShop = PackageName("app.alamos.fixture.shop")

    private class QueueExecutor : Executor {
        private val tasks = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        override fun execute(command: Runnable) {
            tasks.add(command)
        }

        fun drain() {
            while (true) (tasks.poll() ?: return).run()
        }
    }

    private class FakeScreen(var screen: Screen) : HiddenScreen {
        var thumbnail: (PackageName) -> ByteArray? = { null }
        override fun stepThumbnail(app: PackageName) = thumbnail(app)

        val actions = mutableListOf<String>()
        var typedText: String? = null
        var imageReply: ((ImageVerdict) -> Unit)? = null
        var cancelledChecks = 0
        override fun verifyShown(app: PackageName, goal: String, context: StepContext?, done: (ImageVerdict) -> Unit): Deadline {
            imageReply = done
            return Deadline { cancelledChecks++ }
        }

        val readApps = mutableListOf<PackageName?>()
        var reads = 0
        var answerReads = true
        var readFails = false
        var allowMicrophone = false
        override fun continueMicrophone(button: Element, done: (ActionResult) -> Unit) {
            if (allowMicrophone) act("continue", done) else done(ActionResult.REFUSED)
        }
        private val pendingReads = mutableListOf<(Screen?) -> Unit>()
        var onAction: (String) -> Boolean = { true }
        var holdActions = false
        val heldActions = mutableListOf<(ActionResult) -> Unit>()
        private var changed: ((ScreenEvent) -> Unit)? = null
        var watchCloseFails = false

        override fun watch(changed: (ScreenEvent) -> Unit): Watch {
            this.changed = changed
            return Watch {
                this.changed = null
                check(!watchCloseFails)
            }
        }

        override fun read(app: PackageName?, done: (Screen?) -> Unit) {
            readApps += app
            reads++
            if (answerReads) done(if (readFails) null else screen) else pendingReads += done
        }

        fun takeRead() = pendingReads.removeAt(0)

        fun answerPendingReads() {
            val waiting = pendingReads.toList()
            pendingReads.clear()
            waiting.forEach { it(screen) }
        }

        override fun open(app: PackageName, done: (ActionResult) -> Unit) = act("open ${app.name}", done)

        override fun tap(element: Element, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) = act("tap ${element.handle} ${element.label}" + if (mayOrderOrPay) ORDER_MARK else "", done)

        override fun scroll(app: PackageName, direction: ScrollDirection, done: (ActionResult) -> Unit) = act("scroll ${app.name} $direction", done)

        override fun type(element: Element, text: String, done: (ActionResult) -> Unit) {
            typedText = text
            act("type ${element.handle}", done)
        }

        override fun touch(element: Element, touch: Touch, mayOrderOrPay: Boolean, done: (ActionResult) -> Unit) =
            act("$touch ${element.handle}", done)

        override fun press(app: PackageName, key: DeviceKey, done: (ActionResult) -> Unit) = act("press ${app.name} $key", done)

        private fun act(action: String, done: (ActionResult) -> Unit) {
            actions += action
            if (holdActions) {
                heldActions += done
                return
            }
            done(if (onAction(action)) ActionResult.DONE else ActionResult.FAILED)
        }

        fun change(next: Screen, source: Int? = null) {
            screen = next
            changed?.invoke(ScreenEvent(source))
        }
    }

    @Test fun completedBrowseKeepsTheHandleUntilDismissal() {
        val device = FakeScreen(Screen(fakeShop, listOf(Element(1, Role.ITEM, emptySet(), "Offer"))))
        val runner = PlanRunner(device, NoTestTimers, journal, serial, MemoryPendingTransfers())
        var parked = false
        var closes = 0
        val handle = object : BrowseHandle {
            override fun park(): Boolean { parked = true; return true }
            override fun close() { parked = false; closes++ }
        }
        val opener = object : PlanOpener {
            override fun open(runId: String, plan: Plan, listener: OpenListener): AutoCloseable {
                serial.execute { listener.onOpened(runner) }
                return handle
            }
            override fun discardBrowse(): Boolean {
                if (!parked) return false
                handle.close()
                return true
            }
        }
        val control = RunControl(opener, serial)
        val plan = plan(Step.Open(fakeShop)).copy(browse = app.alamos.agent.domain.command.Browse.COMPARE)
        var last = RunProgress.START
        control.start(plan) { last = it }
        serial.drain()
        assertEquals(RunOutcome.Done, last.outcome)
        assertTrue(last.observations.orEmpty().contains("Offer"))
        assertTrue(parked && !control.running)
        assertEquals(0, closes)
        assertTrue(control.discardBrowse())
        assertTrue(!control.discardBrowse())
        assertEquals(1, closes)
    }

    @Test fun browseDeduplicatesOverlappingPagesAndStopsOnNoChange() {
        fun page(i: Int) = Screen(fakeShop, listOf(
            Element(1, Role.ITEM, emptySet(), "Repeat"),
            Element(2, Role.ITEM, emptySet(), "Item $i"),
            Element(3, Role.EDIT, emptySet(), "private"),
            Element(4, Role.TXT, setOf(Flag.PASSWORD), description = "secret"),
        ))
        val device = FakeScreen(page(0))
        device.onAction = {
            device.change(page(device.actions.size.coerceAtMost(5)))
            true
        }
        var result: String? = null
        BrowseRead(device, fakeShop, true, NoTestTimers, Executor { it.run() }) { result = it }.start()
        assertEquals(listOf("Repeat") + (0..5).map { "Item $it" }, result?.lines()?.drop(1))
        assertEquals(6, device.actions.size)
        assertTrue(device.actions.all { it.startsWith("scroll ") })
    }

    @Test fun browseStopsAfterEightViewsAndNeverScrollsDetail() {
        for (compare in listOf(true, false)) {
            val device = FakeScreen(Screen(fakeShop, listOf(Element(1, Role.ITEM, emptySet(), "first"))))
            device.onAction = {
                device.screen = Screen(fakeShop, listOf(Element(1, Role.ITEM, emptySet(), "row " + device.actions.size)))
                true
            }
            var result: String? = null
            BrowseRead(device, fakeShop, compare, NoTestTimers, Executor { it.run() }) { result = it }.start()
            assertEquals(if (compare) 7 else 0, device.actions.size)
            assertTrue(result.orEmpty().contains("first"))
        }
    }

    @Test fun browseRejectsDifferentAppAndIgnoresLateReadAfterStop() {
        val device = FakeScreen(Screen(messaging, listOf(Element(1, Role.ITEM, emptySet(), "foreign"))))
        val results = mutableListOf<String?>()
        fun start() = BrowseRead(device, fakeShop, true, NoTestTimers, Executor { it.run() }) { results.add(it) }.start()
        start()
        device.answerReads = false
        start().cancel()
        device.answerPendingReads()
        assertEquals(listOf<String?>(null), results)
        assertTrue(device.actions.isEmpty())
    }

    private class FakeDeadlines : Deadlines {
        val started = mutableListOf<Long>()
        val expiries = mutableListOf<() -> Unit>()
        var cancelled = 0
        var elapsed = false
        override fun forStep(verb: app.alamos.agent.domain.command.Verb, expired: () -> Unit) = after(requireNotNull(verb.deadlineMillis), expired)
        override fun forScreenRecovery(expired: () -> Unit) = ScheduledDeadline({ false }) {}
        override fun forFinalRead(expired: () -> Unit) = after(2_000L, expired)
        override fun recoverRead(attempt: Int, retry: () -> Unit) = if (attempt in 1..2) after(125L * attempt, retry) else null
        private fun after(millis: Long, expired: () -> Unit): ScheduledDeadline {
            started += millis
            expiries += expired
            return ScheduledDeadline({ elapsed }) { cancelled++ }
        }
    }

    private class Recorder : RunListener {
        val frames = mutableListOf<StepFrame>()
        override fun onStepFrame(frame: StepFrame) { frames += frame }

        val events = mutableListOf<String>()
        override fun onEvent(event: RunEvent) {
            events += when (event) {
                is RunEvent.StepStarted -> "start ${event.index + 1}/${event.total}"
                is RunEvent.StepSkipped -> "skip ${event.index + 1}"
                is RunEvent.StepDone -> "done ${event.index + 1}"
                is RunEvent.ScreenAction, is RunEvent.Called, is RunEvent.Shown, is RunEvent.Previewed -> return
                is RunEvent.Matched -> "matched ${event.count.matched}/${event.count.rows}"
                is RunEvent.Ended -> "end ${event.outcome}"
            }
        }
    }

    private class MemoryJournal : Journal {
        val records = mutableListOf<String>()
        var broken = false
        var previousDispatches = emptySet<Int>()

        override fun dispatched(runId: String) = previousDispatches

        override fun write(record: JournalRecord) {
            check(!broken)
            records += when (record) {
                is JournalRecord.Before -> "before ${record.step.number} ${record.step.app?.name} v${record.step.version}"
                is JournalRecord.After -> "after ${record.step.number} " + result(record.result)
                is JournalRecord.NoAction -> "no action ${record.step.number} " + result(record.result)
                is JournalRecord.LateAction -> "late ${record.step.number}"
                is JournalRecord.Escalated -> "escalated ${record.step.number} ${record.escalation.kind.wire}"
            }
        }

        private fun result(result: StepResult) = when (result) {
            is StepResult.Failed -> result.reason.name
            else -> result.toString()
        }
    }

    private val serial = QueueExecutor()
    private val deadlines = FakeDeadlines()
    private val journal = MemoryJournal()
    private val events = Recorder()

    private fun item(handle: Int, text: String) = Element(handle, Role.ITEM, setOf(Flag.TAP), text = text)

    private fun txt(handle: Int, text: String) = Element(handle, Role.TXT, emptySet(), text = text)

    private fun switch(handle: Int, text: String, on: Boolean) =
        Element(handle, Role.CHK, setOf(Flag.TAP, if (on) Flag.ON else Flag.OFF), text = text)

    private fun field(handle: Int, hint: String, text: String? = null, password: Boolean = false) =
        Element(handle, Role.EDIT, if (password) setOf(Flag.TAP, Flag.PASSWORD) else setOf(Flag.TAP), text = text, hint = hint)

    private fun screenOf(vararg elements: Element, app: PackageName? = settings) = Screen(app, elements.toList())

    @Test
    fun `the step preview belongs to its run and a failed capture never reuses the last image`() {
        val screen = FakeScreen(screenOf(txt(1, "Settings")))
        val jpeg = byteArrayOf(1, 2, 3)
        screen.thumbnail = { app ->
            check(app == settings)
            jpeg
        }
        run(screen, plan(Step.Open(settings), Step.Open(messaging)))
        expireLast()

        assertEquals(listOf(
            StepFrame("run", 1, 0, StepResult.Skipped, jpeg),
            StepFrame("run", 2, 1, StepResult.Failed(FailureReason.TIMEOUT), null),
        ), events.frames)
        assertEquals("end Failed(index=1, reason=TIMEOUT, escalation=null)", events.events.last())
    }

    @Test
    fun `type value uses fresh source text and verifies it in the destination field`() {
        val source = Element(1, Role.TXT, emptySet(), text = "USD 95.17", description = "Amount to match")
        val target = field(2, "Match amount")
        val screen = FakeScreen(screenOf(source))
        screen.onAction = {
            if (it == "open ${messaging.name}") screen.change(screenOf(target, app = messaging))
            if (it == "type 2") screen.change(screenOf(target.copy(text = screen.typedText), app = messaging))
            true
        }
        val steps = listOf(
            Step.Open(settings),
            Step.ReadValue(At.Named(label("Amount to match"))),
            Step.Open(messaging),
            Step.TypeValue(At.Named(label("Match amount"))),
        )

        run(screen, Plan(3, steps))

        assertEquals("USD 95.17", screen.typedText)
        assertEquals(listOf("open ${messaging.name}", "type 2"), screen.actions)
        assertEquals("end Done", events.events.last())
        assertTrue(journal.records.none { "USD 95.17" in it })
    }

    @Test
    fun `recovery never sends a second write when fresh evidence cannot confirm the previous write`() {
        val source = Element(1, Role.TXT, emptySet(), text = "USD 22.18", description = "Amount to match")
        val stored = field(2, "Match amount", "USD 95.17")
        val screen = FakeScreen(screenOf(source))
        screen.onAction = {
            if (it == "open ${messaging.name}") screen.change(screenOf(stored, app = messaging))
            true
        }
        journal.previousDispatches = setOf(4)
        val steps = listOf(
            Step.Open(settings),
            Step.ReadValue(At.Named(label("Amount to match"))),
            Step.Open(messaging),
            Step.TypeValue(At.Named(label("Match amount"))),
        )

        run(screen, Plan(3, steps))

        assertEquals(listOf("open ${messaging.name}"), screen.actions)
        assertEquals("no action 4 EFFECT_UNKNOWN", journal.records.last())
    }

    private fun label(text: String) = Label(text)

    private fun tap(at: String, goal: WrittenGoal, stepClass: StepClass = StepClass.READ) = Step.Tap(At.Named(label(at)), goal, stepClass)

    private fun shown(text: String) = WrittenGoal.Shown(label(text))

    private fun plan(vararg steps: Step) = Plan(1, steps.toList())

    private fun run(screen: FakeScreen, plan: Plan, consent: TaskConsent = TaskConsent.NONE): PlanRun {
        val run = PlanRunner(screen, deadlines, journal, serial, MemoryPendingTransfers()).run("run", plan, plan.task, events, consent)
        serial.drain()
        return run
    }

    private val wa = PackageName("com.whatsapp")
    private fun button(id: Int, text: String) = Element(id, Role.BTN, setOf(Flag.TAP), text = text)
    private val chatGoal = WrittenGoal.Shown(label("Message"), app.alamos.agent.domain.command.Evidence(Role.EDIT, label("Casey")))
    private val callPlan = plan(Step.Open(wa), Step.Reach(chatGoal, StepClass.READ),
        tap("Voice call", shown("Start voice call?"), StepClass.IRREVERSIBLE),
        tap("Call", shown("Leave call"), StepClass.IRREVERSIBLE))
    @Test
    fun `phone audio requires an approved five step WhatsApp call on one screen`() {
        val full = Plan(1, callPlan.steps + Step.Show)
        assertTrue(WhatsAppCall.usesPhoneAudio(full, true))
        assertTrue(!WhatsAppCall.usesPhoneAudio(full, false))
        assertTrue(!WhatsAppCall.usesPhoneAudio(callPlan, true))
        assertTrue(!WhatsAppCall.usesPhoneAudio(Plan(1, listOf(Step.Open(PackageName("other.app"))) + full.steps.drop(1)), true))
        assertTrue(!WhatsAppCall.usesPhoneAudio(Plan(1, full.steps.take(3) +
            tap("Call", shown("Done"), StepClass.IRREVERSIBLE) + Step.Show), true))
        assertTrue(!WhatsAppCall.usesPhoneAudio(Plan(1, full.steps.take(1) +
            Step.Reach(shown("Message"), StepClass.READ) + full.steps.drop(2)), true))
    }

    private val chatRow = Element(2, Role.ITEM, setOf(Flag.TAP), childLabels = listOf("Casey picture", "Casey", "Voice call"))
    private val chatScreen = screenOf(item(3, "Casey").copy(verticalCenter = 80), txt(4, "Voice call"),
        button(5, "Voice call").copy(verticalCenter = 80, height = 90), field(6, "Message"), app = wa)

    @Test
    fun `call opens the exact row and checks an active call after the app microphone notice`() {
        val screen = FakeScreen(screenOf(item(1, "Casey picture"), chatRow, app = wa))
        screen.allowMicrophone = true
        screen.onAction = { action ->
            screen.screen = when (action) {
                "tap 2 Casey picture Casey Voice call" -> chatScreen
                "tap 5 Voice call" -> screenOf(txt(7, "Start voice call?"), button(8, "Call"), app = wa)
                "tap 8 Call" -> screenOf(txt(9, "To call, allow WhatsApp access to your microphone."),
                    button(10, "Not now"), button(11, "Continue"), app = wa)
                "continue" -> screenOf(txt(12, "Casey"), button(13, "Leave call"), app = wa)
                else -> error(action)
            }
            true
        }
        run(screen, callPlan, TaskConsent.ORDER_OR_PAY)
        assertEquals(listOf("end Done"), ends())
        assertEquals(4, screen.actions.size)
    }

    @Test
    fun `a declined microphone check cannot complete or repeat a call`() {
        val screen = FakeScreen(chatScreen)
        screen.onAction = { action ->
            screen.screen = if (action == "tap 5 Voice call")
                screenOf(txt(7, "Start voice call?"), button(8, "Call"), app = wa)
            else screenOf(txt(9, "To call, allow WhatsApp access to your microphone."), button(10, "Not now"),
                button(11, "Continue"), app = wa)
            true
        }
        run(screen, callPlan, TaskConsent.ORDER_OR_PAY)
        assertEquals(listOf("tap 5 Voice call", "tap 8 Call"), screen.actions)
        assertTrue(ends().single().contains("SYSTEM_REQUEST"))
    }

    @Test
    fun `duplicate contact rows and a missing consent cannot place calls`() {
        val duplicate = FakeScreen(screenOf(chatRow, chatRow.copy(handle = 9), app = wa))
        run(duplicate, callPlan, TaskConsent.ORDER_OR_PAY)
        assertTrue(ends().single().contains("SEVERAL_FOUND"))
        val denied = FakeScreen(chatScreen)
        run(denied, callPlan)
        assertTrue(ends().last().contains("NEEDS_CONFIRMATION"))
        assertTrue(duplicate.actions.isEmpty() && denied.actions.isEmpty())
    }

    @Test
    fun `a name in message history cannot identify the chat`() {
        val call = requireNotNull(WhatsAppCall.from(callPlan.steps, 1))
        val wrong = screenOf(item(1, "Other"), button(2, "Voice call"), txt(3, "Casey"), field(4, "Message"), app = wa)
        assertTrue(!call.inChat(wrong))
        assertTrue(!call.dialing(chatScreen))
    }

    @Test
    fun `a vanished confirmation does not prove a call and cannot trigger a second tap`() {
        val screen = FakeScreen(chatScreen)
        screen.onAction = { action ->
            screen.screen = if (action == "tap 5 Voice call")
                screenOf(txt(7, "Start voice call?"), button(8, "Call"), app = wa)
            else chatScreen
            true
        }
        run(screen, callPlan, TaskConsent.ORDER_OR_PAY)
        screen.change(chatScreen)
        serial.drain()
        expireLast()
        assertEquals(listOf("tap 5 Voice call", "tap 8 Call"), screen.actions)
        assertTrue(ends().single().contains("EFFECT_UNKNOWN"))
    }

    @Test
    fun `a separate picture identifies the row but the tap targets the text`() {
        val call = requireNotNull(WhatsAppCall.from(callPlan.steps, 1))
        val picture = item(1, "Casey picture").copy(verticalCenter = 300, height = 120)
        val name = txt(2, "Casey").copy(verticalCenter = 270)
        val preview = txt(3, "Casey").copy(verticalCenter = 500)
        assertEquals(listOf(name), call.rows(screenOf(picture, name, preview, app = wa)))
        assertTrue(call.rows(screenOf(picture, preview, app = wa)).isEmpty())
        assertTrue(!call.inChat(chatScreen.copy(elements = chatScreen.elements.drop(1) + preview)))
    }

    private fun expireLast() {
        deadlines.expiries[deadlines.started.indexOfLast { it >= 3_000 }].invoke()
        serial.drain()
    }

    @Test
    fun `duplicate old read cannot consume the new step read or dispatch its input`() {
        val photo = Element(3, Role.IMG, emptySet())
        val screen = FakeScreen(screenOf(item(1, "Receipt"), photo))
        run(screen, plan(Step.Open(settings), tap("Receipt", shown("Hotel")), tap("Next", shown("Finished"))))
        requireNotNull(screen.imageReply)(ImageVerdict.MISMATCH)
        serial.drain()
        val matched = requireNotNull(screen.imageReply)
        screen.answerReads = false
        deadlines.expiries.last().invoke()
        serial.drain()
        val stale = screen.takeRead()
        matched(ImageVerdict.MATCH)
        serial.drain()
        val misleading = screenOf(item(4, "Next"))
        stale(misleading)
        stale(misleading)
        serial.drain()
        assertEquals(listOf("tap 1 Receipt"), screen.actions)
        screen.takeRead()(screenOf(txt(4, "Finished")))
        serial.drain()
        assertEquals(listOf("end Done"), ends())
    }

    @Test
    fun `concurrent stop and OCR completion produce one terminal outcome`() {
        val screen = FakeScreen(screenOf(item(1, "Receipt"), Element(2, Role.IMG, emptySet())))
        val run = run(screen, plan(Step.Open(settings), tap("Receipt", shown("Hotel"))))
        val verdict = requireNotNull(screen.imageReply)
        val gate = java.util.concurrent.CountDownLatch(1)
        val workers = listOf({ run.stop() }, { verdict(ImageVerdict.MATCH) }).map { callback ->
            kotlin.concurrent.thread { gate.await(); callback() }
        }
        gate.countDown()
        workers.forEach { it.join(1_000); assertTrue(!it.isAlive) }
        serial.drain()
        assertEquals(1, ends().size)
        assertTrue(screen.actions.isEmpty())
    }

    @Test
    fun `image evidence can skip a tap before dispatch`() {
        val screen = FakeScreen(screenOf(item(1, "Receipt"), Element(2, Role.IMG, emptySet())))
        run(screen, plan(Step.Open(settings), tap("Receipt", shown("Hotel"))))
        assertTrue(screen.actions.isEmpty())
        requireNotNull(screen.imageReply)(ImageVerdict.MATCH)
        serial.drain()
        assertTrue(screen.actions.isEmpty())
        assertEquals(listOf("end Done"), ends())
    }

    @Test
    fun `elapsed step rejects a screen result before the timer callback runs`() {
        val screen = FakeScreen(screenOf(item(1, "Next"))).apply { answerReads = false }
        run(screen, plan(tap("Next", shown("Done"))))
        deadlines.elapsed = true
        screen.answerPendingReads()
        serial.drain()
        assertTrue(screen.actions.isEmpty())
        assertEquals(listOf("end Failed(index=0, reason=TIMEOUT, escalation=null)"), ends())
    }

    @Test
    fun `deadline during durable journal write prevents input dispatch`() {
        val screen = FakeScreen(screenOf(item(1, "Next")))
        val writer = Journal { record ->
            journal.write(record)
            if (record is JournalRecord.Before) deadlines.elapsed = true
        }
        PlanRunner(screen, deadlines, writer, serial, MemoryPendingTransfers()).run("run", plan(tap("Next", shown("Done"))), events)
        serial.drain()
        assertTrue(screen.actions.isEmpty())
        assertEquals(listOf("end Failed(index=0, reason=TIMEOUT, escalation=null)"), ends())
    }

    @Test
    fun `a failed first read recovers without an accessibility event`() {
        val screen = FakeScreen(screenOf(txt(1, "Settings"))).apply { readFails = true }
        run(screen, plan(Step.Open(settings)))
        assertTrue(screen.actions.isEmpty())
        screen.readFails = false
        deadlines.expiries.last().invoke()
        serial.drain()
        assertEquals(listOf("end Done"), ends())
        assertTrue(screen.actions.isEmpty())
    }

    private fun ends() = events.events.filter { it.startsWith("end") }

    @Test
    fun `scroll waits for a fresh row in the expected app`() {
        val screen = FakeScreen(screenOf(Element(1, Role.IMG, emptySet())))
        val step = Step.Scroll(ScrollDirection.FORWARD, shown("Network"))
        run(screen, Plan(2, listOf(Step.Open(settings), step)))

        assertEquals(listOf("scroll ${settings.name} FORWARD"), screen.actions)
        assertEquals(listOf(null, settings, settings), screen.readApps)
        assertEquals(emptyList<String>(), ends())
        assertEquals(null, screen.imageReply)

        screen.change(screenOf(txt(2, "Network")))
        serial.drain()

        assertEquals(listOf("end Done"), ends())
        assertEquals(1, screen.actions.size)
    }

    @Test
    fun `scroll skips when the row is already shown`() {
        val screen = FakeScreen(screenOf(txt(1, "Network")))
        val step = Step.Scroll(ScrollDirection.BACKWARD, shown("Network"))
        run(screen, Plan(2, listOf(Step.Open(settings), step)))

        assertEquals(emptyList<String>(), screen.actions)
        assertEquals(listOf("start 1/2", "skip 1", "start 2/2", "skip 2", "end Done"), events.events)
    }

    @Test
    fun `an OCR reply belongs only to the step that captured the frame`() {
        val photo = Element(3, Role.IMG, emptySet())
        val screen = FakeScreen(screenOf(item(1, "Receipt"), photo))
        run(screen, plan(Step.Open(settings), tap("Receipt", shown("Hotel")), tap("Next", shown("Hotel total"))))
        requireNotNull(screen.imageReply)(ImageVerdict.MISMATCH)
        serial.drain()
        val previous = requireNotNull(screen.imageReply)
        screen.change(screenOf(txt(4, "Hotel"), item(5, "Next"), photo))
        serial.drain()
        assertEquals(1, screen.cancelledChecks)
        previous(ImageVerdict.MATCH)
        serial.drain()
        assertEquals(emptyList(), ends())
        requireNotNull(screen.imageReply)(ImageVerdict.MATCH)
        serial.drain()
        assertEquals(listOf("end Done"), ends())
        assertEquals(1, screen.actions.size)
    }

    @Test
    fun `an image mismatch waits for fresh evidence and expiry cancels the active check`() {
        val photo = Element(3, Role.IMG, emptySet())
        val screen = FakeScreen(screenOf(item(1, "Receipt"), photo))
        run(screen, plan(Step.Open(settings), tap("Receipt", shown("Hotel total"))))
        requireNotNull(screen.imageReply)(ImageVerdict.MISMATCH)
        serial.drain()
        assertEquals(emptyList(), ends())
        deadlines.expiries.last().invoke()
        serial.drain()
        val stale = requireNotNull(screen.imageReply)
        expireLast()
        assertEquals(1, screen.cancelledChecks)
        stale(ImageVerdict.MATCH)
        serial.drain()
        assertEquals(listOf("end Failed(index=1, reason=TIMEOUT, escalation=null)"), ends())
        assertEquals(1, screen.actions.size)
    }

    @Test
    fun `a delayed goal without a screen event completes before the tap deadline`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi")))
        run(screen, plan(tap("Wi-Fi", shown("Saved networks"))))
        screen.screen = screenOf(txt(2, "Saved networks"))
        val timer = deadlines.started.indexOfFirst { it in 1L..500L }
        if (timer >= 0) deadlines.expiries[timer].invoke()
        serial.drain()
        assertEquals(listOf("end Done"), ends())
        assertEquals(listOf("tap 1 Wi-Fi"), screen.actions)
    }

    @Test
    fun `a window that returns without an event after an empty read needs no second tap`() {
        val screen = FakeScreen(screenOf(item(1, "Search")))
        run(screen, plan(tap("Search", shown("Search chats"))))
        screen.screen = Screen(null, emptyList())
        deadlines.expiries.last().invoke()
        serial.drain()
        assertEquals(250L, deadlines.started.last())
        screen.screen = screenOf(txt(2, "Search chats"))
        deadlines.expiries.last().invoke()
        serial.drain()
        assertEquals(listOf("end Done"), ends())
        assertEquals(listOf("tap 1 Search"), screen.actions)
    }

    @Test
    fun `an unreadable window gets at most two recovery reads after a tap`() {
        val screen = FakeScreen(screenOf(item(1, "Search")))
        run(screen, plan(tap("Search", shown("Search chats"))))
        screen.readFails = true
        repeat(2) {
            deadlines.expiries.last().invoke()
            serial.drain()
        }
        assertEquals(listOf(5000L, 125L, 250L), deadlines.started)
        assertEquals(listOf("tap 1 Search"), screen.actions)
        assertEquals(emptyList(), ends())
    }

    @Test
    fun `a missed event gets only one recovery read`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi")))
        val run = run(screen, plan(tap("Wi-Fi", shown("Saved networks"))))
        screen.screen = screenOf(txt(2, "Loading"))
        assertEquals(125L, deadlines.started.last())
        deadlines.expiries.last().invoke()
        serial.drain()
        assertEquals(emptyList(), ends())
        assertEquals(1, screen.actions.size)
        run.stop()
        serial.drain()
        assertEquals(1, deadlines.started.count { it < 500L })
        val readsAtStop = screen.reads
        deadlines.expiries.last().invoke()
        serial.drain()
        assertEquals(readsAtStop, screen.reads)
    }

    @Test
    fun `the example plan runs in order from a new hidden display, each step acted on and checked on a fresh read`() {
        val screen = FakeScreen(Screen(null, emptyList()))
        val list = screenOf(item(1, "Network & internet"), item(2, "Connected devices"))
        val network = screenOf(item(3, "Internet"), txt(4, "Airplane mode"))
        val internet = screenOf(switch(5, "Wi-Fi", on = false), txt(6, "Wi-Fi"))
        val wifiOn = screenOf(switch(5, "Wi-Fi", on = true), txt(6, "Wi-Fi"))
        screen.onAction = { action ->
            when (action) {
                "open ${settings.name}" -> screen.change(list)
                "tap 1 Network & internet" -> screen.change(network)
                "tap 3 Internet" -> screen.change(internet)
                "tap 5 Wi-Fi" -> screen.change(wifiOn)
            }
            true
        }
        val plan = plan(
            Step.Open(settings),
            tap("Network & internet", shown("Internet")),
            tap("Internet", shown("Wi-Fi")),
            tap("Wi-Fi", WrittenGoal.On(label("Wi-Fi")), StepClass.REVERSIBLE),
        )

        run(screen, plan)

        assertEquals(listOf("open ${settings.name}", "tap 1 Network & internet", "tap 3 Internet", "tap 5 Wi-Fi"), screen.actions)
        assertEquals((1..4).flatMap { listOf("start $it/4", "done $it") } + "end Done", events.events)
        assertEquals((1..4).flatMap { listOf("before $it ${settings.name} v1", "after $it Done") }, journal.records)
        assertEquals(listOf(10_000L, 5_000L, 5_000L, 5_000L), deadlines.started)
    }

    @Test
    fun `a step whose goal already holds is skipped without acting`() {
        val screen = FakeScreen(screenOf(txt(4, "Airplane mode")))

        run(screen, plan(Step.Open(settings), tap("Network & internet", shown("Airplane mode"))))

        assertEquals(emptyList(), screen.actions)
        assertEquals(listOf("start 1/2", "skip 1", "start 2/2", "skip 2", "end Done"), events.events)
        assertEquals(listOf("no action 1 Skipped", "no action 2 Skipped"), journal.records)
    }

    @Test
    fun `a tap label takes the tappable element first, else the one plain element, and two matches are never tapped`() {
        val one = FakeScreen(screenOf(txt(1, "Wi-Fi"), item(2, "Wi-Fi")))
        run(one, plan(tap("Wi-Fi", shown("Saved"))))
        assertEquals(listOf("tap 2 Wi-Fi"), one.actions)

        val row = FakeScreen(screenOf(item(1, "Wi-Fi HomeNet"), txt(2, "Wi-Fi"), txt(3, "HomeNet")))
        run(row, plan(tap("Wi-Fi", shown("Saved"))))
        assertEquals(listOf("tap 2 Wi-Fi"), row.actions)

        val two = FakeScreen(screenOf(item(1, "OK"), item(2, "OK")))
        run(two, plan(tap("OK", shown("Done"))))
        expireLast()

        assertEquals(emptyList(), two.actions)
        assertEquals("end Failed(index=0, reason=SEVERAL_FOUND, escalation=null)", ends().last())
    }

    @Test
    fun `a target that ends in the cut mark matches the label with the same start`() {
        val screen = FakeScreen(screenOf(item(1, "Use Data Saver to reduce the data that apps use in the background")))

        run(screen, plan(tap("Use Data Saver…", shown("Data Saver"))))

        assertEquals(1, screen.actions.size)
    }

    @Test
    fun `a missing target waits for the deadline, and a target that comes after a screen event is tapped`() {
        val missing = FakeScreen(screenOf(item(1, "Wi-Fi")))
        run(missing, plan(tap("Bluetooth", shown("x"))))
        expireLast()
        assertEquals("end Failed(index=0, reason=NOT_FOUND, escalation=null)", ends().last())

        val late = FakeScreen(screenOf(txt(1, "Loading")))
        late.onAction = { late.change(screenOf(txt(3, "Airplane mode"))); true }
        run(late, plan(tap("Network & internet", shown("Airplane mode"))))
        late.change(screenOf(item(2, "Network & internet")))
        serial.drain()

        assertEquals(listOf("tap 2 Network & internet"), late.actions)
        assertEquals("end Done", ends().last())
    }

    @Test
    fun `a type step writes into the one edit field and ends when that field holds the text`() {
        val screen = FakeScreen(screenOf(txt(1, "Search"), field(2, "Search")))
        screen.onAction = { screen.change(screenOf(txt(1, "Search"), field(2, "Search", text = "wifi"))); true }

        run(screen, plan(Step.Type(At.Named(label("Search")), "wifi")))

        assertEquals(listOf("type 2"), screen.actions)
        assertEquals(listOf("start 1/1", "done 1", "end Done"), events.events)
        assertEquals(listOf(3_000L), deadlines.started)
    }

    @Test
    fun `a type step finds a time field by its visible label and checks the typed minutes`() {
        val minute = { text: String -> Element(2, Role.EDIT, setOf(Flag.TAP), text = text, hint = text, name = "minute") }
        val screen = FakeScreen(screenOf(minute("59")))
        screen.onAction = { screen.change(screenOf(minute("35"))); true }

        run(screen, plan(Step.Type(At.Named(label("minute")), "35")))

        assertEquals(listOf("type 2"), screen.actions)
        assertEquals("end Done", ends().last())
    }

    @Test
    fun `a type step does not end while the field holds other text`() {
        val screen = FakeScreen(screenOf(field(2, "Search")))
        screen.onAction = { screen.change(screenOf(field(2, "Search", text = "wif"))); true }

        run(screen, plan(Step.Type(At.Named(label("Search")), "wifi")))
        expireLast()

        assertEquals("end Failed(index=0, reason=TIMEOUT, escalation=null)", ends().last())
    }

    @Test
    fun `a field that already holds the text skips its type step`() {
        val screen = FakeScreen(screenOf(field(2, "Search", text = "wifi")))

        run(screen, plan(Step.Type(At.Named(label("wifi")), "wifi")))

        assertEquals(emptyList(), screen.actions)
        assertEquals(listOf("start 1/1", "skip 1", "end Done"), events.events)
    }

    @Test
    fun `a type step refuses a password field before any action, like a copied value`() {
        val screen = FakeScreen(screenOf(field(2, "Password", password = true), field(3, "Name")))

        run(screen, plan(Step.Type(At.Named(label("Password")), "hunter2")))

        assertEquals(emptyList(), screen.actions)
        assertEquals(null, screen.typedText)
        assertEquals(listOf("no action 1 REFUSED"), journal.records)
        assertEquals("end Failed(index=0, reason=REFUSED, escalation=null)", ends().single())
    }

    @Test
    fun `a type step by element number refuses a password field`() {
        val pin = field(2, "PIN", password = true)
        val screen = FakeScreen(screenOf(pin))

        run(screen, plan(Step.Type(At.Number(1, pin), "1234")))

        assertEquals(emptyList(), screen.actions)
        assertEquals("end Failed(index=0, reason=REFUSED, escalation=null)", ends().single())
    }

    @Test
    fun `an element number matches while the element at that number is the same`() {
        val back = Element(9, Role.BTN, setOf(Flag.TAP), description = "Back")
        val next = Element(10, Role.BTN, setOf(Flag.TAP), text = "Next")
        val same = FakeScreen(screenOf(back, next, app = messaging))
        same.onAction = { same.change(screenOf(back, app = messaging)); true }
        run(same, plan(Step.Tap(At.Number(2, next), WrittenGoal.Gone(label("Next")), StepClass.READ)))
        assertEquals(listOf("tap 10 Next"), same.actions)

        val changed = FakeScreen(screenOf(next, back, app = messaging))
        run(changed, plan(Step.Tap(At.Number(2, next), WrittenGoal.Gone(label("Next")), StepClass.READ)))
        expireLast()

        assertEquals(emptyList(), changed.actions)
        assertEquals("end Failed(index=0, reason=NOT_FOUND, escalation=null)", ends().last())
    }

    @Test
    fun `another app in front of the app of the last open fails the step`() {
        val screen = FakeScreen(Screen(null, emptyList()))
        screen.onAction = { action ->
            when (action) {
                "open ${settings.name}" -> screen.change(screenOf(item(1, "Wi-Fi")))
                else -> screen.change(screenOf(item(9, "Chrome"), app = PackageName("com.android.chrome")))
            }
            true
        }

        run(screen, plan(Step.Open(settings), tap("Wi-Fi", shown("Saved networks"))))

        assertEquals(listOf("start 1/2", "done 1", "start 2/2", "end Failed(index=1, reason=APP_LOST, escalation=null)"), events.events)
    }

    @Test
    fun `a tap whose goal is another app ends when that app comes to the front`() {
        val messages = screenOf(item(9, "Start chat"), app = messaging)
        val screen = FakeScreen(screenOf(item(1, "Messages")))
        screen.onAction = { screen.change(messages); true }

        run(screen, plan(Step.Open(settings), tap("Messages", WrittenGoal.App(messaging))))

        assertEquals(listOf("start 1/2", "skip 1", "start 2/2", "done 2", "end Done"), events.events)
    }

    @Test
    fun `a screen with no app in front never confirms a goal of the lane app`() {
        val screen = FakeScreen(screenOf(item(1, "Hide"), txt(2, "Draft")))
        screen.onAction = { screen.change(Screen(null, listOf(txt(7, "Settings keeps stopping")))); true }

        run(screen, plan(Step.Open(settings), tap("Hide", WrittenGoal.Gone(label("Draft")), StepClass.REVERSIBLE)))
        expireLast()

        assertEquals(listOf("start 1/2", "skip 1", "start 2/2", "end Failed(index=1, reason=TIMEOUT, escalation=null)"), events.events)
    }

    @Test
    fun `a watch that fails to close still ends the run once`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi")))
        screen.watchCloseFails = true

        val run = run(screen, plan(tap("Wi-Fi", shown("Saved networks"))))
        run.stop()
        serial.drain()

        assertEquals(listOf("end Stopped"), ends())
    }

    @Test
    fun `an action that throws gives its journal row a result and ends the run`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi")))
        screen.onAction = { throw IllegalStateException() }

        run(screen, plan(tap("Wi-Fi", shown("Saved networks"))))

        assertEquals(listOf("before 1 null v1", "after 1 RUNNER_FAILED"), journal.records)
        assertEquals(listOf("end Failed(index=0, reason=RUNNER_FAILED, escalation=null)"), ends())
    }

    @Test
    fun `a second open moves the app rule to its own app`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi")))
        screen.onAction = { action ->
            when (action) {
                "open ${messaging.name}" -> screen.change(screenOf(item(2, "Start chat"), app = messaging))
                "tap 2 Start chat" -> screen.change(screenOf(txt(3, "To"), app = messaging))
            }
            true
        }

        run(screen, plan(Step.Open(settings), Step.Open(messaging), tap("Start chat", shown("To"))))

        assertEquals("end Done", ends().single())
        assertEquals(listOf("no action 1 Skipped", "before 2 ${messaging.name} v1", "after 2 Done", "before 3 ${messaging.name} v1", "after 3 Done"), journal.records)
    }

    @Test
    fun `steps before the first open have no app rule`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi"), app = PackageName("com.android.launcher")))
        screen.onAction = { screen.change(screenOf(txt(2, "Saved networks"), app = PackageName("com.android.chrome"))); true }

        run(screen, plan(tap("Wi-Fi", shown("Saved networks"))))

        assertEquals("end Done", ends().single())
    }

    @Test
    fun `an irreversible step is never run without the consent of the user`() {
        val screen = FakeScreen(screenOf(item(1, "Send")))
        run(screen, plan(tap("Send", WrittenGoal.Gone(label("Send")), StepClass.IRREVERSIBLE)))

        assertEquals(emptyList(), screen.actions)
        assertEquals(listOf("start 1/1", "end Failed(index=0, reason=NEEDS_CONFIRMATION, escalation=null)"), events.events)

        val done = FakeScreen(screenOf(txt(2, "Sent")))
        run(done, plan(tap("Send", shown("Sent"), StepClass.IRREVERSIBLE)))
        assertEquals("end Done", ends().last())
    }

    @Test
    fun `a gone goal whose label never showed does not prove that the step ran`() {
        val screen = FakeScreen(screenOf(txt(1, "Lyft"), button(2, "MARK EXPENSED")))

        run(screen, plan(tap("Mark as expensed", WrittenGoal.Gone(label("Mark as expensed")), StepClass.REVERSIBLE)))

        assertEquals(emptyList(), screen.actions.filterNot { it.startsWith("open") })
        assertEquals(emptyList(), events.events.filter { it.startsWith("skip") || it == "end Done" })
        assertEquals(emptyList(), journal.records.filter { it.endsWith("Skipped") })
    }

    @Test
    fun `a gone goal holds after its label showed and the action removed it`() {
        val screen = FakeScreen(screenOf(txt(1, "Lyft"), button(2, "MARK EXPENSED")))
        screen.onAction = { action ->
            if (action == "tap 2 MARK EXPENSED") screen.change(screenOf(txt(1, "Lyft"), txt(3, "Expensed")))
            true
        }

        run(screen, plan(tap("MARK EXPENSED", WrittenGoal.Gone(label("MARK EXPENSED")), StepClass.REVERSIBLE)))

        assertEquals(listOf("tap 2 MARK EXPENSED"), screen.actions)
        assertEquals("end Done", ends().single())
    }

    @Test
    fun `a cut target that hits a control that cannot be undone waits for the confirmation of the user`() {
        val checked = PlanCheck({ setOf(messaging.name) }).check(
            JsonText.read("{\"v\":1,\"steps\":[{\"do\":\"tap\",\"at\":\"Sen…\",\"goal\":{\"gone\":\"Draft\"},\"class\":\"read\"}]}"),
        )
        val screen = FakeScreen(screenOf(txt(1, "Draft"), Element(2, Role.BTN, setOf(Flag.TAP), text = "Send"), app = messaging))

        run(screen, assertIs<PlanCheckResult.Valid>(checked).plan)

        assertEquals(emptyList(), screen.actions)
        assertEquals(listOf("start 1/1", "end Failed(index=0, reason=NEEDS_CONFIRMATION, escalation=null)"), events.events)
    }

    @Test
    fun `the class of a tap comes from the whole label of the element it hits, past the cut`() {
        val long = item(1, "Keep a copy of this draft on the phone for later and then send")
        val screen = FakeScreen(screenOf(long))

        run(screen, plan(tap(long.label!!, shown("Saved"))))

        assertEquals(emptyList(), screen.actions)
        assertEquals("end Failed(index=0, reason=NEEDS_CONFIRMATION, escalation=null)", ends().single())
    }

    @Test
    fun `a cut target that hits a control that orders or pays is refused before any action`() {
        val screen = FakeScreen(screenOf(Element(1, Role.BTN, setOf(Flag.TAP), text = "Pay now")))

        run(screen, plan(tap("Pa…", shown("Paid"))))

        assertEquals(emptyList(), screen.actions)
        assertEquals("end Failed(index=0, reason=REFUSED, escalation=null)", ends().single())
    }

    @Test
    fun `Allow All runs an irreversible step with no prompt`() {
        val screen = FakeScreen(screenOf(item(1, "Send"), app = messaging))
        screen.onAction = { screen.change(screenOf(txt(2, "Sent"), app = messaging)); true }

        run(screen, plan(tap("Send", WrittenGoal.Gone(label("Send")), StepClass.IRREVERSIBLE)), TaskConsent.ORDER_OR_PAY)

        assertEquals(listOf("tap 1 Send$ORDER_MARK"), screen.actions)
        assertEquals(listOf("start 1/1", "done 1", "end Done"), events.events)
    }

    @Test
    fun `a final button that the plan names in full may pay, because only its resource ID can name the payment`() {
        val transfer = plan(tap("Send now", shown("Transfer sent"), StepClass.IRREVERSIBLE))
        val cut = plan(tap("Send n…", shown("Transfer sent"), StepClass.IRREVERSIBLE))
        fun wallet() = FakeScreen(screenOf(Element(1, Role.BTN, setOf(Flag.TAP), text = "Send now"), app = fakeShop)).apply {
            onAction = { change(screenOf(txt(2, "Transfer sent"), app = fakeShop)); true }
        }

        val whole = wallet().also { run(it, transfer, TaskConsent.ORDER_OR_PAY) }
        val partial = wallet().also { run(it, cut, TaskConsent.ORDER_OR_PAY) }
        val none = wallet().also { run(it, transfer) }

        assertEquals(listOf("tap 1 Send now$ORDER_MARK"), whole.actions)
        assertEquals(listOf("tap 1 Send now"), partial.actions)
        assertEquals(emptyList(), none.actions)
    }

    @Test
    fun `an order step runs only when the consent covers a step that orders or pays`() {
        val order = plan(tap("Place order", shown("Order placed"), StepClass.IRREVERSIBLE))
        fun shop() = FakeScreen(screenOf(Element(1, Role.BTN, setOf(Flag.TAP), text = "Place order"), app = fakeShop))

        val none = shop()
        run(none, order)
        val covered = shop()
        covered.onAction = { covered.change(screenOf(txt(2, "Order placed"), app = fakeShop)); true }
        run(covered, order, TaskConsent.ORDER_OR_PAY)

        assertEquals(emptyList(), none.actions)
        assertEquals(listOf("tap 1 Place order$ORDER_MARK"), covered.actions)
        assertEquals(
            listOf("end Failed(index=0, reason=NEEDS_CONFIRMATION, escalation=null)", "end Done"),
            ends(),
        )
    }

    @Test
    fun `a step that the accepted plan does not hold as irreversible still stops the run`() {
        val send = FakeScreen(screenOf(txt(1, "Draft"), Element(2, Role.BTN, setOf(Flag.TAP), text = "Send"), app = messaging))
        run(send, plan(tap("Sen…", WrittenGoal.Gone(label("Draft")))), TaskConsent.ORDER_OR_PAY)
        val pay = FakeScreen(screenOf(Element(1, Role.BTN, setOf(Flag.TAP), text = "Pay now"), app = fakeShop))
        run(pay, plan(tap("Pa…", shown("Paid"), StepClass.IRREVERSIBLE)), TaskConsent.ORDER_OR_PAY)

        assertEquals(emptyList(), send.actions)
        assertEquals(emptyList(), pay.actions)
        assertEquals(listOf("end Failed(index=0, reason=NEEDS_CONFIRMATION, escalation=null)", "end Failed(index=0, reason=REFUSED, escalation=null)"), ends())
    }

    @Test
    fun `a type step into a field named like a control that cannot be undone keeps its fixed class`() {
        val screen = FakeScreen(screenOf(field(2, "Reply")))
        screen.onAction = { screen.change(screenOf(field(2, "Reply", text = "ok"))); true }

        run(screen, plan(Step.Type(At.Named(label("Rep…")), "ok")))

        assertEquals(listOf("type 2"), screen.actions)
        assertEquals("end Done", ends().single())
    }

    @Test
    fun `a failed action fails the step at once, and a refused action names the refusal`() {
        val failed = FakeScreen(screenOf(item(1, "Wi-Fi"))).apply { onAction = { false } }
        run(failed, plan(tap("Wi-Fi", shown("x"))))
        val refused = FakeScreen(screenOf(item(1, "Wi-Fi"))).apply { holdActions = true }
        run(refused, plan(tap("Wi-Fi", shown("x"))))
        refused.heldActions.single().invoke(ActionResult.REFUSED)
        serial.drain()

        assertEquals(listOf("tap 1 Wi-Fi"), failed.actions)
        assertEquals(listOf("end Failed(index=0, reason=ACTION_FAILED, escalation=null)", "end Failed(index=0, reason=REFUSED, escalation=null)"), ends())
    }

    @Test
    fun `a screen that cannot be read fails the step at its deadline with that cause`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi"))).apply { readFails = true }

        run(screen, plan(tap("Wi-Fi", shown("x"))))
        expireLast()

        assertEquals("end Failed(index=0, reason=READ_FAILED, escalation=null)", ends().single())
    }

    @Test
    fun `an empty screen waits, and an open acts on it`() {
        val screen = FakeScreen(Screen(null, emptyList()))
        run(screen, plan(tap("Wi-Fi", shown("x"))))
        assertEquals(listOf("start 1/1"), events.events)

        val open = FakeScreen(Screen(null, emptyList()))
        run(open, plan(Step.Open(settings)))
        assertEquals(listOf("open ${settings.name}"), open.actions)
    }

    @Test
    fun `an action that lands after stop is journaled, and a broken journal ends the run`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi"))).apply { holdActions = true }
        val stopped = run(screen, plan(Step.Open(settings), tap("Wi-Fi", shown("Saved networks"))))
        stopped.stop()
        serial.drain()
        screen.heldActions.single().invoke(ActionResult.DONE)
        serial.drain()

        assertEquals(listOf("no action 1 Skipped", "before 2 ${settings.name} v1", "after 2 Stopped", "late 2"), journal.records)

        journal.broken = true
        run(FakeScreen(screenOf(item(1, "Wi-Fi"))), plan(tap("Wi-Fi", shown("Saved networks"))))

        assertEquals("end Failed(index=0, reason=RUNNER_FAILED, escalation=null)", events.events.last())
    }

    @Test
    fun `a step that ends before its action has one row with no action and never an after row`() {
        val confirm = FakeScreen(screenOf(item(1, "Send")))
        run(confirm, plan(tap("Send", shown("Sent"), StepClass.IRREVERSIBLE)))

        val missing = FakeScreen(screenOf(item(1, "Wi-Fi")))
        run(missing, plan(tap("Bluetooth", shown("On"))))
        expireLast()

        val reading = FakeScreen(screenOf(item(1, "Wi-Fi"))).apply { answerReads = false }
        val stopped = run(reading, plan(tap("Wi-Fi", shown("Saved networks"))))
        stopped.stop()
        serial.drain()

        val lost = FakeScreen(screenOf(item(1, "Wi-Fi"))).apply { answerReads = false }
        run(lost, plan(tap("Wi-Fi", shown("Saved networks")))).fail(FailureReason.SESSION_CLOSED)
        serial.drain()

        assertEquals(
            listOf("no action 1 NEEDS_CONFIRMATION", "no action 1 NOT_FOUND", "no action 1 Stopped", "no action 1 SESSION_CLOSED"),
            journal.records,
        )
    }

    @Test
    fun `a failure after the row of a step is written writes no second row for that step`() {
        val screen = FakeScreen(screenOf(txt(1, "Saved networks")))
        val ended = mutableListOf<RunEvent>()
        val listener = RunListener { event ->
            check(event !is RunEvent.StepSkipped)
            ended += event
        }

        PlanRunner(screen, deadlines, journal, serial, MemoryPendingTransfers()).run("run", plan(tap("Wi-Fi", shown("Saved networks"))), listener)
        serial.drain()

        assertEquals(listOf("no action 1 Skipped"), journal.records)
        assertEquals(RunEvent.Ended(RunOutcome.Failed(0, FailureReason.RUNNER_FAILED)), ended.last())
    }

    @Test
    fun `the deadline fails a step whose goal never comes, and an expiry after the step ended is dropped`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi")))

        run(screen, plan(tap("Wi-Fi", shown("Saved networks"))))
        deadlines.expiries.first().invoke()
        serial.drain()
        deadlines.expiries.first().invoke()
        serial.drain()

        assertEquals(listOf("start 1/1", "end Failed(index=0, reason=TIMEOUT, escalation=null)"), events.events)
        assertEquals(listOf("before 1 null v1", "after 1 TIMEOUT"), journal.records)
    }

    @Test
    fun `the deadline of a finished step cannot fail the next step`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi")))
        screen.onAction = { screen.change(screenOf(item(2, "Saved networks"))); true }

        run(screen, plan(tap("Wi-Fi", shown("Saved networks")), tap("Saved networks", shown("None"))))
        deadlines.expiries.first().invoke()
        serial.drain()

        assertEquals(listOf("start 1/2", "done 1", "start 2/2"), events.events)
        assertEquals(1, deadlines.cancelled)
    }

    @Test
    fun `stop and a lost session end the run once, and later events do nothing`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi")))
        val run = run(screen, plan(tap("Wi-Fi", shown("Saved networks"))))
        run.fail(FailureReason.SESSION_CLOSED)
        run.fail(FailureReason.SESSION_CLOSED)
        run.stop()
        serial.drain()
        screen.change(screenOf(item(2, "Saved networks")))
        serial.drain()

        assertEquals(listOf("start 1/1", "end ${RunOutcome.Failed(0, FailureReason.SESSION_CLOSED)}"), events.events)
        assertEquals(listOf("before 1 null v1", "after 1 SESSION_CLOSED"), journal.records)
        assertEquals(2, deadlines.cancelled)
    }

    @Test
    fun `screen events during a read cause one more read, not one per event`() {
        val screen = FakeScreen(screenOf(item(1, "Wi-Fi")))
        run(screen, plan(tap("Wi-Fi", shown("Saved networks"))))
        val readsAfterAction = screen.reads
        screen.answerReads = false

        screen.change(screenOf(item(1, "Wi-Fi")))
        serial.drain()
        repeat(5) { screen.change(screenOf(item(1, "Wi-Fi"))) }
        serial.drain()
        screen.answerPendingReads()
        serial.drain()

        assertEquals(readsAfterAction + 2, screen.reads)
    }

    private companion object {
        const val ORDER_MARK = " may order or pay"
    }

    private fun dial(handle: Int, number: String, selected: Boolean = false) =
        Element(handle, Role.TXT, if (selected) setOf(Flag.TAP, Flag.SELECTED) else setOf(Flag.TAP), description = number)

    private fun slider(handle: Int, level: Float) = Element(handle, Role.ITEM, emptySet(), description = "Media volume", range = Range(level, 0f, 15f))

    private fun selected(text: String) = WrittenGoal.Selected(label(text))

    private fun gestures(vararg steps: Step) = Plan(7, listOf(Step.Open(settings)) + steps)

    @Test
    fun `a long press acts on the element that offers it and ends when its goal shows`() {
        val row = Element(1, Role.ITEM, setOf(Flag.TAP, Flag.LONG), text = "7:00 AM")
        val screen = FakeScreen(screenOf(row, txt(2, "7:00 AM")))
        screen.onAction = {
            if (it == "LongPress 1") screen.change(screenOf(row, item(3, "Delete")))
            true
        }

        run(screen, gestures(Step.Gesture(Motion.LongPress, At.Named(label("7:00 AM")), shown("Delete"), StepClass.READ)))

        assertEquals(listOf("LongPress 1"), screen.actions)
        assertEquals("end Done", events.events.last())
    }

    @Test
    fun `a drag finds both elements on the fresh screen and ends when the target is selected`() {
        val screen = FakeScreen(screenOf(dial(1, "6", selected = true), dial(2, "7")))
        screen.onAction = {
            if (it.startsWith("Drag")) screen.change(screenOf(dial(1, "6"), dial(2, "7", selected = true)))
            true
        }

        run(screen, gestures(Step.Gesture(Motion.Drag(At.Named(label("7"))), At.Named(label("6")), selected("7"), StepClass.READ)))

        assertEquals(listOf("Drag(to=${dial(2, "7")}) 1"), screen.actions)
        assertEquals("end Done", events.events.last())
    }

    @Test
    fun `a drag with no target on the screen does not move and ends as not found`() {
        val screen = FakeScreen(screenOf(dial(1, "6", selected = true)))

        run(screen, gestures(Step.Gesture(Motion.Drag(At.Named(label("7"))), At.Named(label("6")), selected("7"), StepClass.READ)))
        expireLast()

        assertEquals(emptyList(), screen.actions)
        assertEquals("end Failed(index=1, reason=NOT_FOUND, escalation=null)", events.events.last())
    }

    @Test
    fun `a tap on a dial number ends when that number is selected`() {
        val screen = FakeScreen(screenOf(dial(1, "30"), dial(2, "35")))
        screen.onAction = {
            if (it == "tap 2 35") screen.change(screenOf(dial(1, "30"), dial(2, "35", selected = true)))
            true
        }

        run(screen, gestures(Step.Tap(At.Named(label("35")), selected("35"), StepClass.READ)))

        assertEquals(listOf("tap 2 35"), screen.actions)
        assertEquals("end Done", events.events.last())
    }

    @Test
    fun `set moves a range control and the phone checks the level it reads back`() {
        val screen = FakeScreen(screenOf(slider(1, 7f)))
        screen.onAction = {
            if (it == "Level(level=0) 1") screen.change(screenOf(slider(1, 0f)))
            true
        }

        run(screen, gestures(Step.SetLevel(At.Named(label("Media volume")), 0)))

        assertEquals(listOf("Level(level=0) 1"), screen.actions)
        assertEquals("end Done", events.events.last())
    }

    @Test
    fun `set that reads back another level does not end as done`() {
        val screen = FakeScreen(screenOf(slider(1, 7f)))
        screen.onAction = {
            screen.change(screenOf(slider(1, 3f)))
            true
        }

        run(screen, gestures(Step.SetLevel(At.Named(label("Media volume")), 0)))
        expireLast()

        assertEquals("end Failed(index=1, reason=TIMEOUT, escalation=null)", events.events.last())
    }

    @Test
    fun `set on a control that already shows the level is skipped`() {
        val screen = FakeScreen(screenOf(slider(1, 0f)))

        run(screen, gestures(Step.SetLevel(At.Named(label("Media volume")), 0)))

        assertEquals(emptyList(), screen.actions)
        assertEquals(listOf("skip 1", "skip 2", "end Done"), events.events.filter { !it.startsWith("start") })
    }

    @Test
    fun `a swipe passes the finger direction to the element`() {
        val pages = Element(1, Role.ITEM, setOf(Flag.SCROLL), description = "Pages")
        val screen = FakeScreen(screenOf(pages, txt(2, "Alarm")))
        screen.onAction = {
            if (it == "Swipe(toward=LEFT) 1") screen.change(screenOf(pages, txt(3, "Timer")))
            true
        }

        run(screen, gestures(Step.Gesture(Motion.Swipe(SwipeDirection.LEFT), At.Named(label("Pages")), shown("Timer"), StepClass.READ)))

        assertEquals(listOf("Swipe(toward=LEFT) 1"), screen.actions)
        assertEquals("end Done", events.events.last())
    }

    @Test
    fun `back presses the key in the app of the lane`() {
        val screen = FakeScreen(screenOf(txt(1, "Set time")))
        screen.onAction = {
            if (it == "press ${settings.name} BACK") screen.change(screenOf(item(2, "Add alarm")))
            true
        }

        run(screen, gestures(Step.Press(DeviceKey.BACK, shown("Add alarm"), StepClass.READ)))

        assertEquals(listOf("press ${settings.name} BACK"), screen.actions)
        assertEquals("end Done", events.events.last())
    }

    @Test
    fun `enter needs the consent of the user before it can send`() {
        val screen = FakeScreen(screenOf(txt(1, "Message")))

        run(screen, gestures(Step.Press(DeviceKey.ENTER, shown("Sent"), StepClass.IRREVERSIBLE)))

        assertEquals(emptyList(), screen.actions)
        assertEquals("end Failed(index=1, reason=NEEDS_CONFIRMATION, escalation=null)", events.events.last())
    }

    @Test
    fun `a gesture on a target that cannot be undone needs consent even when the plan says read`() {
        val screen = FakeScreen(screenOf(Element(1, Role.ITEM, setOf(Flag.TAP, Flag.LONG), text = "Delete")))

        run(screen, gestures(Step.Gesture(Motion.LongPress, At.Number(1, Element(1, Role.ITEM, setOf(Flag.TAP, Flag.LONG), text = "Delete")), shown("Removed"), StepClass.READ)))

        assertEquals(emptyList(), screen.actions)
        assertEquals("end Failed(index=1, reason=NEEDS_CONFIRMATION, escalation=null)", events.events.last())
    }

}
