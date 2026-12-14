package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.executor.ImageVerdict
import app.alamos.agent.domain.executor.StepContext
import app.alamos.agent.domain.planner.read.Planning
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal object VerifyContract {
    const val ID = "verify-1"
}

internal class ServiceImageCheck(private val post: ServicePost) {
    fun verify(goal: String, jpeg: String, context: StepContext? = null, done: (ImageVerdict) -> Unit): Planning {
        val id = UUID.randomUUID().toString()
        val finished = AtomicBoolean()
        val body = linkedMapOf<String, Any?>(ServiceField.REQUEST_ID to id, ServiceField.GOAL to goal)
        if (context != null) {
            body[ServiceField.CONTRACT] = VerifyContract.ID
            body[ServiceField.CONTEXT] = mapOf(
                ServiceField.PACKAGE to context.app.name,
                ServiceField.TASK to context.task,
                ServiceField.PURPOSE to context.purpose,
            )
        }
        body[ServiceField.SCREENSHOT_JPEG] = jpeg
        val call = post.post(ServiceEndpoint.VERIFY, body) { response ->
            val body = (response as? ServiceResponse.Answer)?.body
            val verdict = if (body?.get(ServiceField.REQUEST_ID) == id) body[ServiceField.VERDICT] else null
            if (finished.compareAndSet(false, true)) {
                done(when (verdict) {
                    ServiceStatus.MATCH -> ImageVerdict.MATCH
                    ServiceStatus.MISMATCH -> ImageVerdict.MISMATCH
                    else -> ImageVerdict.UNCERTAIN
                })
            }
        }
        return Planning {
            if (finished.compareAndSet(false, true)) call.cancel()
        }
    }
}
