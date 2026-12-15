package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.PlanWire
import app.alamos.agent.domain.executor.DecisionCall
import app.alamos.agent.domain.executor.RepairTry
import app.alamos.agent.domain.executor.RunWire
import app.alamos.agent.domain.executor.StepRepair
import app.alamos.agent.domain.executor.StepRepairRequest
import java.util.concurrent.atomic.AtomicBoolean

internal class ServiceStepRepair(
    private val post: ServicePost,
    private val allowed: (String) -> Boolean,
) : StepRepair {
    override fun supportsSupervision() = true

    override fun repair(request: StepRepairRequest, done: (Any?) -> Unit): DecisionCall {
        if (!allowed(request.lane)) {
            done(null)
            return DecisionCall {}
        }
        val body = linkedMapOf<String, Any?>(
            ServiceField.REQUEST_ID to request.requestId,
            ServiceField.GOAL to request.goal,
            ServiceField.TASK to request.task,
            ServiceField.STEP to PlanWire.step(request.step),
            ServiceField.PURPOSE to request.purpose,
            ServiceField.CAUSE to RunWire.reason(request.cause),
            ServiceField.SCREEN to request.screen,
            ServiceField.TRIED to request.tried.map(::tried),
        )
        if (request.supervise) {
            body[ServiceField.SUPERVISE] = true
            request.screenshotJpeg?.let { body[ServiceField.SCREENSHOT_JPEG] = it }
        }
        request.notification?.let { body[ServiceField.NOTIFICATIONS] = it }
        val finished = AtomicBoolean()
        val call = post.post(ServiceEndpoint.REPAIR_STEP, body) { response ->
            if (finished.compareAndSet(false, true)) {
                val answer = (response as? ServiceResponse.Answer)?.body
                done(answer?.get(ServiceField.STEP)?.takeIf {
                    answer[ServiceField.REQUEST_ID] == request.requestId && allowed(request.lane)
                })
            }
        }
        return DecisionCall {
            if (finished.compareAndSet(false, true)) call.cancel()
        }
    }

    private fun tried(entry: RepairTry): Map<String, Any?> = when (entry) {
        is RepairTry.Ran -> linkedMapOf(
            ServiceField.STEP to PlanWire.step(entry.step),
            ServiceField.RESULT to RunWire.result(entry.result),
        )
        is RepairTry.Rejected -> linkedMapOf(
            ServiceField.STEP to RunWire.answer(entry.answer),
            ServiceField.RESULT to RunWire.REJECTED,
            ServiceField.ERROR to RunWire.errors(entry.errors),
        )
    }
}
