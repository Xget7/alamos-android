package app.alamos.agent.domain.command

import app.alamos.agent.domain.function.FunctionName
import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.domain.snapshot.text.UntrustedText

internal class PlanCheck(private val installedApps: () -> Set<String>, private val ordersOrPays: () -> Boolean = { false }) {
    fun check(raw: Any?, seen: ScreenBlock? = null, functions: List<PublishedFunction> = emptyList()): PlanCheckResult {
        val reader = Reader(installedApps(), functions.associateBy { it.name }, seen, ordersOrPays())
        val plan = reader.plan(raw)
        return if (plan != null && reader.errors.isEmpty()) PlanCheckResult.Valid(plan) else PlanCheckResult.Invalid(reader.errors)
    }

    fun repair(
        raw: Any?, seen: ScreenBlock, app: PackageName, ceiling: StepClass, repairDone: Boolean, reach: Boolean = false,
        pictures: List<Label> = emptyList(), rows: List<Label> = emptyList(),
    ): RepairCheckResult {
        val reader = Reader(installedApps(), emptyMap(), seen, ordersOrPays())
        val result = reader.repair(raw, app, ceiling, repairDone, reach, pictures, rows)
        return if (result != null && reader.errors.isEmpty()) result else RepairCheckResult.Invalid(reader.errors)
    }

    private class Reader(
        private val installed: Set<String>,
        private val published: Map<FunctionName, PublishedFunction>,
        private val seen: ScreenBlock?,
        private val ordersOrPays: Boolean,
    ) {
        val errors = mutableListOf<String>()
        private val opened = LinkedHashMap<PackageName, ScreenName>()
        private val front = HashMap<ScreenName, PackageName>()
        private val ids = HashMap<String, Int>()
        private val verbs = HashMap<Int, Verb>()
        private val nodes = HashMap<Int, StepNode>()
        private val apps = HashMap<Int, PackageName>()
        private var graph = false
        private var version = Language.FIRST_VERSION
        private var screen: ScreenName? = ScreenName.MAIN
        private var loopScreen: ScreenName? = null
        private var valueApp: PackageName? = null
        private var hasCode = false
        private var rowsApp: PackageName? = null
        private var hasImages = false
        private var inLoop = false
        private var called = false
        private val currentApp: PackageName? get() = screen?.let(front::get)

        fun plan(raw: Any?): Plan? {
            val root = raw as? Map<*, *> ?: return fail(CheckText.PLAN + CheckText.NEEDS_PLAN)
            val version = Language.versions.firstOrNull { whole(root[Key.VERSION], it) }
                ?: return fail(Key.VERSION + CheckText.NEEDS_VERSION)
            this.version = version
            graph = version >= Language.GRAPH_VERSION
            unknownKeys(root, if (graph) GRAPH_PLAN_KEYS else PLAN_KEYS, CheckText.PLAN)
            val task = if (graph) purpose(root[Key.TASK], Key.TASK) else null
            val steps = root[Key.STEPS] as? List<*>
            if (steps == null || steps.size !in Limits.MIN_STEPS..Limits.MAX_STEPS) return fail(Key.STEPS + CheckText.NEEDS_STEPS)
            val read = steps.mapIndexed { index, step -> step(step, index, version) }
            if (read.any { it == null }) return null
            if (read.last() == Step.EachMatch) return fail(Key.STEPS + CheckText.EMPTY_LOOP)
            val checked = read.map { it!! }
            if (!graph) return Plan(version, checked)
            if (opened.isEmpty() && !called) {
                return fail(Key.STEPS + if (version >= Language.CALL_VERSION) CheckText.NEEDS_OPEN_OR_CALL else CheckText.NEEDS_ONE_OPEN)
            }
            if (task == null) return null
            checked.indices.filter { checked[it] == Step.Show && it != checked.lastIndex }.forEach { errors += "${Key.STEPS}[$it]" + CheckText.SHOW_LAST }
            val loop = checked.indexOf(Step.EachMatch)
            checked.indices.filter { checked[it] is Step.Reach && (Step.WaitCode in checked || it < loop) }
                .forEach { errors += "${Key.STEPS}[$it]" + CheckText.REACH_ALONE }
            checked.indices.filter { checked[it] == Step.Peek && it != checked.lastIndex }.forEach { errors += "${Key.STEPS}[$it]" + CheckText.PEEK_LAST }
            if (Step.Peek in checked) {
                checked.indices.filter { checked[it].verb !in Verb.PREVIEW || checked[it].stepClass != StepClass.READ }
                    .forEach { errors += "${Key.STEPS}[$it]" + CheckText.PEEK_READ_ONLY }
            }
            return Plan(version, checked, PlanGraph(checked.indices.map(nodes::getValue)), task)
        }

        fun repair(
            raw: Any?, app: PackageName, ceiling: StepClass, repairDone: Boolean, reach: Boolean, pictures: List<Label>, rows: List<Label>,
        ): RepairCheckResult? {
            version = Language.LAST_VERSION
            opened[app] = ScreenName.MAIN
            front[ScreenName.MAIN] = app
            val path = RepairSchema.STEP
            val step = raw as? Map<*, *> ?: return fail(path + CheckText.NEEDS_OBJECT)
            val name = step[Key.DO]
            val verb = RepairSchema.verbs.firstOrNull { it.wire == name }
                ?: return fail("$path." + Key.DO + CheckText.UNKNOWN_VERB + echo(name.toString()) + CheckText.REPAIR_VERBS)
            unknownKeys(step, verb.keys(version, Writer.LOCAL), path)
            if (verb == Verb.DONE) return when {
                reach -> fail(path + CheckText.REACH_DONE)
                repairDone -> RepairCheckResult.Done
                else -> fail(path + CheckText.DONE_TOO_EARLY)
            }
            if (verb == Verb.ESCALATE) {
                return Cause.forVersion(version).firstOrNull { it.wire == step[Key.WHY] }?.let(RepairCheckResult::Escalate)
                    ?: fail("$path." + Key.WHY + CheckText.causes(version))
            }
            val read = screenStep(verb, step, path, 0) ?: return null
            if (TypeRule.types(read) && typesSecret((read as Step.Targeted).at)) return fail("$path." + Key.AT + CheckText.PASSWORD_FIELD)
            selectedKey(read, pictures)?.let { return fail("$path." + it + CheckText.RECEIPT_PICTURE) }
            selectedKey(read, rows)?.let { return fail("$path." + it + CheckText.MATCHED_ROW) }
            if (read.stepClass > ceiling) return fail("$path." + Key.CLASS + CheckText.ABOVE_CEILING + ceiling.wire + ".")
            unseenToggle(read.goal)?.let { return fail("$path." + Key.GOAL + "." + it.wire + CheckText.UNSEEN_TOGGLE) }
            return RepairCheckResult.Valid(read)
        }

        private fun unseenToggle(goal: Goal): GoalKind? {
            val (kind, label) = when (goal) {
                is WrittenGoal.On -> GoalKind.ON to goal.label
                is WrittenGoal.Off -> GoalKind.OFF to goal.label
                else -> return null
            }
            return kind.takeIf { seen?.numbered.orEmpty().singleOrNull { it.role == Role.CHK && label.matches(it.label) } == null }
        }

        private fun selectedKey(step: Step, labels: List<Label>): String? {
            val at = (step as? Step.Targeted)?.at ?: return null
            if (selects(at, labels)) return Key.AT
            val to = ((step as? Step.Gesture)?.motion as? Motion.Drag)?.to ?: return null
            return Key.TO.takeIf { selects(to, labels) }
        }

        private fun selects(at: At, labels: List<Label>): Boolean {
            val targets = when (at) {
                is At.Number -> listOf(at.element)
                is At.Named -> seen?.numbered.orEmpty().filter { at.name.matches(it.label) }
            }
            val names = targets.mapNotNull { it.label } + listOfNotNull(at.label)
            return labels.any { label -> names.any(label::matches) || (at is At.Named && at.name.matches(label.text)) }
        }

        private fun typesSecret(at: At): Boolean = when (at) {
            is At.Number -> TypeRule.refuses(at.element)
            is At.Named -> seen?.numbered.orEmpty().any { TypeRule.refuses(it) && at.name.matches(it.fullLabel) }
        }

        private fun step(raw: Any?, index: Int, version: Int): Step? {
            val path = "${Key.STEPS}[$index]"
            val step = raw as? Map<*, *> ?: return fail(path + CheckText.NEEDS_OBJECT)
            val name = step[Key.DO]
            val verb = Verb.forVersion(version).firstOrNull { it.wire == name }
                ?: return fail("$path." + Key.DO + CheckText.UNKNOWN_VERB + echo(name.toString()) + CheckText.verbs(version))
            if (Writer.CLOUD !in verb.writers) return fail("$path." + Key.DO + CheckText.LOCAL_ONLY + verb.wire + ".")
            unknownKeys(step, verb.keys(version), path)
            verbs[index] = verb
            val read = if (graph) graphStep(verb, step, path, index) else listStep(verb, step, path, index)
            currentApp?.let { apps[index] = it }
            return read
        }

        private fun listStep(verb: Verb, step: Map<*, *>, path: String, index: Int): Step? {
            if (inLoop && verb !in LOOP_VERBS) return fail(path + CheckText.notInLoop(LOOP_VERBS.filter { it in Verb.forVersion(version) }))
            return when (verb) {
                Verb.READ_VALUE, Verb.TYPE_VALUE -> value(verb, step, path, index)
                Verb.WAIT_CODE -> {
                    if (currentApp == null) return fail(path + CheckText.NEEDS_OPEN)
                    hasCode = true
                    Step.WaitCode
                }
                Verb.READ_ROWS -> {
                    rowsApp = currentApp ?: return fail(path + CheckText.NEEDS_OPEN)
                    hasImages = false
                    Step.ReadRows
                }
                Verb.READ_IMAGES -> {
                    val app = currentApp ?: return fail(path + CheckText.NEEDS_OPEN)
                    if (rowsApp == null || rowsApp == app) return fail(path + CheckText.NEEDS_ROWS)
                    hasImages = true
                    Step.ReadImages
                }
                Verb.EACH_MATCH -> {
                    inLoop = true
                    if (!hasImages || currentApp != rowsApp) return fail(path + CheckText.NEEDS_IMAGES)
                    Step.EachMatch
                }
                else -> screenStep(verb, step, path, index)
            }
        }

        private fun graphStep(verb: Verb, step: Map<*, *>, path: String, index: Int): Step? {
            val node = node(step, verb, path, index) ?: return null
            nodes[index] = node
            screen = node.screen
            if (inLoop && verb !in LOOP_VERBS) return fail(path + CheckText.notInLoop(LOOP_VERBS.filter { it in Verb.forVersion(version) }))
            if (inLoop && (node.screen != loopScreen || node.after.isNotEmpty())) return fail(path + CheckText.LOOP_SCREEN)
            if (verb.onScreen && verb != Verb.OPEN && currentApp == null) return fail(path + CheckText.NEEDS_SCREEN_OPEN)
            return when (verb) {
                Verb.WAIT_CODE -> Step.WaitCode
                Verb.READ_VALUE -> at(step[Key.AT], "$path." + Key.AT, index)?.let(Step::ReadValue)
                Verb.TYPE_VALUE -> {
                    val giver = node.inputs.getValue(ResultKind.VALUE)
                    if (verbs[giver] == Verb.READ_VALUE && apps[giver] == currentApp) return fail(path + CheckText.NEEDS_OTHER_APP)
                    at(step[Key.AT], "$path." + Key.AT, index)?.let(Step::TypeValue)
                }
                Verb.READ_ROWS -> Step.ReadRows
                Verb.READ_IMAGES -> Step.ReadImages
                Verb.MATCH -> Step.Match
                Verb.CALL -> call(step, path)
                Verb.REACH -> reach(step, path)
                Verb.SHOW -> {
                    nodes[index] = node.copy(after = (0 until index).toSet())
                    Step.Show
                }
                Verb.EACH_MATCH -> {
                    inLoop = true
                    loopScreen = node.screen
                    if (!rowsInFront(node)) return fail(path + CheckText.NEEDS_ROWS_APP)
                    Step.EachMatch
                }
                Verb.PEEK -> if (rowsInFront(node)) Step.Peek else fail(path + CheckText.NEEDS_ROWS_APP)
                else -> screenStep(verb, step, path, index)
            }
        }

        private fun rowsInFront(node: StepNode): Boolean {
            val rows = nodes[node.inputs.getValue(ResultKind.PAIRS)]?.inputs?.get(ResultKind.ROWS)
            return rows?.let(apps::get) == currentApp
        }

        private fun screenStep(verb: Verb, step: Map<*, *>, path: String, index: Int): Step? = when (verb) {
            Verb.OPEN -> open(step, path)
            Verb.TAP -> tap(step, path, index)
            Verb.TYPE -> type(step, path, index)
            Verb.SCROLL -> scroll(step, path)
            Verb.TAP_ROW -> tapMatch(MatchSide.ROW, step, path)
            Verb.TAP_IMAGE -> tapMatch(MatchSide.IMAGE, step, path)
            Verb.LONG_PRESS, Verb.DOUBLE_TAP, Verb.SWIPE, Verb.DRAG -> gesture(verb, step, path, index)
            Verb.SET -> setLevel(step, path, index)
            Verb.KEY -> press(step, path)
            else -> null
        }

        private fun node(step: Map<*, *>, verb: Verb, path: String, index: Int): StepNode? {
            val id = name(step[Key.ID], "$path." + Key.ID)
            val fresh = id == null || ids.putIfAbsent(id, index) == null
            if (!fresh) errors += "$path." + Key.ID + CheckText.DUPLICATE_ID
            val shown = if (verb.onScreen) name(step[Key.SCREEN], "$path." + Key.SCREEN)?.let(::ScreenName) else null
            val after = after(step[Key.AFTER], "$path." + Key.AFTER, index)
            val inputs = verb.reads.associateWith { kind ->
                val giver = earlier(step[kind.key], index)?.takeIf { verbs[it]?.gives == kind }
                giver ?: fail<Int>("$path." + kind.key + CheckText.needs(kind, version))
            }
            val purpose = purpose(step[Key.PURPOSE], "$path." + Key.PURPOSE)
            if (id == null || !fresh || after == null || purpose == null || inputs.values.any { it == null }) return null
            if (verb.onScreen && shown == null) return null
            return StepNode(id, shown, after, inputs.mapValues { it.value!! }, purpose)
        }

        private fun after(raw: Any?, path: String, index: Int): Set<Int>? {
            val named = raw as? List<*> ?: return fail(path + CheckText.NEEDS_AFTER)
            return named.map { earlier(it, index) ?: return fail(path + CheckText.NEEDS_AFTER) }.toSet()
        }

        private fun purpose(raw: Any?, path: String): String? =
            (raw as? String)?.trim()?.takeIf { it.length in Limits.MIN_PURPOSE..Limits.MAX_PURPOSE && it.none(Char::isISOControl) }
                ?: fail(path + CheckText.NEEDS_PURPOSE)

        private fun earlier(raw: Any?, index: Int): Int? = (raw as? String)?.let(ids::get)?.takeIf { it < index }

        private fun name(raw: Any?, path: String): String? =
            (raw as? String)?.takeIf(NAME::matches) ?: fail(path + CheckText.NEEDS_NAME)

        private fun open(step: Map<*, *>, path: String): Step? {
            val keyPath = "$path." + Key.APP
            val app = installedPackage(step[Key.APP], keyPath) ?: return null
            val owner = screen ?: return null
            val fresh = app !in opened
            if (opened.getOrPut(app) { owner } != owner) return fail(keyPath + ": " + echo(app.name) + CheckText.ONE_SCREEN_PER_APP)
            if (!graph && fresh && opened.size > Limits.MAX_APPS) return fail(keyPath + CheckText.TOO_MANY_APPS)
            front[owner] = app
            return Step.Open(app)
        }

        private fun tap(step: Map<*, *>, path: String, index: Int): Step? {
            val at = at(step[Key.AT], "$path." + Key.AT, index)
            val goal = goal(step[Key.GOAL], "$path." + Key.GOAL)
            val written = StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] }
            if (written == null) errors += "$path." + Key.CLASS + CheckText.NEEDS_CLASS
            if (at == null || goal == null || written == null) return null
            if (showsTarget(goal, at)) return fail("$path." + Key.GOAL + "." + GoalKind.SHOWN.wire + CheckText.SHOWS_TARGET)
            val tap = Step.Tap(at, goal, written)
            return tap.copy(stepClass = maxOf(written, ClassRule.computed(tap, at.label)))
        }

        private fun reach(step: Map<*, *>, path: String): Step? {
            val goal = goal(step[Key.GOAL], "$path." + Key.GOAL)
            val written = Verb.REACH.classes.firstOrNull { it.wire == step[Key.CLASS] }
            if (written == null) errors += "$path." + Key.CLASS + CheckText.REACH_CLASS
            if (goal == null || written == null) return null
            val reach = Step.Reach(goal, written)
            return reach.copy(stepClass = maxOf(written, ClassRule.computed(reach, null)))
        }

        private fun showsTarget(goal: WrittenGoal, at: At) =
            goal is WrittenGoal.Shown && goal.evidence == null && goal.label.matches(at.label)

        private fun gesture(verb: Verb, step: Map<*, *>, path: String, index: Int): Step? {
            val at = at(step[Key.AT], "$path." + Key.AT, index)
            val motion = when (verb) {
                Verb.LONG_PRESS -> Motion.LongPress
                Verb.DOUBLE_TAP -> Motion.DoubleTap
                Verb.SWIPE -> SwipeDirection.entries.firstOrNull { it.wire == step[Key.TOWARD] }?.let(Motion::Swipe)
                    ?: fail("$path." + Key.TOWARD + CheckText.NEEDS_TOWARD)
                else -> at(step[Key.TO], "$path." + Key.TO, index)?.let(Motion::Drag)
            }
            val goal = goal(step[Key.GOAL], "$path." + Key.GOAL)
            val written = stepClass(step, path)
            if (at == null || motion == null || goal == null || written == null) return null
            if (showsTarget(goal, at)) return fail("$path." + Key.GOAL + "." + GoalKind.SHOWN.wire + CheckText.SHOWS_TARGET)
            val gesture = Step.Gesture(motion, at, goal, written)
            return gesture.copy(stepClass = maxOf(written, ClassRule.computed(gesture, at.label)))
        }

        private fun setLevel(step: Map<*, *>, path: String, index: Int): Step? {
            val at = at(step[Key.AT], "$path." + Key.AT, index)
            val raw = step[Key.LEVEL]
            val level = (raw as? Number)?.takeIf { raw is Long || raw is Int }?.toLong()?.takeIf { it in -Limits.MAX_LEVEL..Limits.MAX_LEVEL }
                ?: return fail("$path." + Key.LEVEL + CheckText.NEEDS_LEVEL)
            return at?.let { Step.SetLevel(it, level.toInt()) }
        }

        private fun press(step: Map<*, *>, path: String): Step? {
            val key = DeviceKey.entries.firstOrNull { it.wire == step[Key.KEY] }
            if (key == null) errors += "$path." + Key.KEY + CheckText.NEEDS_KEY
            val goal = goal(step[Key.GOAL], "$path." + Key.GOAL)
            val written = stepClass(step, path)
            if (key == null || goal == null || written == null) return null
            val press = Step.Press(key, goal, written)
            return press.copy(stepClass = maxOf(written, ClassRule.computed(press, null)))
        }

        private fun stepClass(step: Map<*, *>, path: String): StepClass? =
            StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] } ?: fail("$path." + Key.CLASS + CheckText.NEEDS_CLASS)

        private fun call(step: Map<*, *>, path: String): Step? {
            val app = packageName(step[Key.APP], "$path." + Key.APP)
            val entry = function(step[Key.FUNCTION], "$path." + Key.FUNCTION, app)
            val args = args(step[Key.ARGS], "$path." + Key.ARGS)?.takeIf { entry == null || declared(it, entry, "$path." + Key.ARGS) }
            val written = StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] }
            if (written == null) errors += "$path." + Key.CLASS + CheckText.NEEDS_CLASS
            if (app == null || entry == null || args == null || written == null) return null
            called = true
            val call = Step.Call(app, entry.name.function, args, written, entry.alamos && entry.shows)
            val listed = entry.alamosClass?.takeIf { entry.standard != null } ?: StepClass.READ
            return call.copy(stepClass = maxOf(written, ClassRule.computed(call, null), listed))
        }

        private fun function(raw: Any?, path: String, app: PackageName?): PublishedFunction? {
            val name = (raw as? String)?.takeIf {
                it.length in Limits.MIN_FUNCTION..Limits.MAX_FUNCTION && it.none(Char::isISOControl)
            } ?: return fail(path + CheckText.NEEDS_FUNCTION)
            if (!ordersOrPays && OrderOrPay.namedInIdentifier(name)) return fail(path + CheckText.ORDER_OR_PAY_REFUSED)
            if (app == null) return null
            return published[FunctionName(app.name, name)] ?: fail(path + ": " + echo(name) + CheckText.NOT_PUBLISHED)
        }

        private fun declared(args: Map<String, String>, entry: PublishedFunction, path: String): Boolean {
            if (entry.standard == null) return true
            val before = errors.size
            val names = entry.parameters.mapTo(HashSet()) { it.name }
            args.keys.forEachIndexed { index, name ->
                if (name !in names) errors += "$path[$index]." + Key.NAME + ": " + echo(name) + CheckText.NOT_DECLARED
            }
            entry.parameters.filter { it.required && it.name !in args }.forEach { errors += path + CheckText.NEEDS_REQUIRED + echo(it.name) + "." }
            return errors.size == before
        }

        private fun args(raw: Any?, path: String): Map<String, String>? {
            val written = raw as? List<*>
            if (written == null || written.size > Limits.MAX_ARGS) return fail(path + CheckText.NEEDS_ARGS)
            val args = LinkedHashMap<String, String>()
            written.forEachIndexed { index, entry ->
                val item = "$path[$index]"
                val arg = entry as? Map<*, *>
                if (arg == null || arg.keys != ARGUMENT_KEYS) return fail(item + CheckText.NEEDS_ARGS)
                val name = (arg[Key.NAME] as? String)?.takeIf(ARGUMENT::matches)
                    ?: return fail("$item." + Key.NAME + CheckText.NEEDS_ARGUMENT_NAME)
                val text = (arg[Key.TEXT] as? String)?.takeIf { it.length <= Limits.MAX_TEXT }
                    ?: return fail("$item." + Key.TEXT + CheckText.NEEDS_ARGUMENT_TEXT)
                if (args.put(name, text) != null) return fail("$item." + Key.NAME + CheckText.DUPLICATE_ARGUMENT)
            }
            return args
        }

        private fun tapMatch(side: MatchSide, step: Map<*, *>, path: String): Step? {
            val goal = goal(step[Key.GOAL], "$path." + Key.GOAL)
            val written = StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] }
            if (written == null) errors += "$path." + Key.CLASS + CheckText.NEEDS_CLASS
            if (!inLoop) errors += path + CheckText.NEEDS_LOOP
            if (goal == null || written == null || !inLoop) return null
            val tap = Step.TapMatch(side, goal, written)
            return tap.copy(stepClass = maxOf(written, ClassRule.computed(tap, null)))
        }

        private fun type(step: Map<*, *>, path: String, index: Int): Step? {
            val at = at(step[Key.AT], "$path." + Key.AT, index)
            val text = step[Key.TEXT] as? String
            val shortest = if (version >= Language.GESTURE_VERSION) 0 else Limits.MIN_TEXT
            if (text == null || text.length !in shortest..Limits.MAX_TEXT) {
                return fail("$path." + Key.TEXT + CheckText.NEEDS_TEXT)
            }
            return at?.let { Step.Type(it, text) }
        }

        private fun value(verb: Verb, step: Map<*, *>, path: String, index: Int): Step? {
            val app = currentApp ?: return fail(path + CheckText.NEEDS_OPEN)
            val at = at(step[Key.AT], "$path.${Key.AT}", index) ?: return null
            if (verb == Verb.READ_VALUE) {
                valueApp = app
                hasCode = false
                return Step.ReadValue(at)
            }
            if (!hasCode && (valueApp == null || valueApp == app)) return fail(path + CheckText.NEEDS_OTHER_APP)
            return Step.TypeValue(at)
        }

        private fun scroll(step: Map<*, *>, path: String): Step? {
            val direction = ScrollDirection.entries.firstOrNull { it.wire == step[Key.DIRECTION] }
                ?: return fail("$path." + Key.DIRECTION + CheckText.NEEDS_DIRECTION)
            val goalPath = "$path." + Key.GOAL
            val entry = (step[Key.GOAL] as? Map<*, *>)?.entries?.singleOrNull()
            val shown = GoalKind.SHOWN.wire
            if (entry == null || entry.key != shown) return fail(goalPath + CheckText.NEEDS_SHOWN)
            val label = label(entry.value, "$goalPath.$shown") ?: return null
            if (opened.isEmpty()) return fail("$path: scroll" + CheckText.NEEDS_OPEN)
            return Step.Scroll(direction, WrittenGoal.Shown(label))
        }

        private fun at(raw: Any?, path: String, index: Int): At? {
            val at = when (raw) {
                is String -> label(raw, path)?.let(At::Named) ?: return null
                is Long, is Int -> number((raw as Number).toLong(), path, index) ?: return null
                else -> return fail(path + CheckText.NEEDS_AT)
            }
            if (!ordersOrPays && at.label?.let(OrderOrPay::named) == true) return fail(path + CheckText.ORDER_OR_PAY_REFUSED)
            return at
        }

        private fun number(value: Long, path: String, index: Int): At? {
            val block = seen ?: return fail(path + CheckText.NO_SCREEN)
            if (index != 0) return fail(path + CheckText.NUMBER_FIRST_STEP)
            if (value !in 1..block.numbered.size) return fail(path + CheckText.NEEDS_NUMBER + block.numbered.size + ".")
            return At.Number(value.toInt(), block.numbered[value.toInt() - 1])
        }

        private fun goal(raw: Any?, path: String): WrittenGoal? {
            val written = raw as? Map<*, *>
            if (graph && written != null && written.size > 1) return evidenceGoal(written, path)
            val entry = written?.entries?.singleOrNull()
            val kind = GoalKind.forVersion(version).firstOrNull { it.wire == entry?.key } ?: return fail(path + CheckText.goals(version))
            val valuePath = "$path." + kind.wire
            val value = entry!!.value
            return when (kind) {
                GoalKind.SHOWN -> label(value, valuePath)?.let(WrittenGoal::Shown)
                GoalKind.GONE -> label(value, valuePath)?.let(WrittenGoal::Gone)
                GoalKind.ON -> label(value, valuePath)?.let(WrittenGoal::On)
                GoalKind.OFF -> label(value, valuePath)?.let(WrittenGoal::Off)
                GoalKind.APP -> installedPackage(value, valuePath)?.let(WrittenGoal::App)
                GoalKind.SELECTED -> label(value, valuePath)?.let(WrittenGoal::Selected)
            }
        }

        private fun evidenceGoal(written: Map<*, *>, path: String): WrittenGoal? {
            val shown = GoalKind.SHOWN.wire
            if (written.keys != EVIDENCE_KEYS) return fail(path + CheckText.NEEDS_EVIDENCE)
            val role = Role.entries.firstOrNull { it.wire == written[Key.AS] } ?: return fail("$path." + Key.AS + CheckText.NEEDS_EVIDENCE)
            val label = label(written[shown], "$path.$shown")
            val within = label(written[Key.IN], "$path." + Key.IN)
            if (label == null || within == null) return null
            return WrittenGoal.Shown(label, Evidence(role, within))
        }

        private fun label(raw: Any?, path: String): Label? =
            (raw as? String)?.let(LabelCleaner::target) ?: fail(path + CheckText.NEEDS_LABEL)

        private fun installedPackage(raw: Any?, path: String): PackageName? {
            val app = packageName(raw, path) ?: return null
            if (app.name !in installed) return fail(path + ": " + echo(app.name) + CheckText.NOT_INSTALLED)
            return app
        }

        private fun packageName(raw: Any?, path: String): PackageName? {
            val name = raw as? String
            if (name == null || name.length > Limits.MAX_PACKAGE || !PACKAGE.matches(name)) return fail(path + CheckText.NEEDS_PACKAGE)
            return PackageName(name)
        }

        private fun unknownKeys(owner: Map<*, *>, known: List<String>, path: String) {
            owner.keys.filter { it !in known }.forEach {
                errors += path + CheckText.UNKNOWN_KEY + echo(it.toString()) + CheckText.KEYS + known.joinToString(", ") + "."
            }
        }

        private fun <T> fail(error: String): T? {
            errors += error
            return null
        }
    }

    private companion object {
        val PLAN_KEYS = listOf(Key.VERSION, Key.STEPS)
        val GRAPH_PLAN_KEYS = listOf(Key.VERSION, Key.TASK, Key.STEPS)
        val EVIDENCE_KEYS = setOf(GoalKind.SHOWN.wire, Key.AS, Key.IN)
        val ARGUMENT_KEYS = setOf(Key.NAME, Key.TEXT)
        val ARGUMENT = Regex(Language.ARGUMENT_PATTERN)
        val LOOP_VERBS = listOf(Verb.TAP, Verb.TAP_ROW, Verb.TAP_IMAGE, Verb.SCROLL, Verb.REACH)
        val PACKAGE = Regex(Language.PACKAGE_PATTERN)
        val NAME = Regex(Language.NAME_PATTERN)
        const val MAX_ECHOED_CHARACTERS = 64

        fun echo(value: String) = UntrustedText.quote(value, MAX_ECHOED_CHARACTERS)

        fun whole(raw: Any?, expected: Int) = (raw is Long || raw is Int) && (raw as Number).toLong() == expected.toLong()
    }
}
