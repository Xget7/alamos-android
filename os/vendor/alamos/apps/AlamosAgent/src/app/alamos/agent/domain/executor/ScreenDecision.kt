package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.At
import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.ClassRule
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal

internal fun interface ScreenDecision {
    fun choose(request: ScreenDecisionRequest, done: (String?) -> Unit): DecisionCall
}

internal fun interface DecisionCall {
    fun cancel()
}

internal data class ScreenDecisionRequest(
    val requestId: String,
    val task: String,
    val purpose: String,
    val screen: String,
    val observation: String,
    val actions: List<String>,
    val screenshotJpeg: String? = null,
    val notification: String? = null,
)

/** Each alternative must have evidence on the assigned screen. Never offer arbitrary taps. */
internal object ReadNavigation {
    const val CONTINUE = "continue_from_observed_target"
    const val READ = "perform_visible_read"
    const val BACK = "tap_observed_back_or_up"
    const val FORWARD = "scroll_forward"
    const val BACKWARD = "scroll_backward"
    const val MAX_DECISIONS = 4

    fun supported(step: Step) = step == Step.ReadRows || step == Step.ReadImages || step is Step.ReadValue

    fun ready(screen: Screen, read: Step): Boolean = when (read) {
        Step.ReadRows -> ReceiptMatch.rows(screen).isNotEmpty()
        Step.ReadImages -> ReceiptMatch.images(screen).isNotEmpty()
        is Step.ReadValue -> ScreenMatch.targets(screen, read.at, read.verb).singleOrNull()?.let {
            !it.password && !it.text.isNullOrBlank()
        } == true
        else -> false
    }

    fun back(screen: Screen): Element? = screen.listed.singleOrNull {
        it.role == Role.BTN && Flag.TAP in it.flags && Flag.DISABLED !in it.flags && it.fullLabel?.let(::isBack) == true
    }

    fun isBack(label: String) = label.equals("Back", true) || label.equals("Navigate up", true)

    fun choices(current: Screen, read: Step, advisory: Boolean) = buildList {
        if (advisory && ready(current, read)) add(READ)
        if (back(current) != null) add(BACK)
        if (current.listed.count { Flag.SCROLL in it.flags && Flag.DISABLED !in it.flags } == 1) {
            add(FORWARD)
            add(BACKWARD)
        }
    }
}

/** Evidence for opening the receipt picker from a matched transaction's detail page. */
internal data class ReceiptDetailControl(val detail: Screen, val target: Element) {
    companion object {
        fun find(screen: Screen, pair: MatchedPair, goal: WrittenGoal.Shown, next: Step.Tap): ReceiptDetailControl? {
            if (goal.evidence != null || !goal.label.text.equals("Attach", true) ||
                next.stepClass != StepClass.READ || next.goal !is WrittenGoal.Shown ||
                next.at !is At.Named || next.at.label != goal.label.text) return null
            val text = screen.listed.filter { it.role == Role.TXT && !it.password &&
                Flag.TAP !in it.flags && Flag.DISABLED !in it.flags }.mapNotNull { it.fullLabel }
            val details = text.singleOrNull {
                ReceiptText.amounts(it) == pair.row.amounts && ReceiptText.days(it) == pair.row.days
            } ?: return null
            if (text.count { it.equals("No receipt", true) } != 1 ||
                text.count { "$it $details" == pair.row.label.text } != 1) return null
            val target = screen.listed.singleOrNull { it.fullLabel.equals("Attach receipt", true) } ?: return null
            if (target.role != Role.BTN || Flag.TAP !in target.flags || Flag.DISABLED in target.flags ||
                ClassRule.onTarget(next, target) != StepClass.READ) return null
            return ReceiptDetailControl(screen, target)
        }
    }
}

/** A read-only navigation tap can open the picker even if its title differs from the planned title. */
internal class PickerTransition private constructor(
    private val source: String,
    val image: Label,
    private val next: Step.Tap,
    private val alternate: AttachmentEvidence?,
) {
    fun target(current: Screen): PickerChoice? {
        if (current.listed.any { it.fullLabel.equals(source, true) }) return null
        val alreadySatisfied = ScreenMatch.holds(next.goal, current, current.app, observedLabels = true)
        if (alreadySatisfied && alternate == null) return null
        val element = current.listed.singleOrNull { it.fullLabel.equals(image.text, true) } ?: return null
        if (element.fullLabel != image.text || element.role != Role.IMG || Flag.TAP !in element.flags ||
            Flag.DISABLED in element.flags || ClassRule.onTarget(next, element) != next.stepClass) return null
        return PickerChoice(element, if (alreadySatisfied) alternate else null)
    }

    companion object {
        fun from(screen: Screen, opening: Step.Tap, button: Element, pair: MatchedPair, next: Step.Tap): PickerTransition? {
            val goal = opening.goal as? WrittenGoal.Shown ?: return null
            if (goal.evidence != null || ClassRule.onTarget(opening, button) != StepClass.READ) return null
            if (screen.elements.any { it.password || it.role == Role.EDIT }) return null
            if (button.role != Role.BTN || Flag.TAP !in button.flags || Flag.DISABLED in button.flags) return null
            val source = button.fullLabel ?: return null
            val image = pair.image.label
            if (image.text.endsWith(Language.CUT_MARK) || next.stepClass == StepClass.IRREVERSIBLE) return null
            if (screen.listed.any { it.fullLabel.equals(image.text, true) }) return null
            val gone = next.goal as? WrittenGoal.Gone
            val proof = if (gone?.label == goal.label) AttachmentEvidence.before(screen, source, pair) else null
            return PickerTransition(source, image, next, proof)
        }
    }
}

internal data class PickerChoice(val element: Element, val attachment: AttachmentEvidence?)

internal enum class AttachmentObservation { NOT_SHOWN, ATTACHED, ABSENT, UNKNOWN }

/** Tie the new file to the original detail and require the empty field to become a populated field. */
internal class AttachmentEvidence private constructor(
    private val app: PackageName,
    private val control: String,
    private val transaction: String,
    private val emptyFields: Map<String, String>,
    private val file: String,
) {
    val field: String? get() = emptyFields.values.singleOrNull()

    fun confirms(screen: Screen): Boolean {
        if (screen.app != app || screen.listed.any { it.fullLabel.equals(control, true) ||
                it.role == Role.IMG && it.fullLabel.equals(file, true) }) return false
        val labels = values(screen)
        if (labels.count { it == transaction } != 1) return false
        return emptyFields.any { (empty, field) ->
            empty !in labels && labels.count { filled(it, field, file) } == 1
        }
    }

    companion object {
        private val emptyField = Regex("No ([\\p{L}][\\p{L} -]{0,35})", RegexOption.IGNORE_CASE)

        fun before(screen: Screen, control: String, pair: MatchedPair): AttachmentEvidence? {
            val app = screen.app ?: return null
            val labels = values(screen)
            val transaction = labels.singleOrNull {
                ReceiptText.amounts(it) == pair.row.amounts && ReceiptText.days(it) == pair.row.days
            } ?: return null
            val fields = labels.mapNotNull { value ->
                val field = emptyField.matchEntire(value)?.groupValues?.get(1) ?: return@mapNotNull null
                value to field
            }.toMap()
            val file = pair.image.label.text
            if (fields.size != 1 || labels.any { text -> fields.values.any { filled(text, it, file) } }) return null
            return AttachmentEvidence(app, control, transaction, fields, file)
        }

        fun observe(screen: Screen, control: String?, pair: MatchedPair, field: String?): AttachmentObservation {
            if (screen.app == null) return AttachmentObservation.NOT_SHOWN
            val labels = values(screen)
            val transactions = labels.count { ReceiptText.amounts(it) == pair.row.amounts && ReceiptText.days(it) == pair.row.days }
            if (transactions == 0) return AttachmentObservation.NOT_SHOWN
            if (transactions > 1 || field == null) return AttachmentObservation.UNKNOWN
            val file = pair.image.label.text
            val empty = labels.count { emptyField.matches(it) }
            val filled = labels.count { filled(it, field, file) }
            val offered = control != null && screen.listed.any {
                it.fullLabel.equals(control, true) && Flag.TAP in it.flags && Flag.DISABLED !in it.flags
            }
            return when {
                empty == 0 && filled == 1 && !offered -> AttachmentObservation.ATTACHED
                filled == 0 && offered && labels.count { it.equals("No $field", true) } == 1 && empty == 1 ->
                    AttachmentObservation.ABSENT
                else -> AttachmentObservation.UNKNOWN
            }
        }

        private fun values(screen: Screen) = screen.listed.filter {
            it.role == Role.TXT && !it.password && Flag.TAP !in it.flags && Flag.DISABLED !in it.flags
        }.mapNotNull { it.fullLabel }

        private fun filled(value: String, field: String, file: String): Boolean {
            if (!value.endsWith(file)) return false
            val prefix = value.dropLast(file.length)
            return prefix.equals("$field ", true) || prefix.equals("$field: ", true)
        }
    }
}
