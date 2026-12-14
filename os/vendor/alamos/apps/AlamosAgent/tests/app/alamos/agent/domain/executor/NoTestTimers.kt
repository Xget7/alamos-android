package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Verb

internal object NoTestTimers : Deadlines {
    override fun forStep(verb: Verb, expired: () -> Unit) = ScheduledDeadline({ false }) {}
    override fun forScreenRecovery(expired: () -> Unit) = ScheduledDeadline({ false }) {}
    override fun forFinalRead(expired: () -> Unit) = ScheduledDeadline({ false }) {}
    override fun recoverRead(attempt: Int, retry: () -> Unit): Deadline? = null
}
