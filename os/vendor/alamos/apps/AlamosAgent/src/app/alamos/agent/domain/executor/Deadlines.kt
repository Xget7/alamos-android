package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Verb

internal fun interface Deadline {
    fun cancel()
}

internal class ScheduledDeadline(val expired: () -> Boolean, private val remove: () -> Unit) : Deadline {
    override fun cancel() = remove()
}

internal interface Deadlines {
    fun forStep(verb: Verb, expired: () -> Unit): ScheduledDeadline
    fun forScreenRecovery(expired: () -> Unit): ScheduledDeadline
    fun forFinalRead(expired: () -> Unit): ScheduledDeadline
    fun recoverRead(attempt: Int, retry: () -> Unit): Deadline?
    fun retryCode(retry: () -> Unit): Deadline? = null
}
