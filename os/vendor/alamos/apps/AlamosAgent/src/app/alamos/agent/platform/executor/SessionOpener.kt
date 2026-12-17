package app.alamos.agent.platform.executor

import app.alamos.agent.domain.command.Browse
import app.alamos.agent.domain.executor.BrowseHandle
import app.alamos.agent.domain.executor.HiddenScreen
import android.content.Context
import android.content.IntentSender
import android.util.Log
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.ScreenName
import app.alamos.agent.domain.executor.ActionResult
import app.alamos.agent.domain.executor.FailureReason
import app.alamos.agent.domain.executor.HeldOffer
import app.alamos.agent.domain.executor.HiddenScreens
import app.alamos.agent.domain.executor.JournalStep
import app.alamos.agent.domain.executor.OpenListener
import app.alamos.agent.domain.executor.PlanOpener
import app.alamos.agent.domain.executor.PlanRunner
import app.alamos.agent.domain.executor.SessionNames
import app.alamos.agent.domain.executor.StepTrace
import app.alamos.agent.domain.executor.TraceText
import app.alamos.agent.domain.executor.WhatsAppCall
import app.alamos.agent.platform.device.KeyguardLockScreen
import app.alamos.agent.domain.command.VisualRole
import app.alamos.agent.platform.device.screen.FrameVerifiers
import app.alamos.agent.platform.device.screen.SessionScreen
import com.android.extensions.computercontrol.ComputerControlExtensions
import com.android.extensions.computercontrol.ComputerControlSession
import java.util.concurrent.Executor

internal class SessionOpener(
    private val context: Context,
    private val main: Executor,
    private val consent: HeldOffer<IntentSender>,
    private val frameVerifier: (VisualRole?) -> FrameVerifiers,
    private val traceLine: ((String) -> Unit)?,
    private val runnerFor: (HiddenScreens, VisualRole?, (String) -> Boolean) -> PlanRunner,
) : PlanOpener {
    private val sessionNames = SessionNames()
    private var parked: Opening? = null

    override fun discardBrowse(): Boolean {
        val old = parked ?: return false
        old.close()
        return true
    }

    override fun open(runId: String, plan: Plan, listener: OpenListener): AutoCloseable {
        val old = parked
        if (plan.browse == Browse.INSPECT) {
            if (old != null && old.resume(plan, listener)) return old
            discardBrowse()
            main.execute { listener.onFailed(FailureReason.SESSION_CLOSED) }
            return AutoCloseable {}
        }
        discardBrowse()
        val extension = try {
            ComputerControlExtensions.getInstance(context)
        } catch (_: NoClassDefFoundError) {
            null
        }
        return Opening(runId, plan, listener, extension).also { it.next() }
    }

    private inner class Opening(
        private val runId: String,
        private val plan: Plan,
        private var listener: OpenListener,
        private val extension: ComputerControlExtensions?,
    ) : BrowseHandle {
        private val names = plan.screens
        private val lanes = LinkedHashMap<ScreenName, Lane>()
        private var pending: Lane? = null
        private var handingOver = false
        private var closed = false
        private var lost = false
        private var blocked = false

        override fun park(): Boolean {
            if (closed || lost || handingOver || blocked || lanes.size != 1) return false
            parked = this
            listener = object : OpenListener {
                override fun onOpened(runner: PlanRunner) = Unit
                override fun onFailed(reason: FailureReason) = close()
                override fun onBlocked(reason: FailureReason) = close()
                override fun onClosed() = close()
            }
            return true
        }

        fun resume(next: Plan, receiver: OpenListener): Boolean {
            if (closed || lost || blocked || handingOver || plan.apps != next.apps || plan.visual != next.visual) return false
            val name = next.screens.single()
            val live = lanes.values.single().hidden()
            parked = null
            listener = receiver
            val resumed = object : HiddenScreen by live {
                override fun open(app: PackageName, done: (ActionResult) -> Unit) {
                    live.read(app) { done(if (it?.app == app) ActionResult.DONE else ActionResult.FAILED) }
                }
            }
            main.execute {
                if (!closed) receiver.onOpened(runnerFor(HiddenScreens { resumed }, next.visual) {
                    it == name.name && live.previewAllowed()
                })
            }
            return true
        }

        fun next() {
            if (closed) return
            val name = names.getOrNull(lanes.size) ?: return main.execute {
                if (!closed) {
                    val screens = lanes.mapValues { it.value.hidden() }
                    val byName = screens.mapKeys { it.key.name }
                    val runner = runnerFor(HiddenScreens { screens.getValue(it) }, plan.visual) { name ->
                        byName[name]?.previewAllowed() == true
                    }
                    listener.onOpened(runner)
                }
            }
            val lane = Lane(name, plan.apps(name)).also { pending = it }
            lane.requested()
            val callAudio = extension != null && WhatsAppCall.usesPhoneAudio(plan, listener.approvedEffects)
            if (callAudio && !CallAudio.prepare(context)) {
                main.execute {
                    if (!closed && pending === lane) {
                        close()
                        listener.onFailed(if (KeyguardLockScreen(context).shows()) FailureReason.DEVICE_LOCKED
                            else FailureReason.SYSTEM_REQUEST)
                    }
                }
                return
            }
            val refusal = if (extension == null) ComputerControlSession.ERROR_UNKNOWN else try {
                extension.requestSession(
                    ComputerControlSession.Params.Builder(context)
                        .setName(if (callAudio) WhatsAppCall.AUDIO_SESSION else sessionNames.next(name))
                        .setTargetPackageNames(lane.targets.map { it.name })
                        .build(),
                    main, lane,
                )
                null
            } catch (e: IllegalArgumentException) {
                Log.w(OpenerText.TAG, OpenerText.REFUSED + name.name, e)
                ComputerControlSession.ERROR_UNKNOWN
            } catch (e: SecurityException) {
                Log.w(OpenerText.TAG, OpenerText.REFUSED + name.name, e)
                ComputerControlSession.ERROR_PERMISSION_DENIED
            }
            if (refusal != null) main.execute { lane.onSessionCreationFailed(refusal) }
        }

        override fun close() {
            if (closed) return
            closed = true
            if (parked === this) parked = null
            consent.withdraw()
            pending?.abandon()
            pending = null
            lanes.values.forEach { it.release() }
        }

        private inner class Lane(private val name: ScreenName, val targets: List<PackageName>) :
            ComputerControlSession.Callback, ComputerControlSession.LifecycleCallback {
            private val trace = traceLine?.let {
                StepTrace(JournalStep(runId, plan.version, 0, null, name), TraceText.NONE, System::nanoTime, it)
            }
            private var opening: Int? = null
            private var life: Int? = null
            private var session: ComputerControlSession? = null
            private var screen: SessionScreen? = null

            fun hidden(): SessionScreen = checkNotNull(screen)

            fun requested() {
                opening = trace?.start(TraceText.SESSION_OPEN)
            }

            fun abandon() {
                trace?.finish(opening, TraceText.CANCELLED)
            }

            override fun onSessionPending(sender: IntentSender) {
                if (!closed && pending === this) consent.offer(sender)
            }

            override fun onSessionCreated(created: ComputerControlSession) {
                if (closed || pending !== this) {
                    created.close()
                    return
                }
                pending = null
                consent.withdraw()
                trace?.finish(opening, TraceText.OPENED)
                life = trace?.start(TraceText.SESSION)
                session = created
                created.setLifecycleCallback(main, this)
                screen = SessionScreen(created, frameVerifier(plan.visual), KeyguardLockScreen(context), {
                    context.packageManager.checkPermission(android.Manifest.permission.RECORD_AUDIO, "com.whatsapp") ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                }, {
                    android.provider.Settings.Global.getInt(context.contentResolver, "alamos_repair_vision", 0) == 1
                }, ::handOver)
                lanes[name] = this
                next()
            }

            override fun onSessionCreationFailed(errorCode: Int) {
                if (closed || pending !== this) return
                pending = null
                trace?.finish(opening, TraceText.failed(errorCode))
                close()
                listener.onFailed(reason(errorCode))
            }

            override fun onSessionClosed() {
                Log.w(OpenerText.TAG, OpenerText.CLOSED_BY_SYSTEM + name.name)
                if (closed || handingOver || lost || blocked) return
                lost = true
                listener.onClosed()
            }

            override fun onActive() = Unit

            override fun onClosed(reason: Int) = Unit

            override fun onBlocked(reason: Int, target: String?) {
                Log.w(OpenerText.TAG, OpenerText.BLOCKED + name.name + OpenerText.REASON + reason + OpenerText.TARGET + target)
                if (closed || handingOver || blocked) return
                val cause = when (reason) {
                    ComputerControlSession.BLOCK_REASON_SECURE_CONTENT -> FailureReason.SIGN_IN_NEEDED
                    ComputerControlSession.BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH -> FailureReason.SYSTEM_REQUEST
                    else -> return
                }
                if (cause == FailureReason.SIGN_IN_NEEDED) screen?.blockPreviews()
                if (targets.none { it.name == target } && (cause != FailureReason.SYSTEM_REQUEST || targets.size != 1)) return
                blocked = true
                listener.onBlocked(cause)
            }

            private fun handOver(done: (ActionResult) -> Unit) = main.execute {
                val live = session
                if (closed || lost || handingOver || live == null) return@execute done(ActionResult.FAILED)
                handingOver = true
                done(
                    try {
                        live.handOverApplications()
                        ActionResult.DONE
                    } catch (e: RuntimeException) {
                        Log.w(OpenerText.TAG, OpenerText.HAND_OVER_FAILED + name.name, e)
                        handingOver = false
                        ActionResult.FAILED
                    },
                )
            }

            fun release() {
                trace?.finish(life, TraceText.CLOSED, screen?.display?.let(TraceText::display).orEmpty())
                screen?.close()
                screen = null
                session?.close()
                session = null
            }

            private fun reason(errorCode: Int) = when (errorCode) {
                ComputerControlSession.ERROR_PERMISSION_DENIED -> FailureReason.NOT_ALLOWED
                ComputerControlSession.ERROR_DEVICE_LOCKED -> FailureReason.DEVICE_LOCKED
                ComputerControlSession.ERROR_SESSION_LIMIT_REACHED -> FailureReason.SCREEN_LIMIT
                else -> FailureReason.NO_SESSION
            }
        }
    }
}

private object OpenerText {
    const val TAG = "AlamosScreen"
    const val CLOSED_BY_SYSTEM = "session closed by the system screen="
    const val REFUSED = "session request refused screen="
    const val BLOCKED = "session blocked screen="
    const val HAND_OVER_FAILED = "hand over refused screen="
    const val REASON = " reason="
    const val TARGET = " target="
}
