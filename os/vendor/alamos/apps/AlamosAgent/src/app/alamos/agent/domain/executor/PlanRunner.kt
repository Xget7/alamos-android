package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Cause
import app.alamos.agent.domain.command.ClassRule
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Limits
import app.alamos.agent.domain.command.Motion
import app.alamos.agent.domain.command.MatchSide
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.OrderOrPay
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanCheck
import app.alamos.agent.domain.command.RepairCheckResult
import app.alamos.agent.domain.command.ResultKind
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.ScreenBlock
import app.alamos.agent.domain.command.ScrollDirection
import app.alamos.agent.domain.command.ScreenName
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.TypeRule
import app.alamos.agent.domain.command.Verb
import app.alamos.agent.domain.command.WrittenGoal
import app.alamos.agent.domain.function.FunctionCall
import app.alamos.agent.domain.function.FunctionCaller
import app.alamos.agent.domain.function.FunctionName
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.agent.domain.command.DeviceKey
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

internal class PlanRunner(
    private val screens: HiddenScreens,
    private val deadlines: Deadlines,
    private val journal: Journal,
    private val serial: Executor,
    private val transfers: PendingTransfers,
    private val nanoTime: () -> Long = System::nanoTime,
    private val traceLine: ((String) -> Unit)? = null,
    private val today: () -> Day = Day::today,
    private val codeSince: (Long) -> String? = { null },
    private val screenDecision: ScreenDecision? = null,
    private val functions: FunctionCaller = FunctionCaller { _, done ->
        done(FunctionOutcome.Unavailable)
        AutoCloseable {}
    },
    private val attachments: ReceiptAttachments = NoReceiptAttachments,
    private val stepRepair: StepRepair? = null,
) {
    constructor(
        screen: HiddenScreen,
        deadlines: Deadlines,
        journal: Journal,
        serial: Executor,
        transfers: PendingTransfers,
        nanoTime: () -> Long = System::nanoTime,
        traceLine: ((String) -> Unit)? = null,
        codeSince: (Long) -> String? = { null },
    ) : this(HiddenScreens { screen }, deadlines, journal, serial, transfers, nanoTime, traceLine, Day::today, codeSince)

    fun run(runId: String, plan: Plan, listener: RunListener): PlanRun = run(runId, plan, plan.task, listener)

    fun run(runId: String, plan: Plan, userGoal: String?, listener: RunListener, consent: TaskConsent = TaskConsent.NONE): PlanRun {
        val run = PlanState(runId, plan, userGoal, listener, consent)
        run.post(run::start)
        return object : PlanRun {
            override fun stop() = run.post(run::stop)

            override fun fail(reason: FailureReason) = run.post { run.lose(reason) }

            override fun pause(ready: (Boolean) -> Unit) = run.post { ready(run.pause()) }
        }
    }

    fun browse(plan: Plan, done: (String?) -> Unit): Deadline =
        BrowseRead(screens.screen(plan.screens.single()), plan.apps.single(),
            plan.browse == app.alamos.agent.domain.command.Browse.COMPARE, deadlines, serial, done).start()

    fun readFinal(plan: Plan, step: Int? = null, done: (Screen?) -> Unit): Deadline {
        val completed = AtomicBoolean()
        val deadline = deadlines.forFinalRead {
            if (completed.compareAndSet(false, true)) done(null)
        }
        fun answer(snapshot: Screen?) {
            if (completed.compareAndSet(false, true)) {
                deadline.cancel()
                done(if (deadline.expired()) null else snapshot)
            }
        }
        try {
            val last = step?.let { plan.graph.nodes.getOrNull(it)?.screen } ?: plan.graph.nodes.lastOrNull { it.screen != null }?.screen
            if (last == null) answer(null) else screens.screen(last).read(done = ::answer)
        } catch (_: RuntimeException) {
            answer(null)
        }
        return Deadline {
            completed.set(true)
            deadline.cancel()
        }
    }

    /** Gives the app of a run that ended to the user. The plan ends with `show`, and the run did not get to it. */
    fun handOver(plan: Plan, done: (Boolean) -> Unit) {
        val screen = plan.graph.nodes.last().screen ?: return done(false)
        screens.screen(screen).show { done(it == ActionResult.DONE) }
    }

    private enum class Phase { CHECKING, ACTING, WAITING, REPAIRING }

    private enum class Attempt { PLANNED, REPAIR, RETRY, OPEN_ROW, EXPLORE, GO_BACK }

    private enum class Row { NONE, BEFORE, CLOSED }

    private sealed interface Output {
        class Value(val app: PackageName?, val text: String) : Output

        class Rows(val rows: List<ListedRecord>) : Output

        class Images(val images: List<ListedRecord>) : Output

        class Pairs(val pairs: List<MatchedPair>) : Output
    }

    private class ImageText(val image: Element, val record: ListedRecord, val lines: List<String>)

    private class Peek(val pairs: Int, val row: Label) {
        var list: ScreenBlock? = null
        private val screens = mutableListOf<PreviewScreen>()
        private var move: PreviewMove? = null
        private var forward = 0
        var backs = 0

        fun moved(next: PreviewMove) {
            if (forward == 0) list?.let { screens += PreviewScreen(null, it.text) }
            forward++
            move = next
        }

        fun see(block: ScreenBlock) {
            screens += PreviewScreen(move ?: return, block.text)
            move = null
        }

        fun mayPress() = backs < forward + Preview.EXTRA_BACK_PRESSES

        fun result(listShown: Boolean) = Preview(pairs, screens.toList(), listShown)
    }

    private inner class PlanState(
        private val runId: String,
        private val plan: Plan,
        private val userGoal: String?,
        private val listener: RunListener,
        private val consent: TaskConsent,
    ) {
        private val nodes = plan.graph.nodes
        private val needs = plan.steps.indices.map(plan.graph::dependencies)
        private val laneApps = plan.steps.indices.map(plan::laneApp)
        private val voiceCall = plan.steps.indices.mapNotNull { WhatsAppCall.from(plan.steps, it) }.singleOrNull()?.takeIf { call ->
            (call.reach..call.confirm).all { laneApps[it]?.name == "com.whatsapp" && nodes[it].screen == nodes[call.reach].screen }
        }
        private var voiceDispatched = false
        private var verifiedDialog: Screen? = null
        private val showFrames = Step.WaitCode !in plan.steps
        private val loopStart = plan.steps.indexOf(Step.EachMatch) + 1
        private val loopLength = plan.steps.size - loopStart
        private val startedAt = System.currentTimeMillis()
        private val startedNanos = nanoTime()
        private val lanes = LinkedHashMap<ScreenName, Lane>()
        private val results = HashMap<Int, Output>()
        private val done = BooleanArray(plan.steps.size)
        private val running = LinkedHashMap<Int, ActiveStep>()
        private val slots = ImageSlots()
        private val pendingSince = LongArray(plan.steps.size) { startedNanos }
        private var releasedBy: Int? = null
        private var pairs = emptyList<MatchedPair>()
        private var turn = 0
        private var advancing = false
        private var advanceAgain = false
        private var finished = false
        private var alreadyDispatched = emptySet<Int>()
        private var resumed = false
        private var earlierAttachments = emptyList<AttachmentRecord>()
        private var earlierTurns = emptyMap<Int, ReceiptAttachment>()
        private val startedTurns = HashSet<Int>()
        private val reconciledSteps = HashSet<Int>()
        private val retryAllowed = HashSet<Int>()
        private var detailField: String? = null
        private var turnList: Pair<Int, Screen>? = null
        private val detailControls = HashMap<Int, ReceiptDetailControl>()
        private val confirmedPickerTargets = HashMap<Int, PickerChoice>()
        private val tried = HashMap<Int, MutableList<RepairTry>>()
        private val supervisedSteps = mutableSetOf<Int>()
        private val searches = plan.steps.mapIndexed { i, step ->
            val goal = (step as? Step.Reach)?.goal as? WrittenGoal.Shown
            if (nodes[i].id == "app_search" && goal != null && step.stepClass == StepClass.REVERSIBLE &&
                i == 1 && plan.steps.first() is Step.Open && (plan.steps.size == 2 ||
                    plan.steps.size == 3 && plan.steps.last() == Step.Show)) AppSearch(goal.label.text) else null
        }
        private val discardedFrames = mutableMapOf<Int, Int>()
        private val repairsAsked = HashMap<Int, Int>()
        private val goneLabelsSeen = HashMap<Int, MutableSet<String>>()
        private var runRepairsAsked = 0
        private var peek: Peek? = null

        fun post(block: () -> Unit) = serial.execute {
            try {
                block()
            } catch (_: RuntimeException) {
                if (!finished) broke()
            }
        }

        private fun broke() {
            val first = firstRunning()
            running.values.toList().forEach { runCatching { it.recordFailure() } }
            end(RunOutcome.Failed(first?.index ?: 0, FailureReason.RUNNER_FAILED))
        }

        fun start() {
            if (finished) return
            alreadyDispatched = journal.dispatched(runId)
            if (plan.canReconcileReceipts) {
                earlierAttachments = attachments.recorded(runId)
                earlierTurns = attachments.turns(runId)
            }
            resumed = alreadyDispatched.isNotEmpty() || earlierTurns.isNotEmpty() || earlierAttachments.isNotEmpty()
            if (plan.canResume) transfers.save(runId, plan)
            plan.screens.forEach { name ->
                val screen = screens.screen(name)
                check(lanes.values.none { it.screen === screen })
                lanes[name] = Lane(name, screen).also { it.open() }
            }
            advance()
        }

        fun pause(): Boolean {
            if (finished || running.isEmpty()) return false
            runCatching { release() }
            return true
        }

        fun stop() {
            if (finished) return
            halt(null)
            end(RunOutcome.Stopped)
        }

        fun lose(reason: FailureReason) {
            if (finished) return
            val first = firstRunning()
            first?.close(StepResult.Failed(reason))
            halt(first)
            end(RunOutcome.Failed(first?.index ?: 0, reason))
        }

        private fun firstRunning() = running.values.minByOrNull { it.index }

        private fun halt(except: ActiveStep?) {
            running.values.toList().forEach { if (it !== except) it.close(StepResult.Stopped) }
        }

        private fun advance() {
            if (advancing) {
                advanceAgain = true
                return
            }
            advancing = true
            try {
                do {
                    advanceAgain = false
                    startReady()
                } while (advanceAgain && !finished)
            } finally {
                advancing = false
            }
            if (finished || running.isNotEmpty()) return
            end(if (done.all { it }) RunOutcome.Done else RunOutcome.Failed(done.indexOf(false), FailureReason.RUNNER_FAILED))
        }

        private fun startReady() {
            for (index in plan.steps.indices) {
                if (finished) return
                if (done[index] || index in running || needs[index].any { !done[it] }) continue
                val lane = nodes[index].screen?.let(lanes::getValue)
                if (lane?.active != null) continue
                val current = ActiveStep(index, written(plan.steps[index]), lane)
                running[index] = current
                lane?.active = current
                current.start()
            }
        }

        private fun completed(step: ActiveStep) {
            detailControls.remove(step.entry.number)
            confirmedPickerTargets.remove(step.entry.number)
            step.close()
            running.remove(step.index)
            if (step.lane?.active === step) step.lane.active = null
            done[step.index] = true
            releasedBy = step.entry.number
            if (loopStart > 0) {
                if (step.index == loopStart - 1 && pairs.isEmpty()) {
                    done.fill(true, loopStart, plan.steps.size)
                } else if (step.index == plan.steps.lastIndex && turn + 1 < pairs.size) {
                    turn++
                    done.fill(false, loopStart, plan.steps.size)
                    pendingSince.fill(nanoTime(), loopStart, plan.steps.size)
                    (loopStart until plan.steps.size).forEach(::newTurnBudgets)
                }
            }
            advance()
        }

        private fun replace(old: ActiveStep, next: ActiveStep) {
            old.close()
            running[next.index] = next
            next.lane?.active = next
            next.start()
        }

        private fun newTurnBudgets(index: Int) {
            tried.remove(index)
            repairsAsked.remove(index)
            supervisedSteps.remove(index)
            discardedFrames.remove(index)
        }

        private fun pictures(): List<Label> = results.values.filterIsInstance<Output.Images>().flatMap { it.images }.map { it.label }

        private fun rows(): List<Label> = results.values.filterIsInstance<Output.Rows>().flatMap { it.rows }.map { it.label }

        private fun repairable(index: Int): Boolean = index >= loopStart && !resumed && !plan.canRecoverTransfer && showFrames &&
            laneApps[index] != null && nodes[index].screen != null && when (plan.steps[index]) {
                is Step.Tap, is Step.Type, is Step.Gesture, is Step.SetLevel, is Step.Press, is Step.Scroll,
                is Step.ReadValue, is Step.TypeValue, is Step.Reach -> true
                else -> false
            }

        private fun reaches(index: Int): Boolean = plan.steps[index] is Step.Reach

        private fun peeks(index: Int): Boolean = peek != null && plan.steps[index] == Step.Peek

        private fun ceiling(index: Int): StepClass = if (reaches(index)) plan.steps[index].stepClass else minOf(
            StepClass.REVERSIBLE,
            plan.steps.indices.filter { nodes[it].screen == nodes[index].screen }.maxOf { plan.steps[it].stepClass },
        )

        private fun repairBudget(index: Int): Int = if (reaches(index)) StepRepair.REACH_PER_STEP else StepRepair.PER_STEP

        private fun written(step: Step): Step = when (step) {
            is Step.TapMatch -> pairs[turn].let { step.on(if (step.side == MatchSide.ROW) it.row.label else it.image.label) }
            else -> step
        }

        private fun number(index: Int) = index + 1 + if (index >= loopStart) turn * loopLength else 0

        private fun attachesReceipt(index: Int): Boolean {
            val step = plan.steps[index]
            return loopStart > 0 && index >= loopStart && step is Step.TapMatch && step.side == MatchSide.IMAGE
        }

        private fun attachment(pair: MatchedPair) = ReceiptAttachment(runId, pair.row.label.text, pair.image.label.text)

        private fun earlierAttachment(pair: MatchedPair): AttachmentRecord? =
            earlierAttachments.filter { it.attachment.names(pair) }.singleOrNull()

        private fun ReceiptAttachment.names(pair: MatchedPair) = receipt == pair.image.label.text &&
            ReceiptText.amounts(transaction) == pair.row.amounts && ReceiptText.days(transaction) == pair.row.days &&
            ReceiptText.merchant(transaction).let { it.isNotEmpty() && it.equals(ReceiptText.merchant(pair.row.label.text), true) }

        private fun dispatchedTurns() = if (loopLength == 0) emptySet()
            else alreadyDispatched.filter { it > loopStart }.mapTo(HashSet()) { (it - loopStart - 1) / loopLength }

        private fun turnsKeepTheirPairs() = dispatchedTurns().all { done ->
            val pair = pairs.getOrNull(done) ?: return@all false
            earlierTurns[done]?.names(pair) == true
        }

        private fun startTurn() {
            if (!plan.canReconcileReceipts || loopStart == 0 || !startedTurns.add(turn)) return
            attachments.started(turn, attachment(pairs[turn]))
        }

        private fun end(outcome: RunOutcome) {
            try {
                try {
                    transfers.clear(runId)
                } finally {
                    if (plan.canReconcileReceipts) attachments.clear(runId)
                }
            } finally {
                try {
                    release()
                } finally {
                    listener.onEvent(RunEvent.Ended(outcome))
                }
            }
        }

        private fun release() {
            finished = true
            results.clear()
            pairs = emptyList()
            val open = running.values.toList()
            running.clear()
            var failure: RuntimeException? = null
            open.forEach { step ->
                try {
                    step.close()
                } catch (e: RuntimeException) {
                    failure = failure ?: e
                }
            }
            lanes.values.forEach { lane ->
                try {
                    lane.close()
                } catch (e: RuntimeException) {
                    failure = failure ?: e
                }
            }
            failure?.let { throw it }
        }

        private inner class Lane(name: ScreenName, val screen: HiddenScreen) {
            var active: ActiveStep? = null
            var pendingRead: Any? = null
            var seen: Screen? = null
            private val changeQueued = AtomicBoolean()
            private var watch: Watch? = null
            private val trace = traceLine?.let {
                StepTrace(JournalStep(runId, plan.version, 0, null, name), TraceText.NONE, nanoTime, it)
            }
            private var span: Int? = null

            fun open() {
                span = trace?.start(TraceText.LANE)
                watch = screen.watch { event ->
                    if (event.source != null || changeQueued.compareAndSet(false, true)) post {
                        if (event.source == null) changeQueued.set(false)
                        active?.changed(event)
                    }
                }
            }

            fun close() {
                active = null
                trace?.finish(span, TraceText.CLOSED, screen.display?.let(TraceText::display).orEmpty())
                watch?.close()
                watch = null
            }
        }

        private inner class ActiveStep(
            val index: Int, val step: Step, val lane: Lane?, val attempt: Attempt = Attempt.PLANNED,
            private val approvedScreen: Screen? = null,
        ) {
            private var initialContext: List<Element>? = null
            val entry = JournalStep(runId, plan.version, number(index), laneApps[index], nodes[index].screen, nodes[index].id)
            private val isActive get() = !finished && running[index] === this
            private val screen: HiddenScreen get() = checkNotNull(lane).screen
            private var imageRead: ImageRead? = null
            private var phase = Phase.CHECKING
            private var row = Row.NONE
            private var blocked: FailureReason? = null
            private var acted: Element? = null
            private var continued = false
            private var acting: JournalStep? = null
            private var readAgain = false
            private var observation = 0L
            private var checkedObservation = -1L
            private var mismatchedObservation = -1L
            private var deadline: ScheduledDeadline? = null
            private var recheck: Deadline? = null
            private var imageCheck: Deadline? = null
            private var calling: AutoCloseable? = null
            private var recoveryReads = 0
            private var afterActionReads = 0
            private var targetImage: ByteArray? = null
            private var goalHeldBefore = false
            private var recoveryDeadline: ScheduledDeadline? = null
            private val navigatedScreens = linkedSetOf<String>()
            private var readTargetVisible = false
            private var picker: PickerTransition? = null
            private var matchedRowDispatched = false
            private val nextPairRow = (plan.steps[index] as? Step.TapMatch)?.takeIf {
                screenDecision != null && turn > 0 && it.side == MatchSide.ROW &&
                    it.stepClass == StepClass.READ && it.goal is WrittenGoal.Shown
            }?.let { pairs[turn].row }
            private val attachIndex = (plan.steps[index] as? Step.TapMatch)?.takeIf { it.side == MatchSide.ROW && index >= loopStart && loopStart > 0 }
                ?.let { (index + 1 until plan.steps.size).firstOrNull(::attachesReceipt) }
            private val reconciling = attachIndex?.let { earlierAttachment(pairs[turn]) }
            private var decisionCount = 0
            private var decisionFrame: Deadline? = null
            private var decision: Decision? = null
            private var repair: RepairRequest? = null
            private var looking: DecisionCall? = null
            private var pressedFrom: String? = null
            private val navigated get() = navigatedScreens.isNotEmpty()
            private val nextRead by lazy {
                (index + 1 until nodes.size).takeIf { attempt != Attempt.REPAIR }?.firstOrNull { nodes[it].screen == entry.screen }
                    ?.takeIf { ReadNavigation.supported(plan.steps[it]) }
            }
            private val metrics = StepMeasurements(nanoTime, startedNanos)
            private val trace = traceLine?.let { StepTrace(entry, step.verb.name, nanoTime, it) }
            private var stepAttempt: Int? = null
            private var verifyAttempt: Int? = null
            private var retryAttempt: Int? = null

            fun start() {
                trace?.run {
                    finish(start(TraceText.DEPENDENCY_WAIT, TraceText.releasedBy(releasedBy), pendingSince[index]), TraceText.READY)
                    stepAttempt = start(TraceText.STEP, lane?.screen?.display?.let(TraceText::display).orEmpty())
                }
                if (attempt == Attempt.PLANNED) {
                    goneLabelsSeen.remove(index)
                    listener.onEvent(RunEvent.StepStarted(index, plan.steps.size, step))
                }
                if (reconciledSteps.remove(index)) return succeed(StepResult.Reconciled)
                if (step == Step.EachMatch) {
                    pairs = input<Output.Pairs>(ResultKind.PAIRS)?.pairs.orEmpty()
                    if (plan.canReconcileReceipts && !turnsKeepTheirPairs()) return fail(FailureReason.EFFECT_UNKNOWN)
                    return succeed(StepResult.Done)
                }
                if (step == Step.Match) return match()
                if (step == Step.Peek) return if (attempt == Attempt.EXPLORE) explore() else peek()
                deadline = deadlines.forStep(step.verb) { post {
                    if (recoveryDeadline?.expired() != false) expired()
                } }
                when (step) {
                    is Step.Call -> call(step)
                    Step.WaitCode -> waitForCode()
                    Step.Show -> show()
                    else -> read()
                }
            }

            fun close() {
                trace?.close()
                stopWork()
            }

            fun close(result: StepResult) {
                if (row != Row.CLOSED) record(result)
            }

            private fun stopWork() {
                repair?.cancel()
                repair = null
                looking?.cancel()
                looking = null
                recoveryDeadline?.cancel()
                decisionFrame?.cancel()
                decision?.cancel()
                decision = null
                try {
                    try {
                        imageRead?.cancel()
                    } finally {
                        try {
                            imageCheck?.cancel()
                        } finally {
                            calling?.close()
                        }
                    }
                } finally {
                    try {
                        recheck?.cancel()
                    } finally {
                        deadline?.cancel()
                    }
                }
            }

            fun recordFailure() {
                if (row != Row.CLOSED) record(StepResult.Failed(FailureReason.RUNNER_FAILED))
            }

            fun changed(event: ScreenEvent) {
                if (step == Step.WaitCode || phase == Phase.REPAIRING || !acceptEvidence()) return
                observation++
                if (phase != Phase.ACTING && decision == null) read()
            }

            private inline fun <reified T : Output> input(kind: ResultKind): T? =
                nodes[index].inputs[kind]?.let { results[it] as? T }

            private fun match() {
                val rows = input<Output.Rows>(ResultKind.ROWS)?.rows.orEmpty()
                val join = trace?.start(TraceText.JOIN)
                val images = input<Output.Images>(ResultKind.IMAGES)?.images.orEmpty()
                val found = ReceiptMatch.pairs(rows, images, today())
                trace?.finish(join, TraceText.MATCHED, TraceText.joined(rows.size, images.size, found.size))
                results[index] = Output.Pairs(found)
                listener.onEvent(RunEvent.Matched(MatchCount(rows.size, found.size)))
                succeed(StepResult.Done)
            }

            private fun read() {
                if (phase == Phase.REPAIRING) return
                val lane = checkNotNull(lane)
                if (lane.pendingRead != null) {
                    readAgain = true
                    return
                }
                val request = Any()
                lane.pendingRead = request
                val readAttempt = trace?.start(TraceText.TREE_READ)
                val start = metrics.startRead()
                val app = if (step is Step.Scroll) laneApps[index] else null
                lane.screen.read(app) { result -> post {
                    trace?.finish(readAttempt, if (result == null) TraceText.EMPTY else TraceText.OBSERVED)
                    if (lane.pendingRead !== request) return@post
                    lane.pendingRead = null
                    if (result != null && !result.empty) lane.seen = result
                    if (acceptEvidence()) {
                        metrics.finishRead(start)
                        handle(result)
                    }
                    lane.active?.resumeRead()
                    val retryRead = phase == Phase.CHECKING && result == null
                    if (isActive && lane.pendingRead == null && recheck == null) {
                        if (retryRead) scheduleRecheck(++recoveryReads)
                        // A transition can hide the window past the first check without another event.
                        if (phase == Phase.WAITING && (afterActionReads == 0 ||
                                (afterActionReads == 1 && (result == null || result.empty)))) {
                            scheduleRecheck(++afterActionReads)
                        }
                    }
                } }
            }

            fun resumeRead() {
                if (readAgain && lane?.pendingRead == null) {
                    readAgain = false
                    read()
                }
            }

            private fun scheduleRecheck(attempt: Int) {
                if (recheck != null) return
                val retry = trace?.start(TraceText.RETRY_WAIT)
                retryAttempt = retry
                recheck = deadlines.recoverRead(attempt) {
                    post {
                        trace?.finish(retry, TraceText.FIRED)
                        if (!isActive) return@post
                        recheck = null
                        if (lane?.pendingRead == null && phase != Phase.ACTING) read()
                    }
                }
                if (recheck == null) trace?.finish(retry, TraceText.EXHAUSTED)
            }

            private fun handle(result: Screen?) {
                if (phase == Phase.ACTING || decision != null) return
                if (result == null) {
                    blocked = FailureReason.READ_FAILED
                    return
                }
                if (result.empty) {
                    if (phase == Phase.CHECKING && step is Step.Open) act(result)
                    return
                }
                if (result.app == null && laneApps[index] != null && step.goal !is WrittenGoal.App) return
                if (attempt == Attempt.GO_BACK) return goBack(result)
                if (appLost(result)) return fail(FailureReason.APP_LOST)
                if (attempt == Attempt.OPEN_ROW) return openRow(result)
                if (phase == Phase.CHECKING && step is Step.Tap && step.stepClass == StepClass.IRREVERSIBLE) {
                    if (approvedScreen != null && (result != approvedScreen || goalHolds(result))) return giveUp(FailureReason.EFFECT_UNKNOWN)
                    if (initialContext == null) initialContext = context(result, step)
                }
                val call = voiceCall
                if (call != null && index in call.reach..call.confirm && result.app?.name == "com.whatsapp" &&
                    handleVoiceCall(call, result)) return
                // A package can appear before the window has any controls. Wait for the next screen event.
                if (step is Step.Reach && result.listed.isEmpty()) return
                if (step is Step.Reach && searches[index] != null) {
                    return search(result, checkNotNull(searches[index]), step)
                }
                when (step) {
                    is Step.ReadValue -> return readValue(result, step)
                    Step.ReadRows -> return readRows(result)
                    Step.ReadImages -> return readImages(result)
                    else -> Unit
                }
                if (phase == Phase.CHECKING && attachIndex != null) turnList = turn to result
                nextPairRow?.let { row ->
                    if (!matchedRowDispatched) {
                        val exact = result.listed.singleOrNull { it.fullLabel == row.label.text }
                        if (exact != null && row in ReceiptMatch.rows(result)) {
                            act(result)
                        } else {
                            blocked = FailureReason.NOT_FOUND
                            decideRead(result, index)
                        }
                        return
                    }
                }
                if (navigated && step is Step.Tap && nextPairRow == null) {
                    val readIndex = checkNotNull(nextRead)
                    if (ReadNavigation.ready(result, plan.steps[readIndex])) succeed(StepResult.Done)
                    else decideRead(result, readIndex)
                    return
                }
                if (phase == Phase.WAITING && attachIndex != null) {
                    if (reconciling != null) return reconcile(result, reconciling)
                    if (reached(result)) detailField = AttachmentEvidence.before(result, attachControl().orEmpty(), pairs[turn])?.field
                }
                if (phase == Phase.CHECKING && detailControls[entry.number]?.detail?.let { it != result } == true)
                    return fail(FailureReason.NOT_FOUND)
                val selected = confirmedPickerTargets[entry.number]
                if (selected?.attachment != null) {
                    if (phase == Phase.WAITING) {
                        if (selected.attachment.confirms(result)) succeed(StepResult.Done)
                    } else {
                        val target = result.listed.singleOrNull { it.fullLabel.equals(selected.element.fullLabel, true) }
                        if (target != selected.element) return fail(FailureReason.EFFECT_UNKNOWN)
                        act(result)
                    }
                    return
                }
                val reached = reached(result)
                if (phase == Phase.WAITING) {
                    if (reached) succeed(StepResult.Done)
                    else if (!confirmDetail(result) && !confirmPicker(result) && step !is Step.Scroll) checkImage(result)
                    return
                }
                selected?.element?.let { target ->
                    val exact = result.listed.singleOrNull { it.fullLabel.equals(target.fullLabel, true) }
                    if (exact != target || reached) return fail(FailureReason.EFFECT_UNKNOWN)
                }
                if (reached && attempt == Attempt.REPAIR) goalHeldBefore = true
                else if (reached) return succeed(when {
                    doneEarlier() -> StepResult.Reconciled
                    attempt == Attempt.RETRY -> StepResult.Done
                    else -> StepResult.Skipped
                })
                if (attempt == Attempt.REPAIR && reaches(index) && step is Step.Tap && step.stepClass != StepClass.IRREVERSIBLE &&
                    step.goal != plan.steps[index].goal) return act(result)
                if (goalHeldBefore || step is Step.Scroll || !needsImage(result) || mismatchedObservation == observation) act(result)
                else checkImage(result)
            }

            private fun handleVoiceCall(call: WhatsAppCall, current: Screen): Boolean {
                if (current.elements.any(Element::password)) {
                    fail(FailureReason.REFUSED)
                    return true
                }
                if (index == call.reach) {
                    if (call.inChat(current)) {
                        succeed(if (phase == Phase.WAITING) StepResult.Done else StepResult.Skipped)
                        return true
                    }
                    if (step !is Step.Reach) return false
                    if (phase == Phase.WAITING || current.listed.isEmpty()) return true
                    val rows = call.rows(current)
                    if (rows.size > 1) {
                        giveUp(FailureReason.SEVERAL_FOUND)
                        return true
                    }
                    val row = rows.singleOrNull() ?: return false
                    val action = Step.Tap(At.Number(current.listed.indexOf(row) + 1, row), step.goal, StepClass.READ)
                    dispatch(action) { done -> screen.tap(row, false, done) }
                    return true
                }
                if (!consent.coversIrreversible) {
                    fail(FailureReason.NEEDS_CONFIRMATION)
                    return true
                }
                if (phase == Phase.WAITING) {
                    if (index == call.voice && call.confirmation(current)) {
                        verifiedDialog = current
                        succeed(StepResult.Done)
                    } else if (index == call.confirm && call.dialing(current)) succeed(StepResult.Done)
                    else if (index == call.confirm && !continued && call.microphonePrompt(current)) {
                        val button = call.button(current, "Continue") ?: return true
                        continued = true
                        phase = Phase.ACTING
                        screen.continueMicrophone(button) { result -> post {
                            if (!acceptEvidence()) return@post
                            if (result != ActionResult.DONE) return@post fail(FailureReason.SYSTEM_REQUEST)
                            phase = Phase.WAITING
                            afterActionReads = 0
                            read()
                        } }
                    }
                    return true
                }
                if (entry.number in alreadyDispatched) {
                    fail(FailureReason.EFFECT_UNKNOWN)
                    return true
                }
                val button = if (index == call.voice) {
                    if (!call.inChat(current)) return true
                    call.button(current, "Voice call")
                } else {
                    if (!voiceDispatched || !call.confirmation(current)) return true
                    // Some versions expose the confirmation as a list item. Ask once, without waiting for a button.
                    if (approvedScreen != null) call.confirmControl(current)
                    else call.button(current, "Call") ?: run {
                        fail(FailureReason.NOT_FOUND)
                        return true
                    }
                } ?: return true
                if (index == call.voice) voiceDispatched = true
                dispatch(step) { done -> screen.tap(button, false, done) }
                return true
            }

            private fun search(current: Screen, search: AppSearch, target: Step.Reach) {
                val app = laneApps[index] ?: return giveUp(FailureReason.APP_LOST)
                if (current.app != app || current.elements.any(Element::password)) return giveUp(FailureReason.REFUSED)
                if (search.results(current)) {
                    journal.observe(entry, "query_and_result_controls", nodes = current.listed.size)
                    return succeed(StepResult.Done)
                }
                if (search.submitted) return
                if (entry.number in alreadyDispatched) return giveUp(FailureReason.EFFECT_UNKNOWN)
                val field = search.field(current)
                if (phase == Phase.WAITING) {
                    if (field == null || search.typed && field.text != search.query) return
                    record(StepResult.Done)
                    return replace(this, ActiveStep(index, target, lane, Attempt.RETRY))
                }
                if (field != null) {
                    if (field.text == search.query) {
                        search.submitted = true
                        journal.observe(entry, "verified_search_field", nodes = current.listed.size)
                        val submit = Step.Press(DeviceKey.ENTER, WrittenGoal.Shown(Label("Search results")), StepClass.IRREVERSIBLE)
                        return dispatch(submit) { done -> screen.submitSearch(app, search.query, done) }
                    }
                    if (search.typed) return
                    journal.observe(entry, "search_input", nodes = current.listed.size)
                    search.typed = true
                    val type = Step.Type(At.Number(current.listed.indexOf(field) + 1, field), search.query)
                    return dispatch(type) { done -> screen.type(field, search.query, done) }
                }
                val opener = search.opener(current)
                if (!search.opened && !search.typed && opener != null) {
                    journal.observe(entry, "search_opener", nodes = current.listed.size)
                    search.opened = true
                    val tap = Step.Tap(At.Number(current.listed.indexOf(opener) + 1, opener), WrittenGoal.Shown(Label("Search field")), StepClass.READ)
                    return dispatch(tap) { done -> screen.tap(opener, false, done) }
                }
                if (!search.opened && !search.typed) fail(FailureReason.DELEGATED)
            }

            private fun needsImage(screen: Screen) = (step.goal as? WrittenGoal.Shown)?.let {
                it.evidence == null && (step !is Step.Reach || !ScreenMatch.echoesQuery(it, screen)) &&
                    (screenDecision == null || ScreenMatch.canVerifyMissingLabel(it.label, screen))
            } == true &&
                screen.app == laneApps[index] && screen.elements.any { it.role == Role.IMG }

            private fun checkImage(current: Screen) {
                val goal = step.goal as? WrittenGoal.Shown ?: return
                val app = laneApps[index] ?: return
                if (imageCheck != null || checkedObservation == observation || !needsImage(current)) return
                val captured = observation
                checkedObservation = captured
                imageCheck = imageCall(
                    TraceText.VERIFY_SHOWN, ImageVerdict::name, ::acceptEvidence,
                    { done -> screen.verifyShown(app, goal.label.text, context(app), done) },
                    provider = screen.imageProvider,
                ) { verdict ->
                    imageCheck = null
                    if (captured != observation) {
                        read()
                    } else if (verdict == ImageVerdict.MATCH) {
                        succeed(if (phase == Phase.CHECKING) StepResult.Skipped else StepResult.Done)
                    } else if (verdict == ImageVerdict.MISMATCH && phase == Phase.CHECKING) {
                        mismatchedObservation = captured
                        read()
                    }
                }
            }

            private fun <T> imageCall(
                operation: String,
                outcome: (T) -> String,
                accept: () -> Boolean,
                call: ((T) -> Unit) -> Deadline,
                provider: ImageProvider = ImageProvider.LOCAL,
                done: (T) -> Unit,
            ): Deadline {
                val wait = trace?.start(TraceText.IMAGE_WAIT)
                var attempt: Int? = null
                var running: Deadline? = null
                var answered = false
                val slot = slots.request { release ->
                    trace?.finish(wait, TraceText.READY)
                    val started = metrics.startImageRead()
                    attempt = trace?.start(operation, TraceText.provider(provider))
                    running = call { result ->
                        post {
                            if (answered) return@post
                            answered = true
                            release()
                            trace?.finish(attempt, outcome(result))
                            if (!accept()) return@post
                            metrics.finishImageRead(started)
                            done(result)
                        }
                    }
                }
                return Deadline {
                    slot.release()
                    trace?.finish(wait, TraceText.CANCELLED)
                    trace?.finish(attempt, TraceText.CANCELLED)
                    running?.cancel()
                }
            }

            private fun context(app: PackageName): StepContext? {
                val task = plan.task ?: return null
                return plan.graph.nodes[index].purpose?.let { StepContext(app, task, it) }
            }

            private fun appLost(current: Screen): Boolean {
                if (step.goal is WrittenGoal.App) return false
                val lane = laneApps[index] ?: return false
                return current.app != null && current.app != lane
            }

            private fun reached(current: Screen, target: Step = step): Boolean = goneLabelShown(current, target) && goalHolds(current, target)

            private fun goneLabelShown(current: Screen, target: Step): Boolean {
                val gone = target.goal as? WrittenGoal.Gone ?: return true
                val open = target is Step.Open
                val seen = goneLabelsSeen.getOrPut(index, ::HashSet)
                if (ScreenMatch.shows(gone, current, laneApps[index].takeUnless { open }, screenDecision != null && !open)) seen += gone.label.text
                return gone.label.text in seen || doneEarlier()
            }

            private fun goalHolds(current: Screen, target: Step = step): Boolean = when (val step = target) {
                is Step.Open -> ScreenMatch.holds(step.goal, current)
                is Step.Tap -> ScreenMatch.holds(step.goal, current, laneApps[index], screenDecision != null)
                is Step.Gesture -> ScreenMatch.holds(step.goal, current, laneApps[index], screenDecision != null)
                is Step.Press -> ScreenMatch.holds(step.goal, current, laneApps[index], screenDecision != null)
                is Step.Reach -> searches[index]?.results(current) ?: ScreenMatch.reach(step.goal, current, laneApps[index], screenDecision != null)
                is Step.SetLevel -> leveled(current, step)
                is Step.Type -> typed(current, step, step.text)
                is Step.TypeValue -> copiedText()?.let { typed(current, step, it) } == true
                is Step.ReadValue, Step.WaitCode, Step.ReadRows, Step.ReadImages, Step.Match, Step.EachMatch, is Step.TapMatch,
                is Step.Call, Step.Show, Step.Peek -> false
                is Step.Scroll -> if (screenDecision == null) ScreenMatch.holds(step.goal, current)
                    else ScreenMatch.holds(step.goal, current, laneApps[index], observedLabels = true)
            }

            private fun readRows(current: Screen) {
                val found = ReceiptMatch.rows(current)
                if (found.isEmpty()) {
                    blocked = FailureReason.NOT_FOUND
                    decideRead(current, index)
                    return
                }
                results[index] = Output.Rows(found)
                succeed(StepResult.Done)
            }

            private fun decideRead(current: Screen, readIndex: Int) {
                if (screenDecision == null) return
                if (phase != Phase.CHECKING && !navigated) return
                val observationText = ScreenBlock.of(current).text
                if (observationText in navigatedScreens) {
                    // The first tree after an action can precede the redraw.
                    if (observationText == navigatedScreens.last()) {
                        if (afterActionReads == 0) {
                            scheduleRecheck(++afterActionReads)
                        }
                        if (recheck != null) return
                    }
                    return fail(FailureReason.NOT_FOUND)
                }
                val actions = ReadNavigation.choices(current, plan.steps[readIndex], index != readIndex)
                if (actions.isEmpty()) return
                val detail = nextPairRow?.let { "\nThe next matched transaction has this exact row label: ${it.label.text}" }.orEmpty()
                askScreen(current, readIndex, observationText + detail, actions)
            }

            private fun receiptControl(current: Screen): ReceiptDetailControl? {
                if (screenDecision == null || phase != Phase.WAITING) return null
                val row = plan.steps[index] as? Step.TapMatch ?: return null
                if (row.side != MatchSide.ROW || row.stepClass != StepClass.READ) return null
                val goal = row.goal as? WrittenGoal.Shown ?: return null
                val next = plan.steps.getOrNull(index + 1) as? Step.Tap ?: return null
                val attachment = plan.steps.getOrNull(index + 2) as? Step.TapMatch ?: return null
                if (attachment.side != MatchSide.IMAGE || attachment.stepClass != StepClass.REVERSIBLE ||
                    nodes[index + 1].screen != entry.screen || nodes[index + 2].screen != entry.screen) return null
                return ReceiptDetailControl.find(current, pairs[turn], goal, next)
            }

            private fun confirmDetail(current: Screen): Boolean {
                val control = receiptControl(current) ?: return false
                val evidence = ScreenBlock.of(current).text +
                    "\nMatched row: ${pairs[turn].row.label.text}. Observed next control: ${control.target.fullLabel}."
                askScreen(current, index, evidence, listOf(ReadNavigation.CONTINUE))
                return true
            }

            private fun confirmPicker(current: Screen): Boolean {
                val transition = picker ?: return false
                val goal = step.goal as? WrittenGoal.Shown ?: return false
                if (!ScreenMatch.canVerifyMissingLabel(goal.label, current) || transition.target(current) == null) return false
                val observationText = ScreenBlock.of(current).text +
                    "\nThe next planned action targets the matched image with the exact label: ${transition.image.text}"
                askScreen(current, index, observationText, listOf(ReadNavigation.CONTINUE))
                return true
            }

            private fun askScreen(current: Screen, goalIndex: Int, observationText: String, actions: List<String>) {
                val chooser = screenDecision ?: return
                val app = current.app ?: return
                val task = userGoal ?: return
                if (task.isBlank() || task.length > ExecutorGoal.MAX_CHARS) return fail(FailureReason.REFUSED)
                val purpose = nodes[goalIndex].purpose ?: return
                val name = entry.screen?.name ?: return
                if (current.elements.any { it.password || it.role == Role.EDIT }) return
                if (decisionCount >= ReadNavigation.MAX_DECISIONS) return fail(FailureReason.NOT_FOUND)
                if (recoveryDeadline?.expired() == true) return fail(FailureReason.TIMEOUT)
                readTargetVisible = false
                if (recoveryDeadline == null) {
                    recoveryDeadline = deadlines.forScreenRecovery { post {
                        if (!readTargetVisible || deadline?.expired() != false) expired()
                    } }
                }
                decisionCount++
                val request = ScreenDecisionRequest(
                    UUID.randomUUID().toString(), task, purpose, name, observationText, actions,
                    notification = plan.notificationEvidence[goalIndex],
                )
                val pending = Decision(current, app, request, chooser)
                decision = pending
                decisionFrame = screen.decisionFrame(app) { jpeg -> post { pending.captured(jpeg) } }
            }

            private inner class Decision(
                val original: Screen,
                val app: PackageName,
                val request: ScreenDecisionRequest,
                val chooser: ScreenDecision,
            ) {
                private val generation = observation
                private val correlation = " decision_id=${request.requestId}" +
                    screen.display?.let(TraceText::display).orEmpty()
                private val span = trace?.start("screen_decision", correlation)
                private var phaseSpan = trace?.start("decision_capture", correlation)
                private var asked = false
                private var checking = false
                private var call: DecisionCall? = null

                fun cancel() {
                    val pending = call
                    call = null
                    pending?.cancel()
                }

                fun captured(jpeg: String?) {
                    if (asked || !current()) return
                    asked = true
                    trace?.finish(phaseSpan, if (jpeg == null) TraceText.UNAVAILABLE else TraceText.OBSERVED)
                    // Capture denial also withholds the accessibility text from the provider.
                    if (jpeg == null) {
                        decision = null
                        trace?.finish(span, TraceText.UNAVAILABLE)
                        return fail(FailureReason.READ_FAILED)
                    }
                    phaseSpan = trace?.start("decision_round_trip", correlation)
                    listener.onEvent(RunEvent.ScreenAction(index, null))
                    val pending = chooser.choose(request.copy(screenshotJpeg = jpeg)) { action -> post { answer(action) } }
                    if (decision === this && !checking) call = pending else pending.cancel()
                }

                private fun answer(action: String?) {
                    if (checking || !current()) return
                    checking = true
                    call = null
                    trace?.finish(phaseSpan, if (action == null) TraceText.UNAVAILABLE else TraceText.OBSERVED)
                    phaseSpan = trace?.start("decision_recheck", correlation)
                    screen.read(app) { fresh -> post {
                        if (!current()) return@post
                        if (fresh == null || fresh != original) return@post stale()
                        decision = null
                        trace?.finish(phaseSpan, TraceText.OBSERVED)
                        val chosen = action?.takeIf { it in request.actions }
                        trace?.finish(span, chosen ?: "escalated")
                        applyReadDecision(fresh, app, chosen)
                    } }
                }

                private fun current(): Boolean {
                    if (decision !== this || !acceptEvidence()) return false
                    if (generation == observation) return true
                    stale()
                    return false
                }

                private fun stale() {
                    decision = null
                    trace?.finish(phaseSpan, "stale")
                    trace?.finish(span, "stale")
                    read()
                }
            }

            private fun applyReadDecision(fresh: Screen, app: PackageName, action: String?) {
                if (action == null) return fail(FailureReason.NOT_FOUND)
                listener.onEvent(RunEvent.ScreenAction(index, action))
                if (action == ReadNavigation.READ) return succeed(StepResult.Skipped)
                if (action == ReadNavigation.CONTINUE) {
                    receiptControl(fresh)?.let { control ->
                        detailControls[number(index + 1)] = control
                        return succeed(StepResult.Done)
                    }
                    val target = picker?.target(fresh) ?: return fail(FailureReason.NOT_FOUND)
                    confirmedPickerTargets[number(index + 1)] = target
                    return succeed(StepResult.Done)
                }
                if (entry.number in alreadyDispatched) return fail(FailureReason.EFFECT_UNKNOWN)
                navigatedScreens.add(ScreenBlock.of(fresh).text)
                when (action) {
                    ReadNavigation.BACK -> {
                        val back = ReadNavigation.back(fresh) ?: return fail(FailureReason.NOT_FOUND)
                        val label = Label(checkNotNull(back.fullLabel))
                        acted = back
                        val tap = Step.Tap(At.Named(label), WrittenGoal.Gone(label), StepClass.READ)
                        dispatch(tap) { done -> screen.tap(back, mayOrderOrPay = false, done) }
                    }
                    ReadNavigation.FORWARD, ReadNavigation.BACKWARD -> {
                        val direction = if (action == ReadNavigation.FORWARD) ScrollDirection.FORWARD else ScrollDirection.BACKWARD
                        dispatch(step, direction) { done -> screen.scroll(app, direction, done) }
                    }
                    else -> fail(FailureReason.NOT_FOUND)
                }
            }

            private fun readImages(current: Screen) {
                val app = laneApps[index] ?: return fail(FailureReason.APP_LOST)
                val running = imageRead
                if (running != null) {
                    if (running.observation == observation) return
                    running.cancel()
                    imageRead = null
                }
                val images = ReceiptMatch.images(current)
                if (images.isEmpty()) {
                    blocked = FailureReason.NOT_FOUND
                    decideRead(current, index)
                    return
                }
                readTargetVisible = true
                blocked = null
                ImageRead(app, images, observation, input<Output.Rows>(ResultKind.ROWS)?.rows).also { imageRead = it }.read(0)
            }

            private inner class ImageRead(
                private val app: PackageName,
                private val images: List<Element>,
                val observation: Long,
                private val rows: List<ListedRecord>?,
            ) {
                private val texts = mutableListOf<ImageText>()
                private val confirmed = mutableListOf<MatchedPair>()
                private val amounts = LinkedHashMap<ImageText, MutableSet<Long>>()
                private var call: Deadline? = null

                fun cancel() {
                    call?.cancel()
                    call = null
                }

                fun read(position: Int) {
                    if (position == images.size) {
                        return if (rows != null) verify(rows, ReceiptMatch.pairs(rows, texts.map { it.record }), 0)
                        else confirm(texts.flatMap { text -> text.record.amounts.sorted().map { text to it } }, 0)
                    }
                    val image = images[position]
                    call = imageCall(
                        TraceText.IMAGE_READ, { if (it == null) TraceText.UNAVAILABLE else TraceText.OBSERVED }, ::current,
                        { done -> screen.readImage(app, image, done) },
                    ) { lines ->
                        if (lines == null) return@imageCall again()
                        val record = if (rows != null) ReceiptMatch.image(image, lines) else ReceiptMatch.reliable(image, lines)
                        record?.let { texts += ImageText(image, it, lines) }
                        read(position + 1)
                    }
                }

                private fun verify(rows: List<ListedRecord>, found: List<MatchedPair>, position: Int) {
                    if (position == found.size) {
                        imageRead = null
                        results[index] = Output.Pairs(confirmed)
                        listener.onEvent(RunEvent.Matched(MatchCount(rows.size, confirmed.size)))
                        return succeed(StepResult.Done)
                    }
                    val pair = found[position]
                    val text = texts.single { it.record === pair.image }
                    val goal = ReceiptMatch.evidenceLine(pair, text.lines) ?: return verify(rows, found, position + 1)
                    ask(text, goal, { confirmed += pair }) { verify(rows, found, position + 1) }
                }

                private fun confirm(totals: List<Pair<ImageText, Long>>, position: Int) {
                    if (position == totals.size) {
                        imageRead = null
                        results[index] = Output.Images(amounts.map { (text, kept) -> text.record.copy(amounts = kept) })
                        return succeed(StepResult.Done)
                    }
                    val (text, cents) = totals[position]
                    val goal = ReceiptMatch.evidenceLine(cents, text.lines) ?: return confirm(totals, position + 1)
                    ask(text, goal, { amounts.getOrPut(text, ::mutableSetOf) += cents }) { confirm(totals, position + 1) }
                }

                private fun ask(text: ImageText, goal: String, matched: () -> Unit, next: () -> Unit) {
                    call = imageCall(
                        TraceText.IMAGE_VERIFY, ImageVerdict::name, ::current,
                        { done -> screen.verifyImage(app, text.image, goal, done) },
                    ) { verdict ->
                        when (verdict) {
                            ImageVerdict.MATCH -> matched()
                            ImageVerdict.MISMATCH -> Unit
                            ImageVerdict.UNCERTAIN -> return@imageCall again()
                        }
                        next()
                    }
                }

                private fun current() = imageRead === this && acceptEvidence()

                private fun again() {
                    imageRead = null
                    blocked = FailureReason.READ_FAILED
                    if (this.observation != this@ActiveStep.observation) this@ActiveStep.read()
                    else scheduleRecheck(++recoveryReads)
                }
            }

            private fun waitForCode() {
                if (!acceptEvidence()) return
                val code = codeSince(startedAt)
                if (code != null) {
                    results[index] = Output.Value(null, code)
                    succeed(StepResult.Done)
                } else {
                    recheck = deadlines.retryCode { post(::waitForCode) }
                }
            }

            private fun call(step: Step.Call) {
                if (entry.number in alreadyDispatched) return fail(FailureReason.EFFECT_UNKNOWN)
                if (step.stepClass == StepClass.IRREVERSIBLE && !consent.coversIrreversible) return fail(FailureReason.NEEDS_CONFIRMATION)
                if (OrderOrPay.namedInIdentifier(step.function) && !consent.coversOrderOrPay) return fail(FailureReason.REFUSED)
                if (index >= loopStart) startTurn()
                val write = trace?.start(TraceText.JOURNAL_BEFORE)
                journal.write(JournalRecord.Before(entry, step))
                trace?.finish(write, TraceText.WRITTEN)
                row = Row.BEFORE
                if (!acceptEvidence()) return
                phase = Phase.ACTING
                acting = entry
                metrics.startAction()
                val dispatch = trace?.start(TraceText.DISPATCH)
                calling = functions.call(FunctionCall(FunctionName(step.app.name, step.function), step.args)) { outcome -> post {
                    trace?.finish(dispatch, TraceText.function(outcome))
                    returned(outcome)
                } }
            }

            private fun show() {
                val write = trace?.start(TraceText.JOURNAL_BEFORE)
                journal.write(JournalRecord.Before(entry, step))
                trace?.finish(write, TraceText.WRITTEN)
                row = Row.BEFORE
                if (!acceptEvidence()) return
                phase = Phase.ACTING
                screen.show { result -> post {
                    if (!isActive) return@post
                    if (result != ActionResult.DONE) return@post fail(FailureReason.ACTION_FAILED)
                    listener.onEvent(RunEvent.Shown(index, lane?.seen))
                    succeed(StepResult.Done)
                } }
            }

            private fun peek() {
                val found = input<Output.Pairs>(ResultKind.PAIRS)?.pairs.orEmpty()
                val first = found.firstOrNull()?.row?.label ?: run {
                    listener.onEvent(RunEvent.Previewed(index, Preview(0, emptyList(), listShown = true)))
                    return succeed(StepResult.Done)
                }
                peek = Peek(found.size, first)
                val open = Step.TapMatch(MatchSide.ROW, WrittenGoal.Gone(first), StepClass.READ).on(first)
                replace(this, ActiveStep(index, open, lane, Attempt.OPEN_ROW))
            }

            private fun openRow(current: Screen) {
                val peek = checkNotNull(peek)
                if (phase == Phase.WAITING) {
                    if (goalHolds(current) || ScreenBlock.of(current).text != peek.list?.text) succeed(StepResult.Done)
                    return
                }
                peek.list = ScreenBlock.of(current)
                act(current)
            }

            private fun explore() {
                val repairer = stepRepair
                val goal = userGoal?.takeIf { it.isNotBlank() && it.length <= ExecutorGoal.MAX_CHARS }
                val app = laneApps[index]
                if (repairer == null || goal == null || app == null) return back()
                phase = Phase.REPAIRING
                screen.read(app) { fresh -> post { if (isActive) look(fresh, goal, app, repairer) } }
            }

            private fun look(fresh: Screen?, goal: String, app: PackageName, repairer: StepRepair) {
                val usable = fresh?.takeIf { it.app == app && it.listed.isNotEmpty() && it.elements.none(Element::password) } ?: return back()
                val seen = ScreenBlock.of(usable)
                checkNotNull(peek).see(seen)
                if (repairsAsked.getOrDefault(index, 0) >= Preview.LOOKS || runRepairsAsked >= StepRepair.PER_RUN) return back()
                repairsAsked[index] = repairsAsked.getOrDefault(index, 0) + 1
                runRepairsAsked++
                val request = StepRepairRequest(
                    UUID.randomUUID().toString(), checkNotNull(entry.screen).name, goal, plan.task, step, nodes[index].purpose,
                    FailureReason.DELEGATED, seen.text, tried[index].orEmpty().toList(),
                )
                listener.onEvent(RunEvent.ScreenAction(index, StepRepair.PREVIEW_ACTIVITY))
                journal.observe(entry, "executor", request.requestId, seen.numbered.size)
                val pending = repairer.repair(request) { raw -> post { looked(raw, seen, app) } }
                if (isActive) looking = pending else pending.cancel()
            }

            private fun looked(raw: Any?, seen: ScreenBlock, app: PackageName) {
                if (!isActive || looking == null) return
                looking = null
                if (raw == null) return back()
                when (val checked = PlanCheck({ setOf(app.name) }).repair(raw, seen, app, StepClass.READ, true, false, pictures(), rows())) {
                    RepairCheckResult.Done, is RepairCheckResult.Escalate -> back()
                    is RepairCheckResult.Invalid -> {
                        tried.getOrPut(index) { mutableListOf() } += RepairTry.Rejected(raw, checked.errors)
                        explore()
                    }
                    is RepairCheckResult.Valid -> replace(this, ActiveStep(index, checked.step, lane, Attempt.REPAIR))
                }
            }

            private fun back() {
                val goal = WrittenGoal.Shown(checkNotNull(peek).row)
                replace(this, ActiveStep(index, Step.Press(DeviceKey.BACK, goal, StepClass.READ), lane, Attempt.GO_BACK))
            }

            private fun goBack(current: Screen) {
                val peek = checkNotNull(peek)
                if (current.app != laneApps[index]) return previewed(false)
                if (phase == Phase.CHECKING && current.elements.none(Element::password)) peek.see(ScreenBlock.of(current))
                if (goalHolds(current)) return previewed(true)
                if (phase == Phase.WAITING) {
                    if (ScreenBlock.of(current).text != pressedFrom) {
                        record(StepResult.Done)
                        back()
                    }
                    return
                }
                if (!peek.mayPress()) return previewed(false)
                peek.backs++
                pressedFrom = ScreenBlock.of(current).text
                act(current)
            }

            private fun previewed(listShown: Boolean) {
                if (row != Row.CLOSED) record(if (row == Row.BEFORE) StepResult.Done else StepResult.Skipped)
                listener.onEvent(RunEvent.Previewed(index, checkNotNull(peek).result(listShown)))
                listener.onEvent(RunEvent.StepDone(index))
                completed(this)
            }

            private fun returned(outcome: FunctionOutcome) {
                val called = acting ?: return
                acting = null
                val late = outcome is FunctionOutcome.Returned
                if (!isActive || !acceptEvidence()) {
                    if (late) journal.write(JournalRecord.LateAction(called))
                    return
                }
                listener.onEvent(RunEvent.Called(index, outcome))
                if (outcome !is FunctionOutcome.Returned) return fail(FailureReason.ACTION_FAILED)
                outcome.value?.takeIf { it.isNotBlank() && it.length <= Limits.MAX_TEXT }?.let {
                    results[index] = Output.Value(null, it)
                }
                succeed(StepResult.Done)
            }

            private fun readValue(current: Screen, step: Step.ReadValue) {
                val app = laneApps[index] ?: return fail(FailureReason.APP_LOST)
                val element = onlyMatch(current, step)
                if (element == null) {
                    if (isActive && blocked == FailureReason.NOT_FOUND) decideRead(current, index)
                    return
                }
                if (element.password) return fail(FailureReason.REFUSED)
                val text = element.text?.takeIf { it.isNotBlank() && it.length <= Limits.MAX_TEXT }
                    ?: return fail(FailureReason.READ_FAILED)
                results[index] = Output.Value(app, text)
                succeed(StepResult.Done)
            }

            private fun copiedText() = input<Output.Value>(ResultKind.VALUE)?.takeUnless { it.app == laneApps[index] }?.text

            private fun typed(current: Screen, step: Step.Targeted, text: String): Boolean {
                if (phase == Phase.CHECKING) return ScreenMatch.holds(text, ScreenMatch.targets(current, step.at, step.verb).singleOrNull())
                val field = acted ?: return false
                return ScreenMatch.holds(text, current.elements.firstOrNull { it.handle == field.handle })
            }

            private fun leveled(current: Screen, step: Step.SetLevel): Boolean {
                if (phase == Phase.CHECKING) return ScreenMatch.holds(step.level, ScreenMatch.targets(current, step.at, step.verb).singleOrNull())
                val control = acted ?: return false
                return ScreenMatch.holds(step.level, current.elements.firstOrNull { it.handle == control.handle })
            }

            private fun touch(current: Screen, step: Step.Gesture): Touch? = when (val motion = step.motion) {
                Motion.LongPress -> Touch.LongPress
                Motion.DoubleTap -> Touch.DoubleTap
                is Motion.Swipe -> Touch.Swipe(motion.toward)
                is Motion.Drag -> {
                    val found = ScreenMatch.targets(current, motion.to, step.verb, observedLabels = screenDecision != null)
                    if (found.size != 1) blocked = if (found.isEmpty()) FailureReason.NOT_FOUND else FailureReason.SEVERAL_FOUND
                    found.singleOrNull()?.let(Touch::Drag)
                }
            }

            private fun act(current: Screen) {
                val control = detailControls[entry.number]
                val step = if (control != null && step is Step.Tap)
                    step.copy(at = At.Named(Label(checkNotNull(control.target.fullLabel)))) else step
                if (step !is Step.Open && entry.number in alreadyDispatched && !mayRepeat()) {
                    return fail(FailureReason.EFFECT_UNKNOWN)
                }
                if (step.stepClass == StepClass.IRREVERSIBLE && !consent.coversIrreversible) return fail(FailureReason.NEEDS_CONFIRMATION)
                val perform: ((ActionResult) -> Unit) -> Unit = when (step) {
                    is Step.Open -> { done -> screen.open(step.app, done) }
                    is Step.Tap -> {
                        val element = onlyMatch(current, step)
                        if (element == null) {
                            val next = nextRead
                            if (isActive && blocked == FailureReason.NOT_FOUND && next != null &&
                                step.stepClass == StepClass.READ && step.goal is WrittenGoal.Shown && step.goal.evidence == null) decideRead(current, next)
                            return
                        }
                        picker = beforePicker(current, step, element)
                        val tap: ((ActionResult) -> Unit) -> Unit = { done ->
                            if (nextPairRow != null) matchedRowDispatched = true
                            if (showFrames && current.elements.none(Element::password)) {
                                targetImage = entry.app?.let { app -> runCatching { screen.tapThumbnail(app, element) }.getOrNull() }
                            }
                            screen.tap(element, mayOrderOrPay(step, element), done)
                        }
                        tap
                    }
                    is Step.Scroll -> {
                        val app = laneApps[index] ?: return fail(FailureReason.APP_LOST)
                        val scroll: ((ActionResult) -> Unit) -> Unit = { done -> screen.scroll(app, step.direction, done) }
                        scroll
                    }
                    is Step.Type -> {
                        val element = onlyMatch(current, step) ?: return
                        if (TypeRule.refuses(element)) return fail(FailureReason.REFUSED)
                        val type: ((ActionResult) -> Unit) -> Unit = { done -> screen.type(element, step.text, done) }
                        type
                    }
                    is Step.TypeValue -> {
                        val text = copiedText() ?: return fail(FailureReason.READ_FAILED)
                        val element = onlyMatch(current, step) ?: return
                        if (TypeRule.refuses(element)) return fail(FailureReason.REFUSED)
                        val type: ((ActionResult) -> Unit) -> Unit = { done -> screen.type(element, text, done) }
                        type
                    }
                    is Step.Gesture -> {
                        val element = onlyMatch(current, step) ?: return
                        val touch = touch(current, step) ?: return
                        val gesture: ((ActionResult) -> Unit) -> Unit = { done -> screen.touch(element, touch, mayOrderOrPay(step, element), done) }
                        gesture
                    }
                    is Step.SetLevel -> {
                        val element = onlyMatch(current, step) ?: return
                        val level: ((ActionResult) -> Unit) -> Unit = { done -> screen.touch(element, Touch.Level(step.level), mayOrderOrPay(step, element), done) }
                        level
                    }
                    is Step.Press -> {
                        val app = laneApps[index] ?: return fail(FailureReason.APP_LOST)
                        val press: ((ActionResult) -> Unit) -> Unit = { done -> screen.press(app, step.key, done) }
                        press
                    }
                    is Step.Reach -> return fail(FailureReason.DELEGATED)
                    is Step.ReadValue, Step.WaitCode, Step.ReadRows, Step.ReadImages, Step.Match, Step.EachMatch, is Step.TapMatch,
                    is Step.Call, Step.Show, Step.Peek -> return fail(FailureReason.RUNNER_FAILED)
                }
                dispatch(step, perform = perform)
            }

            private fun beforePicker(current: Screen, opening: Step.Tap, button: Element): PickerTransition? {
                if (screenDecision == null || plan.steps[index] !is Step.Tap) return null
                val next = plan.steps.getOrNull(index + 1) as? Step.TapMatch ?: return null
                if (next.side != MatchSide.IMAGE || nodes[index + 1].screen != entry.screen) return null
                val pair = pairs.getOrNull(turn) ?: return null
                return PickerTransition.from(current, opening, button, pair, next.on(pair.image.label))
            }

            private fun dispatch(action: Step, navigation: ScrollDirection? = null, perform: ((ActionResult) -> Unit) -> Unit) {
                if (action == step && navigation == null && attachesReceipt(index)) {
                    attachments.dispatched(attachment(pairs[turn]), confirmedPickerTargets[entry.number]?.attachment?.field ?: detailField)
                }
                blocked = null
                if (index >= loopStart) startTurn()
                val write = trace?.start(TraceText.JOURNAL_BEFORE)
                journal.write(JournalRecord.Before(entry, action, navigation, repairNumber()))
                trace?.finish(write, TraceText.WRITTEN)
                row = Row.BEFORE
                if (!acceptEvidence()) return
                if (peeks(index) && attempt in PEEK_MOVES) checkNotNull(peek).moved(
                    PreviewMove.of(action).let { if (attempt == Attempt.OPEN_ROW) it.copy(verb = Verb.TAP_ROW) else it },
                )
                phase = Phase.ACTING
                acting = entry
                trace?.finish(verifyAttempt, TraceText.OBSERVED)
                afterActionReads = 0
                metrics.startAction()
                val dispatch = trace?.start(TraceText.DISPATCH)
                perform { result -> post {
                    trace?.finish(dispatch, result.name)
                    actionDone(result)
                } }
            }

            private fun onlyMatch(current: Screen, step: Step.Targeted): Element? {
                val found = ScreenMatch.targets(current, step.at, step.verb, observedLabels = screenDecision != null)
                if (found.size != 1) {
                    blocked = if (found.isEmpty()) FailureReason.NOT_FOUND else FailureReason.SEVERAL_FOUND
                    return null
                }
                val target = found.single()
                val refusal = when {
                    target.fullLabel?.let(OrderOrPay::named) == true && !mayOrderOrPay(step, target) -> FailureReason.REFUSED
                    step.stepClass != StepClass.IRREVERSIBLE && ClassRule.onTarget(step, target) == StepClass.IRREVERSIBLE ->
                        FailureReason.NEEDS_CONFIRMATION
                    else -> return target.also { acted = it }
                }
                fail(refusal)
                return null
            }

            /**
             * A control can name an order or a payment only in its resource ID, so an irreversible step that
             * names the whole label of its target has the permission too.
             */
            private fun mayOrderOrPay(step: Step.Targeted, target: Element): Boolean {
                val label = step.at.label ?: return false
                if (!consent.coversOrderOrPay) return false
                if (step.stepClass == StepClass.IRREVERSIBLE) return OrderOrPay.named(label) || label == target.fullLabel
                return OrderOrPay.named(label) && step !is Step.Tap && step !is Step.Gesture
            }

            private fun actionDone(result: ActionResult) {
                val actedStep = acting ?: return
                acting = null
                if (!isActive) {
                    if (result == ActionResult.DONE) journal.write(JournalRecord.LateAction(actedStep))
                    return
                }
                if (!acceptEvidence()) {
                    if (result == ActionResult.DONE) journal.write(JournalRecord.LateAction(actedStep))
                    return
                }
                when (result) {
                    ActionResult.DONE -> {
                        if (goalHeldBefore) return succeed(StepResult.Done)
                        observation++
                        verifyAttempt = trace?.start(TraceText.POSTCONDITION)
                        trace?.finish(retryAttempt, TraceText.CANCELLED)
                        metrics.startVerification()
                        phase = Phase.WAITING
                        recheck?.cancel()
                        recheck = null
                    }
                    ActionResult.REFUSED -> return fail(FailureReason.REFUSED)
                    ActionResult.FAILED -> return fail(FailureReason.ACTION_FAILED)
                }
                read()
            }

            private fun acceptEvidence(): Boolean {
                if (!isActive || phase == Phase.REPAIRING) return false
                val recovery = recoveryDeadline
                val timedOut = if (recovery == null) deadline?.expired() == true
                    else recovery.expired() && (!readTargetVisible || deadline?.expired() == true)
                if (!timedOut) return true
                expired()
                return false
            }

            private fun expired() {
                if (!isActive || phase == Phase.REPAIRING) return
                if (index == voiceCall?.confirm && (phase == Phase.WAITING || phase == Phase.ACTING)) {
                    return fail(FailureReason.EFFECT_UNKNOWN)
                }
                if (phase == Phase.WAITING && confirmedPickerTargets[entry.number]?.attachment != null) {
                    fail(FailureReason.EFFECT_UNKNOWN)
                } else fail(if (phase == Phase.CHECKING) blocked ?: FailureReason.TIMEOUT else FailureReason.TIMEOUT)
            }

            private fun doneEarlier() = plan.canReconcileReceipts && entry.number in alreadyDispatched

            private fun mayRepeat(): Boolean {
                if (!plan.canReconcileReceipts) return false
                return entry.number in retryAllowed || opensRow() || returnsToList()
            }

            private fun opensRow(): Boolean {
                val planned = plan.steps[index]
                return planned is Step.TapMatch && planned.side == MatchSide.ROW && index >= loopStart &&
                    planned.stepClass == StepClass.READ && planned.goal is WrittenGoal.Shown
            }

            private fun returnsToList(): Boolean {
                val planned = plan.steps[index] as? Step.Tap ?: return false
                val control = (planned.at as? At.Named)?.name?.text ?: return false
                val (seenIn, list) = turnList ?: return false
                return index == plan.steps.lastIndex && index > loopStart && ReadNavigation.isBack(control) && seenIn == turn &&
                    planned.stepClass == StepClass.READ && planned.goal is WrittenGoal.Shown &&
                    ScreenMatch.holds(planned.goal, list, laneApps[index])
            }

            private fun pickerIndex(): Int? = (checkNotNull(attachIndex) - 1).takeIf { it > index }

            private fun attachControl(): String? = pickerIndex()?.let { picker ->
                ((plan.steps[picker] as? Step.Tap)?.at as? At.Named)?.name?.text
            }

            private fun reconcile(current: Screen, earlier: AttachmentRecord) {
                val last = checkNotNull(attachIndex)
                when (AttachmentEvidence.observe(current, attachControl(), pairs[turn], earlier.field)) {
                    AttachmentObservation.NOT_SHOWN -> Unit
                    AttachmentObservation.ATTACHED -> {
                        attachments.confirmed(earlier.attachment)
                        reconciledSteps.addAll(index + 1..last)
                        succeed(StepResult.Done)
                    }
                    AttachmentObservation.ABSENT -> {
                        if (earlier.state == AttachmentState.CONFIRMED) return fail(FailureReason.EFFECT_UNKNOWN)
                        if (!reached(current)) return
                        val picker = pickerIndex() ?: return fail(FailureReason.EFFECT_UNKNOWN)
                        retryAllowed += listOf(picker, last).map(::number)
                        succeed(StepResult.Done)
                    }
                    AttachmentObservation.UNKNOWN -> fail(FailureReason.EFFECT_UNKNOWN)
                }
            }

            private fun succeed(result: StepResult) {
                if (result == StepResult.Done && attachesReceipt(index)) attachments.confirmed(attachment(pairs[turn]))
                record(result)
                if (peeks(index) && attempt in PEEK_MOVES) return replace(this, ActiveStep(index, Step.Peek, lane, Attempt.EXPLORE))
                if (attempt == Attempt.REPAIR) {
                    if (reaches(index) && result == StepResult.Done && !goalHeldBefore) supervisedSteps.remove(index)
                    val planned = written(plan.steps[index])
                    if (searches[index] != null || step.goal != planned.goal) return replace(this, ActiveStep(index, planned, lane, Attempt.RETRY))
                }
                listener.onEvent(if (result == StepResult.Skipped) RunEvent.StepSkipped(index) else RunEvent.StepDone(index))
                completed(this)
            }

            private fun fail(reason: FailureReason) {
                if (peeks(index) && attempt == Attempt.REPAIR) {
                    close(StepResult.Failed(reason))
                    return if (reason.leavesApp) replace(this, ActiveStep(index, Step.Peek, lane, Attempt.EXPLORE)) else back()
                }
                if (peeks(index) && attempt == Attempt.GO_BACK) {
                    val pressed = row == Row.BEFORE
                    close(StepResult.Failed(reason))
                    return if (pressed) back() else previewed(false)
                }
                if (searches[index]?.submitted == true) {
                    journal.observe(entry, "results_unverified")
                    return giveUp(reason)
                }
                if (phase != Phase.REPAIRING && askRepair(reason)) return
                giveUp(reason)
            }

            private fun giveUp(reason: FailureReason, kind: EscalationKind? = null, cause: Cause? = null) {
                close(StepResult.Failed(reason))
                halt(this)
                val history = tried[index].orEmpty().toList()
                val escalation = when {
                    kind != null -> Escalation(kind, cause, history)
                    history.isNotEmpty() -> Escalation(EscalationKind.FAILED, null, history)
                    else -> null
                }
                escalation?.let { journal.write(JournalRecord.Escalated(entry, it)) }
                end(RunOutcome.Failed(index, reason, escalation))
            }

            private fun cannotUndo(): Boolean = plan.steps[index].stepClass == StepClass.IRREVERSIBLE ||
                step.stepClass == StepClass.IRREVERSIBLE || acted?.let { ClassRule.onTarget(step, it) } == StepClass.IRREVERSIBLE

            private fun repairNumber(): Int? = if (attempt == Attempt.REPAIR) tried[index].orEmpty().size + 1 else null

            private fun context(current: Screen, tap: Step.Tap) =
                current.listed.filterNot { it.fullLabel == tap.at.label }

            // A deadline after dispatch cannot distinguish a lost result from a second call.
            private fun pendingTap(reason: FailureReason): Boolean =
                reason == FailureReason.NOT_FOUND && phase == Phase.CHECKING && row == Row.NONE &&
                    attempt == Attempt.PLANNED && entry.number !in alreadyDispatched && consent.coversIrreversible &&
                    step is Step.Tap && step.at is At.Named && step.stepClass == StepClass.IRREVERSIBLE

            private fun approvedTarget(current: Screen): Element? {
                val tap = step as? Step.Tap ?: return null
                val label = tap.at.label ?: return null
                val target = current.listed.singleOrNull {
                    it.fullLabel == label && Flag.TAP in it.flags && Flag.DISABLED !in it.flags
                } ?: return null
                if (target.label != label || goalHolds(current)) return null
                val call = voiceCall
                if (call != null && index == call.confirm) {
                    return target.takeIf { voiceDispatched && current == verifiedDialog && call.confirmation(current) && call.confirmControl(current) == it }
                }
                if (current.app?.name == "com.whatsapp" && label in setOf("Voice call", "Call")) return null
                return target.takeIf { !initialContext.isNullOrEmpty() && context(current, tap) == initialContext }
            }

            private fun askRepair(reason: FailureReason): Boolean {
                val repairer = stepRepair ?: return false
                if (!reason.leavesApp || !repairable(index) || (cannotUndo() && !pendingTap(reason))) return false
                val goal = userGoal?.takeIf { it.isNotBlank() && it.length <= ExecutorGoal.MAX_CHARS } ?: return false
                val app = laneApps[index] ?: return false
                stopWork()
                phase = Phase.REPAIRING
                requestRepair(reason, goal, app, repairer)
                return true
            }

            private fun requestRepair(reason: FailureReason, goal: String, app: PackageName, repairer: StepRepair) {
                val failedAction = attempt == Attempt.REPAIR && reason != FailureReason.DELEGATED
                val review = failedAction && repairer.supportsSupervision() && supervisedSteps.add(index)
                val pending = RepairRequest(reason, goal, app, repairer, review)
                repair = pending
                screen.read(app) { fresh -> post { pending.ask(fresh) } }
            }

            private inner class RepairRequest(
                val reason: FailureReason,
                val goal: String,
                val app: PackageName,
                val repairer: StepRepair,
                val supervise: Boolean,
            ) {
                private var capture: Deadline? = null
                private var call: DecisionCall? = null
                private var block: ScreenBlock? = null
                private var approval: Screen? = null
                private var observed: Screen? = null

                fun cancel() {
                    capture?.cancel()
                    val pending = call
                    call = null
                    pending?.cancel()
                }

                fun ask(fresh: Screen?) {
                    if (!current() || block != null) return
                    val usable = fresh?.takeIf { it.app == app && it.listed.isNotEmpty() && it.elements.none(Element::password) }
                    if (!cannotUndo() && usable != null && row != Row.CLOSED && reached(usable, written(plan.steps[index]))) return doneLate()
                    close(StepResult.Failed(reason))
                    if (repairsAsked.getOrDefault(index, 0) >= repairBudget(index) || runRepairsAsked >= StepRepair.PER_RUN) {
                        return giveUp(reason, EscalationKind.NO_BUDGET)
                    }
                    if (usable == null) return giveUp(reason)
                    val seen = ScreenBlock.of(usable)
                    if (cannotUndo()) {
                        val target = approvedTarget(usable) ?: return giveUp(reason)
                        if (target !in seen.numbered) return giveUp(reason)
                        approval = usable
                    }
                    observed = usable
                    block = seen
                    val request = StepRepairRequest(
                        UUID.randomUUID().toString(), checkNotNull(entry.screen).name, goal, plan.task, written(plan.steps[index]), nodes[index].purpose, reason,
                        seen.text, tried[index].orEmpty().toList(), supervise,
                        notification = plan.notificationEvidence[index],
                    )
                    listener.onEvent(RunEvent.ScreenAction(index, if (supervise) StepRepair.SUPERVISION else if (reaches(index)) StepRepair.REACH_ACTIVITY else StepRepair.ACTIVITY))
                    if (!supervise || !screen.repairVisionAllowed()) return send(request)
                    capture = screen.repairFrame(app) { jpeg -> post {
                        if (!current()) return@post
                        screen.read(app) { fresh -> post frame@{
                            if (!current()) return@frame
                            if (refreshIfChanged(fresh)) return@frame
                            send(request.copy(screenshotJpeg = jpeg?.takeIf { screen.repairVisionAllowed() }))
                        } }
                    } }
                }

                private fun refreshIfChanged(fresh: Screen?): Boolean {
                    if (fresh == null || fresh.app != app || fresh.listed.isEmpty() || fresh.elements.any(Element::password)) {
                        giveUp(reason)
                        return true
                    }
                    if (ScreenBlock.of(fresh).text == block?.text) return false
                    if (!reaches(index) || cannotUndo()) {
                        giveUp(reason)
                    } else if (reached(fresh, written(plan.steps[index]))) {
                        repair = null
                        replace(this@ActiveStep, ActiveStep(index, written(plan.steps[index]), lane, Attempt.RETRY))
                    } else {
                        journal.observe(entry, "screen_changed", sentId, fresh.listed.size)
                        if (sentId == null && supervise) {
                            val count = discardedFrames.getOrDefault(index, 0) + 1
                            discardedFrames[index] = count
                            if (count > 3) {
                                giveUp(reason, EscalationKind.NO_BUDGET)
                                return true
                            }
                        }
                        val next = RepairRequest(reason, goal, app, repairer, supervise)
                        repair = next
                        next.ask(fresh)
                    }
                    return true
                }

                private var sentId: String? = null
                private fun send(request: StepRepairRequest) {
                    if (runRepairsAsked >= StepRepair.PER_RUN) return giveUp(reason, EscalationKind.NO_BUDGET)
                    repairsAsked[index] = repairsAsked.getOrDefault(index, 0) + 1
                    runRepairsAsked++
                    sentId = request.requestId
                    journal.observe(entry, if (supervise) "supervision" else "executor", sentId, block?.numbered?.size)
                    val pending = repairer.repair(request) { raw -> post { answer(raw) } }
                    if (repair === this) call = pending else pending.cancel()
                }

                private fun answer(raw: Any?) {
                    if (!current() || call == null) return
                    call = null
                    if (raw != null && reaches(index)) {
                        screen.read(app) { fresh -> post {
                            if (current() && !refreshIfChanged(fresh)) applyAnswer(raw)
                        } }
                    } else applyAnswer(raw)
                }

                private fun applyAnswer(raw: Any?) {
                    repair = null
                    if (raw == null) {
                        journal.observe(entry, "unavailable", sentId)
                        if (!review()) giveUp(reason, EscalationKind.UNAVAILABLE)
                        return
                    }
                    val limit = if (approval != null) StepClass.IRREVERSIBLE else ceiling(index)
                    val checked = PlanCheck({ setOf(app.name) }).repair(raw, checkNotNull(block), app, limit, repairDone(), reaches(index), pictures(), rows())
                    when (checked) {
                        RepairCheckResult.Done -> {
                            listener.onEvent(RunEvent.StepDone(index))
                            completed(this@ActiveStep)
                        }
                        is RepairCheckResult.Escalate -> {
                            if (checked.cause !in setOf(Cause.NO_WAY, Cause.OFF_SCREEN) || !review())
                                giveUp(reason, EscalationKind.ESCALATED, checked.cause)
                        }
                        is RepairCheckResult.Invalid -> reject(raw, checked.errors)
                        is RepairCheckResult.Valid -> {
                            if (reaches(index) && checked.step is Step.Tap && goalHolds(checkNotNull(observed), checked.step)) {
                                return reject(raw, listOf("The goal already holds. Choose a different control and a goal that changes, such as a disappearing screen title."))
                            }
                            val fresh = approval
                            if (fresh != null) {
                                val proposal = checked.step as? Step.Tap
                                val target = approvedTarget(fresh)
                                if (proposal == null || target == null || proposal.stepClass != StepClass.IRREVERSIBLE ||
                                    proposal.goal != step.goal || proposal.at.label != target.fullLabel ||
                                    ScreenMatch.targets(fresh, proposal.at, proposal.verb).singleOrNull() != target)
                                    return reject(raw, listOf("Select only the approved tap with its original goal."))
                            }
                            replace(this@ActiveStep, ActiveStep(index, checked.step, lane, Attempt.REPAIR, fresh))
                        }
                    }
                }

                private fun doneLate() {
                    repair = null
                    record(StepResult.DoneLate)
                    listener.onEvent(RunEvent.StepDone(index))
                    completed(this@ActiveStep)
                }

                private fun repairDone() = tried[index].orEmpty().any { it is RepairTry.Ran && it.result == StepResult.Done }

                private fun review(): Boolean {
                    if (!repairer.supportsSupervision() || !supervisedSteps.add(index)) return false
                    val pending = RepairRequest(reason, goal, app, repairer, true)
                    repair = pending
                    screen.read(app) { fresh -> post { pending.ask(fresh) } }
                    return true
                }

                private fun reject(raw: Any?, errors: List<String>) {
                    journal.observe(entry, "rejected", sentId)
                    tried.getOrPut(index) { mutableListOf() } += RepairTry.Rejected(raw, errors)
                    if (supervise) return giveUp(reason, EscalationKind.FAILED)
                    if (!review()) requestRepair(reason, goal, app, repairer)
                }

                private fun current() = repair === this && isActive
            }

            fun record(result: StepResult) {
                check(row != Row.CLOSED)
                if (attempt == Attempt.REPAIR) tried.getOrPut(index) { mutableListOf() } += RepairTry.Ran(step, result)
                val outcome = TraceText.outcome(result)
                trace?.finish(verifyAttempt, outcome)
                val timing = metrics.snapshot()
                val write = trace?.start(TraceText.JOURNAL_RESULT)
                journal.write(if (row == Row.BEFORE) JournalRecord.After(entry, result, timing)
                    else JournalRecord.NoAction(entry, result, timing))
                trace?.finish(write, TraceText.WRITTEN)
                row = Row.CLOSED
                val jpeg = if (showFrames && result != StepResult.Stopped && step !is Step.TypeValue) {
                    entry.app?.let { app ->
                        val capture = trace?.start(TraceText.THUMBNAIL)
                        val bytes = runCatching { screen.stepThumbnail(app) }.getOrNull()
                        trace?.finish(capture, if (bytes == null) TraceText.UNAVAILABLE else TraceText.CAPTURED)
                        bytes
                    }
                } else null
                trace?.finish(stepAttempt, outcome)
                listener.onStepFrame(StepFrame(runId, entry.number, index, result, jpeg, targetImage.takeUnless { result == StepResult.Stopped }))
            }
        }
    }

    private companion object {
        val PEEK_MOVES = setOf(Attempt.OPEN_ROW, Attempt.REPAIR)
    }
}
