package app.alamos.agent.domain.command

internal object PlanWire {
    fun toWire(plan: Plan): Map<String, Any?> = linkedMapOf<String, Any?>(Key.VERSION to plan.version).also { wire ->
        plan.task?.let { wire[Key.TASK] = it }
        wire[Key.STEPS] = plan.steps.indices.map { step(plan, it) }
    }

    /**
     * The form that the journal keeps. A numbered target becomes the label that it hit, because the
     * element of the screen is not part of the plan. The stored plan is read for display and evidence only.
     */
    private const val STORED_VISUAL = "visual"

    fun storable(plan: Plan): Map<String, Any?> = buildMap {
        putAll(toWire(plan.copy(steps = plan.steps.map(::named))))
        plan.visual?.let { put(STORED_VISUAL, it.wire) }
    }

    /** Reads a plan that this app wrote to the journal. It trusts the stored form and does not check it again. */
    fun read(raw: Any?): Plan? {
        val root = raw as? Map<*, *> ?: return null
        val version = (root[Key.VERSION] as? Number)?.toInt() ?: return null
        if (version !in Language.versions) return null
        val steps = root[Key.STEPS] as? List<*> ?: return null
        if (steps.size !in Limits.MIN_STEPS..Limits.MAX_STEPS) return null
        val read = steps.map { readStep(it, version) ?: return null }
        val visual = if (root.containsKey(STORED_VISUAL)) {
            VisualRole.entries.singleOrNull { it.wire == root[STORED_VISUAL] } ?: return null
        } else null
        if (version < Language.GRAPH_VERSION) return Plan(version, read, visual = visual)
        val ids = steps.mapIndexedNotNull { index, step -> ((step as Map<*, *>)[Key.ID] as? String)?.let { it to index } }.toMap()
        if (ids.size != steps.size) return null
        val nodes = steps.mapIndexed { index, raw -> readNode(raw as Map<*, *>, read[index].verb, index, ids) ?: return null }
        return Plan(version, read, PlanGraph(nodes), root[Key.TASK] as? String ?: return null, visual)
    }

    private fun readNode(step: Map<*, *>, verb: Verb, index: Int, ids: Map<String, Int>): StepNode? {
        fun earlier(raw: Any?) = (raw as? String)?.let(ids::get)?.takeIf { it < index }
        val screen = if (verb.onScreen) ScreenName(step[Key.SCREEN] as? String ?: return null) else null
        val after = (step[Key.AFTER] as? List<*> ?: return null).map { earlier(it) ?: return null }.toSet()
        val inputs = verb.reads.associateWith { earlier(step[it.key]) ?: return null }
        return StepNode(step[Key.ID] as String, screen, after, inputs, step[Key.PURPOSE] as? String ?: return null)
    }

    private fun step(plan: Plan, index: Int): Map<String, Any?> {
        val written = step(plan.steps[index])
        if (plan.version < Language.GRAPH_VERSION) return written
        val nodes = plan.graph.nodes
        val node = nodes[index]
        val graph = mapOf(
            Key.ID to node.id,
            Key.SCREEN to node.screen?.name,
            Key.AFTER to node.after.sorted().map { nodes[it].id },
            Key.PURPOSE to node.purpose,
        ) + node.inputs.entries.associate { (kind, giver) -> kind.key to nodes[giver].id }
        return plan.steps[index].verb.keys(plan.version).associateWithTo(linkedMapOf()) { written[it] ?: graph[it] }
    }

    private fun named(step: Step): Step = when (step) {
        is Step.Tap -> step.copy(at = named(step.at))
        is Step.Type -> step.copy(at = named(step.at))
        is Step.ReadValue -> step.copy(at = named(step.at))
        is Step.TypeValue -> step.copy(at = named(step.at))
        is Step.SetLevel -> step.copy(at = named(step.at))
        is Step.Gesture -> step.copy(at = named(step.at), motion = (step.motion as? Motion.Drag)?.let { Motion.Drag(named(it.to)) } ?: step.motion)
        else -> step
    }

    private fun named(at: At): At {
        if (at !is At.Number) return at
        return at.label?.let { At.Named(Label(it)) } ?: at
    }

    private fun readStep(raw: Any?, version: Int): Step? {
        val step = raw as? Map<*, *> ?: return null
        val verb = Verb.forVersion(version).firstOrNull { it.wire == step[Key.DO] } ?: return null
        return when (verb) {
            Verb.OPEN -> (step[Key.APP] as? String)?.let(::packageName)?.let(Step::Open)
            Verb.TAP -> Step.Tap(
                readAt(step[Key.AT]) ?: return null,
                readGoal(step[Key.GOAL]) ?: return null,
                StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] } ?: return null,
            )
            Verb.TYPE -> {
                val text = step[Key.TEXT] as? String ?: return null
                Step.Type(readAt(step[Key.AT]) ?: return null, text)
            }
            Verb.SCROLL -> Step.Scroll(
                ScrollDirection.entries.firstOrNull { it.wire == step[Key.DIRECTION] } ?: return null,
                readGoal(step[Key.GOAL]) as? WrittenGoal.Shown ?: return null,
            )
            Verb.READ_VALUE -> Step.ReadValue(readAt(step[Key.AT]) ?: return null)
            Verb.TYPE_VALUE -> Step.TypeValue(readAt(step[Key.AT]) ?: return null)
            Verb.WAIT_CODE -> Step.WaitCode
            Verb.READ_ROWS -> Step.ReadRows
            Verb.READ_IMAGES -> Step.ReadImages
            Verb.MATCH -> Step.Match
            Verb.CALL -> Step.Call(
                (step[Key.APP] as? String)?.let(::packageName) ?: return null,
                step[Key.FUNCTION] as? String ?: return null,
                readArgs(step[Key.ARGS]) ?: return null,
                StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] } ?: return null,
            )
            Verb.EACH_MATCH -> Step.EachMatch
            Verb.TAP_ROW, Verb.TAP_IMAGE -> Step.TapMatch(
                if (verb == Verb.TAP_ROW) MatchSide.ROW else MatchSide.IMAGE,
                readGoal(step[Key.GOAL]) ?: return null,
                StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] } ?: return null,
            )
            Verb.LONG_PRESS, Verb.DOUBLE_TAP, Verb.SWIPE, Verb.DRAG -> Step.Gesture(
                when (verb) {
                    Verb.LONG_PRESS -> Motion.LongPress
                    Verb.DOUBLE_TAP -> Motion.DoubleTap
                    Verb.SWIPE -> Motion.Swipe(SwipeDirection.entries.firstOrNull { it.wire == step[Key.TOWARD] } ?: return null)
                    else -> Motion.Drag(readAt(step[Key.TO]) ?: return null)
                },
                readAt(step[Key.AT]) ?: return null,
                readGoal(step[Key.GOAL]) ?: return null,
                StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] } ?: return null,
            )
            Verb.SET -> Step.SetLevel(readAt(step[Key.AT]) ?: return null, (step[Key.LEVEL] as? Number)?.toInt() ?: return null)
            Verb.KEY -> Step.Press(
                DeviceKey.entries.firstOrNull { it.wire == step[Key.KEY] } ?: return null,
                readGoal(step[Key.GOAL]) ?: return null,
                StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] } ?: return null,
            )
            Verb.REACH -> Step.Reach(
                readGoal(step[Key.GOAL]) ?: return null,
                StepClass.entries.firstOrNull { it.wire == step[Key.CLASS] } ?: return null,
            )
            Verb.SHOW -> Step.Show
            Verb.PEEK -> Step.Peek
            Verb.DONE, Verb.ESCALATE -> null
        }
    }

    private fun readArgs(raw: Any?): Map<String, String>? = (raw as? List<*>)?.associate { entry ->
        val arg = entry as? Map<*, *> ?: return null
        (arg[Key.NAME] as? String ?: return null) to (arg[Key.TEXT] as? String ?: return null)
    }

    private fun readAt(raw: Any?): At? = when (raw) {
        is String -> LabelCleaner.target(raw)?.let(At::Named)
        is Number -> At.Number(raw.toInt(), UNKNOWN_ELEMENT)
        else -> null
    }

    private fun readGoal(raw: Any?): WrittenGoal? {
        val written = raw as? Map<*, *> ?: return null
        if (written.size > 1) {
            val role = Role.entries.firstOrNull { it.wire == written[Key.AS] } ?: return null
            val within = label(written[Key.IN]) ?: return null
            return label(written[GoalKind.SHOWN.wire])?.let { WrittenGoal.Shown(it, Evidence(role, within)) }
        }
        val entry = written.entries.singleOrNull() ?: return null
        return when (GoalKind.entries.firstOrNull { it.wire == entry.key }) {
            GoalKind.SHOWN -> label(entry.value)?.let(WrittenGoal::Shown)
            GoalKind.GONE -> label(entry.value)?.let(WrittenGoal::Gone)
            GoalKind.ON -> label(entry.value)?.let(WrittenGoal::On)
            GoalKind.OFF -> label(entry.value)?.let(WrittenGoal::Off)
            GoalKind.APP -> (entry.value as? String)?.let(::packageName)?.let(WrittenGoal::App)
            GoalKind.SELECTED -> label(entry.value)?.let(WrittenGoal::Selected)
            null -> null
        }
    }

    private fun label(raw: Any?): Label? = (raw as? String)?.let(LabelCleaner::target)

    private fun packageName(raw: String): PackageName? =
        if (raw.length <= Limits.MAX_PACKAGE && PACKAGE.matches(raw)) PackageName(raw) else null

    private val PACKAGE = Regex(Language.PACKAGE_PATTERN)

    /** A numbered target keeps its number but not the screen that gave it. */
    private val UNKNOWN_ELEMENT = Element(0, Role.BTN, emptySet())

    fun step(step: Step): Map<String, Any?> = when (step) {
        is Step.Open -> linkedMapOf(Key.DO to step.verb.wire, Key.APP to step.app.name)
        is Step.Tap -> linkedMapOf(Key.DO to step.verb.wire, Key.AT to at(step.at), Key.GOAL to goal(step.goal), Key.CLASS to step.stepClass.wire)
        is Step.Scroll -> linkedMapOf(Key.DO to step.verb.wire, Key.DIRECTION to step.direction.wire, Key.GOAL to goal(step.goal))
        Step.WaitCode, Step.ReadRows, Step.ReadImages, Step.Match, Step.EachMatch -> linkedMapOf(Key.DO to step.verb.wire)
        is Step.Call -> linkedMapOf(
            Key.DO to step.verb.wire,
            Key.APP to step.app.name,
            Key.FUNCTION to step.function,
            Key.ARGS to step.args.map { (name, text) -> linkedMapOf(Key.NAME to name, Key.TEXT to text) },
            Key.CLASS to step.stepClass.wire,
        )
        is Step.TapMatch -> linkedMapOf(Key.DO to step.verb.wire, Key.GOAL to goal(step.goal), Key.CLASS to step.stepClass.wire)
        is Step.ReadValue -> linkedMapOf(Key.DO to step.verb.wire, Key.AT to at(step.at))
        is Step.TypeValue -> linkedMapOf(Key.DO to step.verb.wire, Key.AT to at(step.at))
        is Step.Type -> linkedMapOf(Key.DO to step.verb.wire, Key.AT to at(step.at), Key.TEXT to step.text)
        is Step.Gesture -> linkedMapOf<String, Any?>(Key.DO to step.verb.wire, Key.AT to at(step.at)).also { wire ->
            when (val motion = step.motion) {
                is Motion.Swipe -> wire[Key.TOWARD] = motion.toward.wire
                is Motion.Drag -> wire[Key.TO] = at(motion.to)
                Motion.LongPress, Motion.DoubleTap -> Unit
            }
            wire[Key.GOAL] = goal(step.goal)
            wire[Key.CLASS] = step.stepClass.wire
        }
        is Step.SetLevel -> linkedMapOf(Key.DO to step.verb.wire, Key.AT to at(step.at), Key.LEVEL to step.level)
        is Step.Press -> linkedMapOf(Key.DO to step.verb.wire, Key.KEY to step.key.wire, Key.GOAL to goal(step.goal), Key.CLASS to step.stepClass.wire)
        is Step.Reach -> linkedMapOf(Key.DO to step.verb.wire, Key.GOAL to goal(step.goal), Key.CLASS to step.stepClass.wire)
        Step.Show, Step.Peek -> linkedMapOf(Key.DO to step.verb.wire)
    }

    private fun at(at: At): Any = when (at) {
        is At.Number -> at.value
        is At.Named -> at.label
    }

    private fun goal(goal: WrittenGoal): Map<String, Any?> = when (goal) {
        is WrittenGoal.Shown -> linkedMapOf<String, Any?>(GoalKind.SHOWN.wire to goal.label.text).also { wire ->
            goal.evidence?.let {
                wire[Key.AS] = it.role.wire
                wire[Key.IN] = it.within.text
            }
        }
        is WrittenGoal.Gone -> mapOf(GoalKind.GONE.wire to goal.label.text)
        is WrittenGoal.On -> mapOf(GoalKind.ON.wire to goal.label.text)
        is WrittenGoal.Off -> mapOf(GoalKind.OFF.wire to goal.label.text)
        is WrittenGoal.App -> mapOf(GoalKind.APP.wire to goal.app.name)
        is WrittenGoal.Selected -> mapOf(GoalKind.SELECTED.wire to goal.label.text)
    }
}
