package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.command.WrittenGoal

// Only recognize the English direct-chat flow. Never infer a recipient from message text.
internal class WhatsAppCall private constructor(val recipient: String, val reach: Int) {
    val voice = reach + 1
    val confirm = reach + 2

    fun rows(screen: Screen): List<Element> {
        if (screen.listed.any { it.role == Role.EDIT && it.hint == "Message" }) return emptyList()
        val pictures = screen.listed.filter { it.fullLabel == "$recipient picture" && Flag.TAP in it.flags }
        // Android exposes the name as text. SessionScreen clicks its nearest actionable parent.
        val names = screen.listed.filter { name ->
            name.role == Role.TXT && name.fullLabel == recipient && Flag.DISABLED !in name.flags &&
                pictures.any { aligned(name, it) }
        }
        if (names.isNotEmpty()) return names
        return screen.listed.filter {
            it.role == Role.ITEM && Flag.TAP in it.flags && Flag.DISABLED !in it.flags &&
                it.childLabels.take(2) == listOf("$recipient picture", recipient)
        }
    }

    private fun aligned(label: Element, control: Element): Boolean {
        val center = control.verticalCenter ?: return false
        val height = control.height ?: return false
        val y = label.verticalCenter ?: return false
        return height > 0 && kotlin.math.abs(center - y) <= height / 2
    }

    fun inChat(screen: Screen): Boolean {
        val voice = button(screen, "Voice call") ?: return false
        val header = screen.listed.any {
            (it.role == Role.ITEM && Flag.TAP in it.flags || it.role == Role.TXT) &&
                it.fullLabel == recipient && aligned(it, voice)
        }
        return header && screen.listed.any {
            it.role == Role.EDIT && !it.password && (it.hint == "Message" || it.fullLabel == "Message")
        }
    }

    fun button(screen: Screen, label: String) = screen.listed.singleOrNull {
        it.role == Role.BTN && it.fullLabel == label && Flag.TAP in it.flags && Flag.DISABLED !in it.flags
    }

    fun confirmControl(screen: Screen) = screen.listed.singleOrNull {
        (it.role == Role.BTN || it.role == Role.ITEM) && it.fullLabel == "Call" &&
            Flag.TAP in it.flags && Flag.DISABLED !in it.flags
    }

    fun confirmation(screen: Screen) = screen.listed.count { it.fullLabel == "Start voice call?" } == 1 &&
        confirmControl(screen) != null

    fun microphonePrompt(screen: Screen) = screen.listed.any {
        it.fullLabel == "To call, allow WhatsApp access to your microphone."
    } && button(screen, "Not now") != null

    fun dialing(screen: Screen) = button(screen, "Leave call") != null && screen.listed.any {
        it.fullLabel == recipient || it.description == "End-to-end encrypted voice call with $recipient"
    }

    companion object {
        const val AUDIO_SESSION = "Alamos WhatsApp voice"

        // Only the complete, approved direct-call plan may request phone audio.
        fun usesPhoneAudio(plan: Plan, approved: Boolean): Boolean {
            if (!approved || plan.steps.size != 5 || plan.screens.size != 1 ||
                (plan.steps.first() as? Step.Open)?.app?.name != "com.whatsapp" ||
                plan.steps.last() != Step.Show) return false
            val call = from(plan.steps, 1) ?: return false
            return (call.reach..call.confirm).all { plan.laneApp(it)?.name == "com.whatsapp" } &&
                (plan.steps[call.voice].goal as? WrittenGoal.Shown)?.label?.text == "Start voice call?" &&
                (plan.steps[call.confirm].goal as? WrittenGoal.Shown)?.label?.text == "Leave call"
        }

        fun from(steps: List<Step>, index: Int): WhatsAppCall? {
            val goal = (steps.getOrNull(index) as? Step.Reach)?.goal as? WrittenGoal.Shown ?: return null
            val evidence = goal.evidence ?: return null
            if (goal.label.text != "Message" || evidence.role != Role.EDIT || evidence.within.text.endsWith("…")) return null
            val voice = steps.getOrNull(index + 1) as? Step.Tap ?: return null
            val confirm = steps.getOrNull(index + 2) as? Step.Tap ?: return null
            if (voice.at.label != "Voice call" || confirm.at.label != "Call" ||
                voice.stepClass != StepClass.IRREVERSIBLE || confirm.stepClass != StepClass.IRREVERSIBLE) return null
            return WhatsAppCall(evidence.within.text, index)
        }
    }
}
