package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.executor.DecisionCall
import app.alamos.agent.domain.executor.ScreenDecision
import app.alamos.agent.domain.executor.ScreenDecisionRequest
import java.util.concurrent.atomic.AtomicBoolean

internal class ServiceScreenDecision(
    private val post: ServicePost,
    private val allowed: (String) -> Boolean,
) : ScreenDecision {
    override fun choose(request: ScreenDecisionRequest, done: (String?) -> Unit): DecisionCall {
        if (!allowed(request.screen) || request.actions.isEmpty()) {
            done(null)
            return DecisionCall {}
        }
        val body = linkedMapOf<String, Any?>(
            ServiceField.REQUEST_ID to request.requestId,
            ServiceField.TASK to request.task,
            ServiceField.PURPOSE to request.purpose,
            ServiceField.SCREEN to request.screen,
            ServiceField.OBSERVATION to request.observation,
            ServiceField.ACTIONS to request.actions,
            ServiceField.SUPERVISE to true,
        )
        request.screenshotJpeg?.let { body[ServiceField.SCREENSHOT_JPEG] = it }
        request.notification?.let { body[ServiceField.NOTIFICATIONS] = it }
        val finished = AtomicBoolean()
        val call = post.post(ServiceEndpoint.EXECUTE_STEP, body) { response ->
            if (finished.compareAndSet(false, true)) {
                val answer = (response as? ServiceResponse.Answer)?.body
                val action = answer?.get(ServiceField.ACTION) as? String
                done(action?.takeIf {
                    answer?.get(ServiceField.REQUEST_ID) == request.requestId && it in request.actions && allowed(request.screen)
                })
            }
        }
        return DecisionCall {
            if (finished.compareAndSet(false, true)) call.cancel()
        }
    }
}
