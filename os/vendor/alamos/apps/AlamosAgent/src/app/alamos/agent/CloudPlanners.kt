package app.alamos.agent

import android.content.Context
import android.provider.Settings
import android.content.pm.LauncherApps
import android.os.Process
import android.util.Log
import app.alamos.agent.domain.agent.AgentSessions
import app.alamos.agent.domain.agent.AgentTurnLoop
import app.alamos.agent.domain.agent.AgentTurns
import app.alamos.agent.domain.agent.DeviceAgentTools
import app.alamos.agent.domain.agent.TaskPort
import app.alamos.agent.domain.agent.TurnContext
import app.alamos.agent.domain.agent.TurnEvent
import app.alamos.agent.domain.command.VisualRole
import app.alamos.agent.domain.executor.ScreenDecision
import app.alamos.agent.domain.executor.StepRepair
import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.domain.orchestrator.ServiceScreenDecision
import app.alamos.agent.domain.orchestrator.ServiceStepRepair
import app.alamos.agent.domain.link.PairingStore
import app.alamos.agent.domain.orchestrator.ResultCheck
import app.alamos.agent.domain.orchestrator.ServiceImageCheck
import app.alamos.agent.domain.orchestrator.ServiceResultCheck
import app.alamos.agent.platform.device.KeyguardLockScreen
import app.alamos.agent.platform.device.screen.CloudFrameVerifier
import app.alamos.agent.platform.device.screen.DeviceFrameVerifier
import app.alamos.agent.platform.device.screen.FrameVerifiers
import app.alamos.agent.platform.link.CloudServiceHttp
import app.alamos.agent.platform.link.KeystoreSecretBox
import app.alamos.agent.platform.web.HiddenBrowser
import java.io.File
import java.util.concurrent.Executors

internal class CloudPlanners(caller: Context) {
    private val context = caller.applicationContext
    private val lockScreen = KeyguardLockScreen(context)
    private val access = AllowAllSetting(context)
    private val messages = serviceStrings(context)
    private val identity = app.alamos.agent.platform.link.DeviceSessionIdentity(context.noBackupFilesDir)
    private val post = CloudServiceHttp(
        workers,
        PairingStore(
            File(context.noBackupFilesDir, BACKEND_CONFIG_FILE),
            File(context.noBackupFilesDir, SEALED_PAIRING_FILE),
            KeystoreSecretBox(PAIRING_KEY_ALIAS),
        ) { event -> Log.i(LINK_TAG, PAIRING + event.name) }.load(),
        messages,
        app.alamos.agent.platform.link.SessionTransport(identity::key, identity::next),
        timing = { sequence, elapsed -> Log.i(LINK_TAG, "seq=$sequence exchangeNs=$elapsed") },
    ) { fault -> Log.w(LINK_TAG, fault.line()) }

    private fun cloudVisionAllowed() = Settings.Global.getString(context.contentResolver, FAST_INFERENCE_SETTING) == CLOUD_MODE

    fun allowAll() = access.on()

    fun frameVerifier(role: VisualRole?): FrameVerifiers {
        val device = DeviceFrameVerifier(context)
        val shown = if (role != VisualRole.DEVICE && cloudVisionAllowed()) {
            CloudFrameVerifier(ServiceImageCheck(post), lockScreen, ::cloudVisionAllowed)
        } else device
        return FrameVerifiers(shown, device)
    }

    fun screenDecision(role: VisualRole?, screenAllowed: (String) -> Boolean): ScreenDecision? {
        if (role != VisualRole.CLOUD || !cloudVisionAllowed()) return null
        return ServiceScreenDecision(post) { screen -> cloudVisionAllowed() && screenAllowed(screen) }
    }

    fun stepRepair(screenAllowed: (String) -> Boolean): StepRepair = ServiceStepRepair(post, screenAllowed)

    fun agent(sessions: AgentSessions, tasks: TaskPort, functions: () -> List<PublishedFunction>, listener: (TurnEvent) -> Unit): AgentTurns {
        val device = PlannerInputs.device(context)
        val plannerContext = PlannerInputs.context(context)
        val sources = PlannerInputs.sources(context)
        val launcher = context.getSystemService(LauncherApps::class.java)
        val tools = DeviceAgentTools(
            reads = PlannerInputs.readTools(context),
            apps = device::launchableApps,
            isLaunchable = { pkg -> launcher.getActivityList(pkg, Process.myUserHandle()).isNotEmpty() },
            lockScreen = lockScreen,
            tasks = tasks,
            readers = readers,
            taskThread = context.mainExecutor,
            allowCloudVision = ::cloudVisionAllowed,
            allowAll = ::allowAll,
            browser = HiddenBrowser(context),
            defaults = { sources.defaults() },
            functions = functions,
        )
        return AgentTurnLoop(
            sessions = sessions,
            link = post,
            tools = tools,
            context = { request ->
                TurnContext.from(
                    request.id.source,
                    plannerContext.snapshot(device.read(includeApps = false)),
                    sources.foreground()?.packageName,
                    request.screen,
                    cloudVisionAllowed(),
                    allowAll(),
                )
            },
            lockScreen = lockScreen,
            messages = messages,
            owner = serial,
            deliver = context.mainExecutor,
            listener = listener,
            functions = functions,
            permissionRequest = { command -> AppPermissions.review(context, command, device.launchableApps()) },
            faults = { fault -> Log.w(LINK_TAG, TURN_STREAM + fault.name) },
        )
    }

    fun resultCheck(): ResultCheck {
        return ServiceResultCheck(post, lockScreen, serial, context.mainExecutor, messages)
    }

    private companion object {
        const val BACKEND_CONFIG_FILE = "alamos-backend.json"
        const val SEALED_PAIRING_FILE = "alamos-backend.sealed"
        const val PAIRING_KEY_ALIAS = "alamos-pairing"
        const val PAIRING = "pairing "
        const val FAST_INFERENCE_SETTING = "alamos_fast_inference"
        const val CLOUD_MODE = "cloud"
        const val SERIAL_THREAD = "AlamosPlanner"
        const val LINK_TAG = "AlamosLink"
        const val TURN_STREAM = "turn stream "
        const val READER_THREAD = "AlamosPlannerRead"
        const val LINK_THREAD = "AlamosLink"

        val serial = Executors.newSingleThreadExecutor { Thread(it, SERIAL_THREAD) }
        val readers = Executors.newCachedThreadPool { Thread(it, READER_THREAD) }
        val workers = Executors.newCachedThreadPool { Thread(it, LINK_THREAD) }
    }
}
