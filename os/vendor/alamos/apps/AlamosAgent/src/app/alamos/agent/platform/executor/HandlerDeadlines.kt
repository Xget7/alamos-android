package app.alamos.agent.platform.executor

import app.alamos.agent.domain.command.Verb
import android.os.Handler
import android.os.SystemClock
import app.alamos.agent.domain.executor.ScheduledDeadline
import app.alamos.agent.domain.executor.Deadlines

internal class HandlerDeadlines(private val handler: Handler) : Deadlines {
    override fun forStep(verb: Verb, expired: () -> Unit) = after(requireNotNull(verb.deadlineMillis), expired)
    override fun forScreenRecovery(expired: () -> Unit) = after(SCREEN_RECOVERY_MS, expired)
    override fun forFinalRead(expired: () -> Unit) = after(FINAL_READ_MS, expired)
    override fun recoverRead(attempt: Int, retry: () -> Unit) =
        if (attempt in 1..MAX_READ_RETRIES) after(FIRST_RETRY_MS * attempt, retry) else null

    override fun retryCode(retry: () -> Unit) = after(FIRST_RETRY_MS, retry)

    private fun after(millis: Long, expired: () -> Unit): ScheduledDeadline {
        val expiry = Runnable(expired)
        val end = SystemClock.uptimeMillis() + millis
        check(handler.postAtTime(expiry, end))
        return ScheduledDeadline({ SystemClock.uptimeMillis() >= end }) { handler.removeCallbacks(expiry) }
    }

    private companion object {
        const val SCREEN_RECOVERY_MS = 10_000L
        const val FINAL_READ_MS = 2_000L
        const val FIRST_RETRY_MS = 125L
        const val MAX_READ_RETRIES = 2
    }
}
