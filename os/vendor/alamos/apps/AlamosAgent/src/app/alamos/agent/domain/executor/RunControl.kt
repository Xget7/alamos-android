package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.Screen
import java.util.UUID
import java.util.concurrent.Executor

internal fun interface ProgressListener {
    fun onProgress(progress: RunProgress)
}

internal class RunControl(
    private val opener: PlanOpener,
    private val main: Executor,
    private val discard: (String) -> Unit = {},
) {
    private var active: Run? = null

    val running: Boolean get() = active != null

    fun start(
        plan: Plan,
        runId: String? = null,
        readFinal: Boolean = false,
        userGoal: String? = null,
        consent: TaskConsent = TaskConsent.NONE,
        listener: ProgressListener,
    ): Boolean {
        if (active != null) return false
        val run = Run(plan, readFinal, runId ?: UUID.randomUUID().toString(), userGoal, consent, listener)
        active = run
        run.open()
        return true
    }

    fun discardBrowse() = opener.discardBrowse()

    fun stop() {
        active?.stop()
    }

    private inner class Run(
        private val plan: Plan,
        private val readFinal: Boolean,
        private val runId: String,
        private val userGoal: String?,
        private val consent: TaskConsent,
        private val listener: ProgressListener,
    ) : OpenListener {
        private var progress = RunProgress.START
        private var opening: AutoCloseable? = null
        private var planRun: PlanRun? = null
        private var ended = false
        private var finalRead: Deadline? = null
        private var pausing = false
        private var generation = 0
        private var reopened = false

        fun open() {
            progress = RunProgress.START
            listener.onProgress(progress)
            val thisSession = ++generation
            fun current() = !ended && generation == thisSession
            val handle = opener.open(runId, plan, object : OpenListener {
                override val approvedEffects get() = current() && consent.coversIrreversible

                override fun onOpened(runner: PlanRunner) {
                    if (current()) this@Run.onOpened(runner)
                }

                override fun onFailed(reason: FailureReason) {
                    if (current()) this@Run.onFailed(reason)
                }

                override fun onBlocked(reason: FailureReason) {
                    if (current()) this@Run.onBlocked(reason)
                }

                override fun onClosed() {
                    if (current()) this@Run.onClosed()
                }
            })
            if (!current()) handle.close() else opening = handle
        }

        fun stop() {
            if (ended) return
            val running = planRun
            if (running == null || finalRead != null || pausing) {
                discard(runId)
                end(RunOutcome.Stopped)
            } else {
                running.stop()
            }
        }

        override fun onOpened(runner: PlanRunner) {
            if (ended || planRun != null) return
            val thisSession = generation
            val events = object : RunListener {
                override fun onEvent(event: RunEvent) {
                    main.execute { if (generation == thisSession) this@Run.onEvent(event, runner) }
                }

                override fun onStepFrame(frame: StepFrame) {
                    main.execute {
                        if (!ended && generation == thisSession) progress = progress.withFrame(frame)
                    }
                }
            }
            planRun = runner.run(runId, plan, userGoal ?: plan.task, events, consent)
        }

        override fun onFailed(reason: FailureReason) {
            if (ended || planRun != null) return
            end(RunOutcome.Failed(progress.reached, reason))
        }

        override fun onBlocked(reason: FailureReason) {
            if (pausing || ended || finalRead != null) return
            val running = planRun ?: return end(RunOutcome.Failed(progress.reached, reason))
            running.fail(reason)
        }

        override fun onClosed() {
            if (ended || pausing) return
            if (finalRead != null) return finish()
            val running = planRun
            if (running == null) {
                end(RunOutcome.Failed(progress.reached, FailureReason.SESSION_CLOSED))
            } else if (plan.canRecoverTransfer && !reopened) {
                reopened = true
                pausing = true
                running.pause { paused ->
                    main.execute {
                        pausing = false
                        if (!paused || ended) return@execute
                        releaseSession()
                        open()
                    }
                }
            } else {
                running.fail(FailureReason.SESSION_CLOSED)
            }
        }

        private fun releaseSession() {
            generation++
            opening?.close()
            opening = null
            planRun = null
        }

        private fun onEvent(event: RunEvent, runner: PlanRunner) {
            if (ended) return
            progress = progress.after(event)
            if (event !is RunEvent.Ended) {
                listener.onProgress(progress)
            } else if (event.outcome == RunOutcome.Done && plan.browse != null) {
                val read = runner.browse(plan) { labels -> main.execute {
                    if (!ended) {
                        progress = progress.copy(observations = labels)
                        finish()
                    }
                } }
                if (ended) read.cancel() else finalRead = read
            } else if ((event.outcome == RunOutcome.Done && readFinal) || event.outcome is RunOutcome.Failed) {
                val failed = (event.outcome as? RunOutcome.Failed)?.index
                val read = runner.readFinal(plan, failed) { screen -> main.execute { finish(screen) } }
                if (ended) read.cancel() else finalRead = read
            } else {
                finish()
            }
        }

        private fun end(outcome: RunOutcome) {
            progress = progress.after(RunEvent.Ended(outcome))
            finish()
        }

        private fun finish(screen: Screen? = null) {
            if (ended) return
            ended = true
            finalRead?.cancel()
            finalRead = null
            val retained = progress.observations != null && (opening as? BrowseHandle)?.park() == true
            if (!retained) opening?.close()
            opening = null
            active = null
            listener.onProgress(progress.copy(finalScreen = screen))
        }
    }
}
