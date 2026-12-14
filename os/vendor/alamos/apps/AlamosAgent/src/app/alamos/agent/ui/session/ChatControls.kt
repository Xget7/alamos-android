package app.alamos.agent.ui.session

import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.agent.ui.bar.BarFeed
import app.alamos.agent.ui.task.AlamosWindow
import app.alamos.task.AlamosScreen
import app.alamos.task.AlamosTab

internal fun bindChatControls(
    board: AlamosScreen, task: AlamosWindow, access: AccessSwitch,
    openLink: (String) -> Unit, settings: () -> Unit, load: (AlamosTab) -> Unit,
    navigate: () -> Unit, opened: (Boolean) -> Unit,
) {
    board.onTalk = TurnDisplay::talk
    board.onDiscard = { TurnDisplay.discard(TurnDisplay.state.turnId) }
    board.onReview = { TurnDisplay.review(TurnDisplay.state.turnId) }
    board.onSendVoice = { TurnDisplay.stop(TurnDisplay.state.turnId) }
    board.level = { BarFeed.heard }
    board.onStop = task::stop
    board.onAction = task::action
    board.onClose = task::close
    board.onOpenLink = openLink
    board.onSettings = settings
    board.onSpeechSettings = {
        val context = board.context
        context.startActivity(android.content.Intent(context, app.alamos.agent.SpeechSettingsActivity::class.java).apply {
            if (context !is android.app.Activity) addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
    board.onTab = load
    board.onOpenChat = { id -> navigate(); task.open(id, opened) }
    board.onOpenTask = { entry -> navigate(); task.openTask(entry, opened) }
    board.onNewChat = {
        navigate()
        if (task.newChat()) {
            board.clearDraft()
            TurnDisplay.compose()
            opened(true)
        }
    }
    board.onAllowAll = { on ->
        access.set(on)
        board.access(access.on())
    }
    board.onSend = { text ->
        val shown = task.state
        if (shown?.acceptsTextReply == true) TurnDisplay.replyTyped(text, shown.taskId) else TurnDisplay.typed(text)
    }
}
