package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Step
import app.alamos.agent.domain.command.Verb

internal data class Preview(val pairs: Int, val screens: List<PreviewScreen>, val listShown: Boolean) {
    companion object {
        const val LOOKS = 3
        const val EXTRA_BACK_PRESSES = 1
    }
}

internal data class PreviewScreen(val move: PreviewMove?, val block: String)

internal data class PreviewMove(val verb: Verb, val label: String?) {
    companion object {
        fun of(step: Step): PreviewMove = PreviewMove(
            step.verb,
            when (step) {
                is Step.Targeted -> step.at.label
                is Step.Press -> step.key.wire
                is Step.Scroll -> step.direction.wire
                else -> null
            },
        )
    }
}
