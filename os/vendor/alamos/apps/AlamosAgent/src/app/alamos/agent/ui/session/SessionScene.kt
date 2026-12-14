package app.alamos.agent.ui.session

import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.task.AlamosVoice
import app.alamos.task.TaskState
import app.alamos.task.VoiceNotice

internal sealed interface SessionScene {
    val takesFocus: Boolean

    data class Task(val state: TaskState) : SessionScene {
        override val takesFocus get() = true
    }

    data class Turn(val scene: TurnScene) : SessionScene {
        override val takesFocus get() = scene.takesFocus
    }

    data class Typing(val sent: String) : SessionScene {
        override val takesFocus get() = true
    }

    data object Aside : SessionScene {
        override val takesFocus get() = false
    }

    data object Waiting : SessionScene {
        override val takesFocus get() = false
    }

    data object Closed : SessionScene {
        override val takesFocus get() = false
    }
}

internal fun sessionSceneOf(turn: TurnDisplay.State, task: TaskState?, taskKnown: Boolean, asking: Boolean): SessionScene {
    val scene = sceneOf(turn)
    if (turn.compact) {
        if (scene == null) return SessionScene.Closed
        return SessionScene.Turn(scene.copy(takesFocus = false))
    }
    if (asking) return if (scene != null && scene.takesFocus) SessionScene.Turn(scene) else SessionScene.Aside
    if (task != null) return SessionScene.Task(task)
    if (turn.phase == TurnDisplay.Phase.TYPING) return if (taskKnown) SessionScene.Typing(turn.transcript) else SessionScene.Waiting
    if (turn.composing && scene != null) return SessionScene.Typing(turn.transcript)
    if (scene == null) return if (taskKnown) SessionScene.Closed else SessionScene.Waiting
    return SessionScene.Turn(scene)
}

internal fun voiceOf(phase: TurnDisplay.Phase): AlamosVoice = when (phase) {
    TurnDisplay.Phase.LISTENING -> AlamosVoice.HEARING
    TurnDisplay.Phase.TRANSCRIBING -> AlamosVoice.THINKING
    else -> AlamosVoice.NONE
}

internal fun noticeOf(notice: TurnDisplay.Notice?): VoiceNotice? = when (notice) {
    TurnDisplay.Notice.NOT_HEARD -> VoiceNotice.NOT_HEARD
    TurnDisplay.Notice.NO_MICROPHONE -> VoiceNotice.NO_MICROPHONE
    null -> null
}
