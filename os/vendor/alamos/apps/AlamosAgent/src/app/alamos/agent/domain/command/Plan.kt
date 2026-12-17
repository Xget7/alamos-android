package app.alamos.agent.domain.command

internal sealed interface At {
    val label: String?

    data class Number(val value: Int, val element: Element) : At {
        override val label: String? get() = element.label
    }

    data class Named(val name: Label) : At {
        override val label: String get() = name.text
    }
}

internal sealed interface Goal {
    data class Holds(val text: String) : Goal

    data object ValueRead : Goal

    data object HoldsValue : Goal

    data object ListRead : Goal

    data object Returned : Goal

    data object OnMainScreen : Goal

    data object Previewed : Goal

    data class Level(val level: Int) : Goal
}

internal data class Evidence(val role: Role, val within: Label)

internal sealed interface WrittenGoal : Goal {
    data class Shown(val label: Label, val evidence: Evidence? = null) : WrittenGoal

    data class Gone(val label: Label) : WrittenGoal

    data class On(val label: Label) : WrittenGoal

    data class Off(val label: Label) : WrittenGoal

    data class App(val app: PackageName) : WrittenGoal

    data class Selected(val label: Label) : WrittenGoal
}

internal sealed interface Motion {
    val verb: Verb

    data object LongPress : Motion {
        override val verb get() = Verb.LONG_PRESS
    }

    data object DoubleTap : Motion {
        override val verb get() = Verb.DOUBLE_TAP
    }

    data class Swipe(val toward: SwipeDirection) : Motion {
        override val verb get() = Verb.SWIPE
    }

    data class Drag(val to: At) : Motion {
        override val verb get() = Verb.DRAG
    }
}

internal enum class MatchSide(val verb: Verb) {
    ROW(Verb.TAP_ROW),
    IMAGE(Verb.TAP_IMAGE),
}

internal sealed interface Step {
    val verb: Verb
    val stepClass: StepClass
    val goal: Goal

    data class Open(val app: PackageName) : Step {
        override val verb get() = Verb.OPEN
        override val stepClass get() = StepClass.READ
        override val goal get() = WrittenGoal.App(app)
    }

    data class Scroll(val direction: ScrollDirection, override val goal: WrittenGoal.Shown) : Step {
        override val verb get() = Verb.SCROLL
        override val stepClass get() = StepClass.READ
    }

    sealed interface Targeted : Step {
        val at: At
    }

    data class Tap(override val at: At, override val goal: WrittenGoal, override val stepClass: StepClass) : Targeted {
        override val verb get() = Verb.TAP
    }

    data object WaitCode : Step {
        override val verb get() = Verb.WAIT_CODE
        override val stepClass get() = StepClass.READ
        override val goal get() = Goal.ValueRead
    }

    data class ReadValue(override val at: At) : Targeted {
        override val verb get() = Verb.READ_VALUE
        override val stepClass get() = StepClass.READ
        override val goal get() = Goal.ValueRead
    }

    data class TypeValue(override val at: At) : Targeted {
        override val verb get() = Verb.TYPE_VALUE
        override val stepClass get() = StepClass.REVERSIBLE
        override val goal get() = Goal.HoldsValue
    }

    data object ReadRows : Step {
        override val verb get() = Verb.READ_ROWS
        override val stepClass get() = StepClass.READ
        override val goal get() = Goal.ListRead
    }

    data object ReadImages : Step {
        override val verb get() = Verb.READ_IMAGES
        override val stepClass get() = StepClass.READ
        override val goal get() = Goal.ListRead
    }

    data object Match : Step {
        override val verb get() = Verb.MATCH
        override val stepClass get() = StepClass.READ
        override val goal get() = Goal.ListRead
    }

    data class Call(
        val app: PackageName,
        val function: String,
        val args: Map<String, String>,
        override val stepClass: StepClass,
        val shows: Boolean = false,
    ) : Step {
        override val verb get() = Verb.CALL
        override val goal get() = Goal.Returned
    }

    data object EachMatch : Step {
        override val verb get() = Verb.EACH_MATCH
        override val stepClass get() = StepClass.READ
        override val goal get() = Goal.ListRead
    }

    data class TapMatch(val side: MatchSide, override val goal: WrittenGoal, override val stepClass: StepClass) : Step {
        override val verb get() = side.verb

        fun on(label: Label): Tap {
            val tap = Tap(At.Named(label), goal, stepClass)
            return tap.copy(stepClass = maxOf(stepClass, ClassRule.computed(tap, label.text)))
        }
    }

    data class Gesture(val motion: Motion, override val at: At, override val goal: WrittenGoal, override val stepClass: StepClass) : Targeted {
        override val verb get() = motion.verb
    }

    data class SetLevel(override val at: At, val level: Int) : Targeted {
        override val verb get() = Verb.SET
        override val stepClass get() = StepClass.REVERSIBLE
        override val goal get() = Goal.Level(level)
    }

    data class Press(val key: DeviceKey, override val goal: WrittenGoal, override val stepClass: StepClass) : Step {
        override val verb get() = Verb.KEY
    }

    data class Reach(override val goal: WrittenGoal, override val stepClass: StepClass) : Step {
        override val verb get() = Verb.REACH
    }

    data object Show : Step {
        override val verb get() = Verb.SHOW
        override val stepClass get() = StepClass.READ
        override val goal get() = Goal.OnMainScreen
    }

    data object Peek : Step {
        override val verb get() = Verb.PEEK
        override val stepClass get() = StepClass.READ
        override val goal get() = Goal.Previewed
    }

    data class Type(override val at: At, val text: String) : Targeted {
        override val verb get() = Verb.TYPE
        override val stepClass get() = StepClass.REVERSIBLE
        override val goal get() = Goal.Holds(text)
    }
}

internal data class ScreenName(val name: String) {
    companion object {
        val MAIN = ScreenName("main")
    }
}

internal data class StepNode(
    val id: String? = null,
    val screen: ScreenName? = ScreenName.MAIN,
    val after: Set<Int> = emptySet(),
    val inputs: Map<ResultKind, Int> = emptyMap(),
    val purpose: String? = null,
)

internal data class PlanGraph(val nodes: List<StepNode>) {
    val screens: List<ScreenName> get() = nodes.mapNotNull { it.screen }.distinct()

    val sequential: Boolean get() = nodes.all { it.id == null }

    fun dependencies(index: Int): Set<Int> {
        val node = nodes[index]
        val before = node.screen?.let { screen -> (index - 1 downTo 0).firstOrNull { nodes[it].screen == screen } }
        return node.after + node.inputs.values + listOfNotNull(before)
    }

    companion object {
        fun chain(steps: List<Step>): PlanGraph = PlanGraph(
            steps.mapIndexed { index, step ->
                fun latest(vararg givers: Verb) = (index - 1 downTo 0).firstOrNull { steps[it].verb in givers }
                val inputs = when (step) {
                    is Step.TypeValue -> mapOf(ResultKind.VALUE to latest(Verb.READ_VALUE, Verb.WAIT_CODE))
                    Step.ReadImages -> mapOf(ResultKind.ROWS to latest(Verb.READ_ROWS))
                    Step.EachMatch -> mapOf(ResultKind.PAIRS to latest(Verb.READ_IMAGES))
                    else -> emptyMap()
                }
                StepNode(inputs = inputs.mapNotNull { (kind, giver) -> giver?.let { kind to it } }.toMap())
            },
        )
    }
}

internal enum class VisualRole(val wire: String) { DEVICE("device"), CLOUD("cloud") }

internal enum class Browse { COMPARE, INSPECT }

internal data class Plan(
    val version: Int,
    val steps: List<Step>,
    val graph: PlanGraph = PlanGraph.chain(steps),
    val task: String? = null,
    val visual: VisualRole? = null,
    val browse: Browse? = null,
    val notificationEvidence: Map<Int, String> = emptyMap(),
) {
    init {
        require(graph.nodes.size == steps.size)
    }

    val apps: List<PackageName> get() = steps.filterIsInstance<Step.Open>().map { it.app }.distinct()

    val usedApps: List<PackageName>
        get() = steps.mapNotNull { (it as? Step.Open)?.app ?: (it as? Step.Call)?.app }.distinct()

    val screens: List<ScreenName> get() = graph.screens

    val endsOnMainScreen: Boolean get() = steps.last() == Step.Show

    /** The plan only puts apps in front of the user. The phone proves that itself, so no check can add to it. */
    val onlyShowsApps: Boolean get() = endsOnMainScreen && steps.all { it is Step.Open || it == Step.Show }

    val previews: Boolean get() = steps.last() == Step.Peek

    val canRecoverTransfer: Boolean
        get() = steps.any { it is Step.TypeValue } && steps.all {
            when (it) {
                is Step.Open -> true
                is Step.ReadValue -> it.at is At.Named
                is Step.TypeValue -> it.at is At.Named
                else -> false
            }
        }

    val canReconcileReceipts: Boolean
        get() {
            val loop = steps.indexOf(Step.EachMatch)
            if (loop < 0) return false
            val attaches = steps.withIndex().any { (index, step) -> index > loop && step is Step.TapMatch && step.side == MatchSide.IMAGE }
            return attaches && steps.withIndex().all { (index, step) ->
                when (step) {
                    is Step.Open, Step.ReadRows, Step.ReadImages, Step.Match, Step.EachMatch -> true
                    is Step.Tap, is Step.TapMatch -> step.stepClass == StepClass.READ || index > loop
                    is Step.Reach -> index > loop && step.stepClass <= StepClass.REVERSIBLE
                    else -> false
                }
            }
        }

    val canResume: Boolean get() = canRecoverTransfer || canReconcileReceipts

    fun apps(screen: ScreenName): List<PackageName> =
        steps.indices.filter { graph.nodes[it].screen == screen }.mapNotNull { (steps[it] as? Step.Open)?.app }.distinct()

    fun laneApp(index: Int): PackageName? {
        val screen = graph.nodes[index].screen ?: return null
        return (index downTo 0).firstNotNullOfOrNull { earlier ->
            (steps[earlier] as? Step.Open)?.takeIf { graph.nodes[earlier].screen == screen }?.app
        }
    }
}

internal sealed interface RepairCheckResult {
    data class Valid(val step: Step) : RepairCheckResult

    data object Done : RepairCheckResult

    data class Escalate(val cause: Cause) : RepairCheckResult

    data class Invalid(val errors: List<String>) : RepairCheckResult
}

internal sealed interface PlanCheckResult {
    data class Valid(val plan: Plan) : PlanCheckResult

    data class Invalid(val errors: List<String>) : PlanCheckResult
}
