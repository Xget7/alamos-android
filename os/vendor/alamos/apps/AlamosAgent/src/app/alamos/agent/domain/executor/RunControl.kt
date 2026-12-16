package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Plan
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
    private var kept: Kept? = null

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
        release()
        val run = Run(plan, readFinal, runId ?: UUID.randomUUID().toString(), userGoal, consent, listener)
        active = run
        run.open()
        return true
    }

    fun discardBrowse() = opener.discardBrowse()

    /**
     * Gives the app of a failed run to the user, after a check found the result on its screen.
     * Only a run whose plan ends with `show` keeps its app for this. Any other run answers true at once.
     */
    fun handOver(done: (Boolean) -> Unit) {
        val run = kept ?: return done(true)
        run.runner.handOver(run.plan) { given ->
            main.execute {
                if (kept === run) release()
                done(given)
            }
        }
    }

    /** Closes the app that a failed run keeps. */
    fun release() {
        val run = kept ?: return
        kept = null
        run.opening.close()
    }

    fun stop() {
        active?.stop()
    }

    private class Kept(val plan: Plan, val runner: PlanRunner, val opening: AutoCloseable)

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
        private var stopping = false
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
            stopping = true
            val running = planRun
            if (finalRead != null && plan.browse == null) {
                // The run ended before the user stopped it, so its own outcome is the true one.
                discard(runId)
                finish()
            } else if (running == null || finalRead != null || pausing) {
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
                        if (!ended && generation == thisSession) onFrame(frame)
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
            } else if (stopping) {
                finish()
            } else if (event.outcome == RunOutcome.Done && plan.browse != null) {
                val read = runner.browse(plan) { labels -> main.execute {
                    if (!ended) {
                        progress = progress.copy(observations = labels)
                        finish()
                    }
                } }
                if (ended) read.cancel() else finalRead = read
            } else if ((event.outcome == RunOutcome.Done && readFinal && !progress.shown) || event.outcome is RunOutcome.Failed) {
                val failed = (event.outcome as? RunOutcome.Failed)?.index
                val read = runner.readFinal(plan, failed) { screen -> main.execute {
                    progress = progress.copy(finalScreen = screen)
                    finish(runner.takeIf { readFinal && plan.endsOnMainScreen && progress.mayShowResult(plan) })
                } }
                if (ended) read.cancel() else finalRead = read
            } else {
                finish()
            }
        }

        private fun onFrame(frame: StepFrame) {
            progress = progress.withFrame(frame)
            if (progress.outcome == null) listener.onProgress(progress)
        }

        private fun end(outcome: RunOutcome) {
            progress = progress.after(RunEvent.Ended(outcome))
            finish()
        }

        /** [keeps] is the runner that can still give the app to the user. Without it, the app closes now. */
        private fun finish(keeps: PlanRunner? = null) {
            if (ended) return
            ended = true
            finalRead?.cancel()
            finalRead = null
            val app = opening
            val retained = progress.observations != null && (app as? BrowseHandle)?.park() == true
            if (keeps != null && app != null) kept = Kept(plan, keeps, app) else if (!retained) app?.close()
            opening = null
            active = null
            listener.onProgress(progress)
        }
    }
}
