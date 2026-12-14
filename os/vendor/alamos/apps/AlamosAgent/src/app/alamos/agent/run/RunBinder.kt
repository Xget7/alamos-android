package app.alamos.agent.run

import android.content.IntentSender
import android.os.Binder
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.executor.HeldOffer
import app.alamos.agent.domain.orchestrator.TaskIntent
import app.alamos.agent.domain.orchestrator.UserRequest
import app.alamos.agent.ui.task.RunFeed
import app.alamos.task.Message

internal fun interface ConsentListener {
    fun onConsent(sender: IntentSender)
}

internal fun interface AskingListener {
    fun onAsking(asking: Boolean)
}

internal class RunBinder(
    val feed: RunFeed,
    private val consent: HeldOffer<IntentSender>,
    private val holdService: () -> Unit,
) : Binder() {
    fun start(title: String, thread: List<Message>, plan: Plan): Boolean {
        holdService()
        return feed.start(title, thread, plan)
    }

    fun ask(request: UserRequest, intent: TaskIntent = request.intent): Boolean {
        holdService()
        return feed.ask(request, intent)
    }

    fun onConsent(listener: ConsentListener): AutoCloseable = consent.attach(listener::onConsent)

    fun onAsking(listener: AskingListener): AutoCloseable = consent.watch(listener::onAsking)
}
