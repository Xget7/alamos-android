package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Screen
import app.alamos.agent.domain.command.ScreenBlock
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.RunOutcome
import app.alamos.agent.domain.planner.read.LockScreen
import app.alamos.agent.domain.planner.read.Planning
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class ServiceResultCheck(
    private val post: ServicePost,
    private val lockScreen: LockScreen,
    private val worker: Executor,
    private val deliver: Executor,
    private val messages: ServiceMessages,
) : ResultCheck {
    override fun check(
        request: UserRequest,
        plan: Plan,
        outcome: RunOutcome,
        screen: Screen?,
        done: (CheckResult) -> Unit,
    ): Planning {
        val stopped = AtomicBoolean()
        val call = AtomicReference<Planning>()
        fun finish(result: CheckResult) {
            deliver.execute {
                if (stopped.compareAndSet(false, true)) done(result)
            }
        }
        worker.execute {
            if (stopped.get()) return@execute
            if (lockScreen.shows()) return@execute finish(CheckResult.Locked)
            if (screen == null || screen.app !in plan.apps) {
                return@execute finish(CheckResult.Unchecked(messages.text(ServiceMessage.FINAL_SCREEN_MISSING)))
            }
            val snapshot = ScreenBlock.whole(screen).text.takeIf { it.length <= MAX_SCREEN } ?: ScreenBlock.of(screen).text
            if (snapshot.length > MAX_SCREEN) {
                return@execute finish(CheckResult.Unchecked(messages.text(ServiceMessage.FINAL_SCREEN_TOO_LARGE)))
            }
            val graph = CloudPlanWire.encode(plan)
                ?: return@execute finish(CheckResult.Unchecked(messages.text(ServiceMessage.RESULT_UNCHECKED)))
            val body = buildMap {
                put(ServiceField.REQUEST_ID, request.id.key)
                request.sessionId?.let { put(ServiceField.SESSION_ID, it) }
                request.taskId?.let { put(ServiceField.TASK_ID, it) }
                put(ServiceField.REQUEST, request.text)
                put(ServiceField.PLAN, graph)
                put(ServiceField.RUN, run(outcome))
                put(ServiceField.SCREEN, snapshot)
            }
            val sending = post.post(ServiceEndpoint.CHECK, body) { reply ->
                finish(if (lockScreen.shows()) CheckResult.Locked else answer(request, reply))
            }
            call.set(sending)
            if (stopped.get()) call.getAndSet(null)?.cancel()
        }
        return Planning {
            stopped.set(true)
            call.getAndSet(null)?.cancel()
        }
    }

    private fun run(outcome: RunOutcome): Map<String, Any> = when (outcome) {
        RunOutcome.Done -> mapOf(ServiceField.OUTCOME to ServiceStatus.DONE)
        RunOutcome.Stopped -> mapOf(ServiceField.OUTCOME to ServiceStatus.STOPPED)
        is RunOutcome.Failed -> if (outcome.reason == FailureReason.NEEDS_CONFIRMATION) {
            mapOf(ServiceField.OUTCOME to ServiceStatus.NEEDS_CONFIRMATION, ServiceField.STEP to outcome.index + 1)
        } else {
            mapOf(
                ServiceField.OUTCOME to ServiceStatus.FAILED,
                ServiceField.STEP to outcome.index + 1,
                ServiceField.REASON to outcome.reason.name,
            )
        }
    }

    private fun answer(request: UserRequest, response: ServiceResponse): CheckResult {
        if (response is ServiceResponse.Failed) return CheckResult.Unchecked(response.cause)
        val body = (response as ServiceResponse.Answer).body
        val summary = (body[ServiceField.SUMMARY] as? String)?.trim()?.takeIf { it.length in 1..MAX_SUMMARY }
        val confirmed = body[ServiceField.CONFIRMED] as? Boolean
        if (body[ServiceField.REQUEST_ID] == request.id.key) {
            when (body[ServiceField.STATUS]) {
                ServiceStatus.CONFIRMED -> if (confirmed == true && summary != null) return CheckResult.Confirmed(summary)
                ServiceStatus.NOT_CONFIRMED -> if (confirmed == false && summary != null) return CheckResult.NotConfirmed(summary)
                ServiceStatus.UNCHECKED -> return CheckResult.Unchecked(messages.text(ServiceMessage.RESULT_UNCHECKED))
            }
        }
        return CheckResult.Unchecked(messages.text(ServiceMessage.BAD_CHECK_RESPONSE))
    }

    private companion object {
        const val MAX_SCREEN = 16_000
        const val MAX_SUMMARY = 300
    }
}
