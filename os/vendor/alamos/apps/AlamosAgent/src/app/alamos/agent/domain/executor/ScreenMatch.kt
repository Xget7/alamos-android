package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Evidence
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.LabelCleaner
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.Verb
import app.alamos.agent.domain.command.WrittenGoal

internal object ScreenMatch {
    fun targets(screen: Screen, at: At, verb: Verb, observedLabels: Boolean = false): List<Element> {
        if (observedLabels && at is At.Named && verb == Verb.TAP) {
            val candidates = screen.listed.filter { at.name.wholeMatch(it) }
            val only = candidates.singleOrNull() ?: return candidates
            return if (Flag.DISABLED in only.flags || (only.fullLabel != at.name.text && Flag.TAP !in only.flags)) emptyList()
            else candidates
        }
        val fits: (Element) -> Boolean = when (verb) {
            Verb.TYPE, Verb.TYPE_VALUE -> { it -> it.role == Role.EDIT }
            Verb.SET -> { it -> it.range != null }
            else -> { _ -> true }
        }
        val found = when (at) {
            is At.Named -> screen.listed.filter {
                val stableLabel = when (verb) {
                    Verb.READ_VALUE -> it.description
                    Verb.TYPE_VALUE -> it.hint
                    else -> null
                }
                fits(it) && (at.name.matches(it.label) || at.name.matches(stableLabel?.let(LabelCleaner::whole)))
            }
            is At.Number -> listOfNotNull(screen.listed.getOrNull(at.value - 1)?.takeIf { same(it, at.element) && fits(it) })
        }
        val offers = PREFERRED[verb] ?: return found
        return found.filter { it.flags.any(offers::contains) }.ifEmpty { found }
    }

    private val PREFERRED = mapOf(
        Verb.TAP to setOf(Flag.TAP),
        Verb.DOUBLE_TAP to setOf(Flag.TAP),
        Verb.LONG_PRESS to setOf(Flag.LONG),
        Verb.SWIPE to setOf(Flag.SCROLL),
    )

    // The user's query is not evidence that the app found a result.
    fun echoesQuery(goal: WrittenGoal.Shown, screen: Screen) = goal.evidence == null && screen.listed.any {
        it.role == Role.EDIT && (goal.label.matches(it.text) || goal.label.text.equals(it.text, ignoreCase = true))
    }

    fun reach(goal: WrittenGoal, screen: Screen, app: PackageName?, observedLabels: Boolean): Boolean {
        if (goal !is WrittenGoal.Shown || !echoesQuery(goal, screen)) return holds(goal, screen, app, observedLabels)
        return holds(goal, screen.copy(elements = screen.elements.filterNot { it.role == Role.EDIT }), app, observedLabels)
    }

    fun holds(goal: WrittenGoal, screen: Screen, app: PackageName? = null, observedLabels: Boolean = false): Boolean {
        if (goal is WrittenGoal.Gone && (screen.listed.isEmpty() || app != null && screen.app != app)) return false
        if (observedLabels && (goal is WrittenGoal.Shown || goal is WrittenGoal.Gone)) {
            if (app == null || screen.app != app) return false
            return when (goal) {
                is WrittenGoal.Shown -> goal.evidence?.let { proven(goal.label, it, screen, true) }
                    ?: (screen.listed.singleOrNull { goal.label.wholeMatch(it) } != null)
                is WrittenGoal.Gone -> !goal.label.text.endsWith(Language.CUT_MARK) &&
                    screen.listed.none { goal.label.wholeMatch(it) }
                else -> false
            }
        }
        if (observedLabels && goal is WrittenGoal.Selected) {
            return app != null && screen.app == app && screen.listed.any { Flag.SELECTED in it.flags && goal.label.wholeMatch(it) }
        }
        return holdsExact(goal, screen, app)
    }


    fun shows(goal: WrittenGoal.Gone, screen: Screen, app: PackageName?, observedLabels: Boolean): Boolean =
        (app == null || screen.app == app) &&
            screen.listed.any { if (observedLabels) goal.label.wholeMatch(it) else goal.label.matches(it.label) }

    private fun holdsExact(goal: WrittenGoal, screen: Screen, app: PackageName?): Boolean = when (goal) {
        is WrittenGoal.Shown -> goal.evidence?.let { app != null && screen.app == app && proven(goal.label, it, screen) }
            ?: screen.listed.any { goal.label.matches(it.label) }
        is WrittenGoal.Gone -> screen.listed.none { goal.label.matches(it.label) }
        is WrittenGoal.On -> toggle(screen, goal.label)?.let { Flag.ON in it.flags } == true
        is WrittenGoal.Off -> toggle(screen, goal.label)?.let { Flag.OFF in it.flags } == true
        is WrittenGoal.App -> screen.app == goal.app
        is WrittenGoal.Selected -> screen.listed.any { Flag.SELECTED in it.flags && goal.label.matches(it.label) }
    }

    fun holds(level: Int, control: Element?): Boolean = control?.range?.shows(level) == true

    fun holds(text: String, field: Element?): Boolean =
        field != null && field.role == Role.EDIT && !field.password && (field.text ?: "") == text

    fun canVerifyMissingLabel(label: Label, screen: Screen) =
        !label.text.endsWith(Language.CUT_MARK) && screen.listed.none { label.wholeMatch(it) }

    private fun Label.wholeMatch(element: Element): Boolean =
        !text.endsWith(Language.CUT_MARK) && text.equals(element.fullLabel, ignoreCase = true)

    private fun proven(label: Label, evidence: Evidence, screen: Screen, observedLabels: Boolean = false): Boolean {
        fun matches(label: Label, element: Element) =
            if (observedLabels) label.wholeMatch(element) else label.matches(element.label)
        val control = screen.listed.singleOrNull { it.role == evidence.role && matches(label, it) } ?: return false
        if (Flag.DISABLED in control.flags) return false
        val within: (Element) -> Boolean = { it !== control && matches(evidence.within, it) }
        return if (observedLabels) screen.listed.singleOrNull(within) != null else screen.listed.any(within)
    }

    private fun toggle(screen: Screen, label: Label): Element? =
        screen.listed.singleOrNull { it.role == Role.CHK && label.matches(it.label) }

    private fun same(fresh: Element, seen: Element) =
        fresh.handle == seen.handle && fresh.role == seen.role && fresh.label == seen.label
}
