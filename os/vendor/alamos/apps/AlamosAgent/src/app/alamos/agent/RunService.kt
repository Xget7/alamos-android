package app.alamos.agent

import android.app.Service
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.SystemClock
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.executor.HeldOffer
import app.alamos.agent.domain.executor.PlanRunner
import app.alamos.agent.domain.function.FunctionList
import app.alamos.agent.platform.executor.HandlerDeadlines
import app.alamos.agent.domain.snapshot.notification.TestSender
import app.alamos.agent.platform.executor.SessionOpener
import app.alamos.agent.platform.function.AppFunctionCaller
import app.alamos.agent.platform.function.AppFunctionCatalog
import app.alamos.agent.platform.function.AppFunctionWatch
import app.alamos.agent.platform.journal.JournalDatabase
import app.alamos.agent.platform.journal.SqliteAgentSessions
import app.alamos.agent.platform.journal.StepDatabaseSchema
import app.alamos.agent.platform.journal.SqlitePendingTransfers
import app.alamos.agent.platform.journal.SqliteReceiptAttachments
import app.alamos.agent.platform.journal.SqliteJournal
import app.alamos.agent.platform.journal.SqliteTaskLedger
import app.alamos.agent.run.RunBinder
import app.alamos.agent.ui.task.AppLabels
import app.alamos.agent.ui.task.RunFeed
import app.alamos.agent.ui.task.RunTaskState
import app.alamos.agent.ui.task.StoredChats
import app.alamos.agent.ui.task.TurnTrace
import java.util.concurrent.Executors

internal class RunService : Service() {
    private lateinit var database: JournalDatabase
    private lateinit var binder: RunBinder
    private lateinit var stopWhenIdle: AutoCloseable
    private lateinit var notice: AutoCloseable
    private lateinit var functionWatch: AutoCloseable

    override fun onCreate() {
        super.onCreate()
        database = JournalDatabase(this, StepDatabaseSchema)
        val journal = SqliteJournal(database)
        val tasks = SqliteTaskLedger(database)
        val transfers = SqlitePendingTransfers(database)
        val attachments = SqliteReceiptAttachments(database)
        val deadlines = HandlerDeadlines(Handler(mainLooper))
        val consent = HeldOffer<IntentSender>()
        val models = CloudPlanners(this)
        val trace: ((String) -> Unit)? = if (android.util.Log.isLoggable("AlamosPerf", android.util.Log.DEBUG)) {
            { line -> android.util.Log.d("AlamosPerf", line) }
        } else null
        val functions = AppFunctionCaller(this, mainExecutor)
        val offered = FunctionList(AppFunctionCatalog(this, functionThread))
        functionWatch = AppFunctionWatch(this, functionThread).watch(offered::refresh)
        offered.refresh()
        val opener = SessionOpener(this, mainExecutor, consent, models::frameVerifier, trace) { screens, role, screenAllowed ->
            PlanRunner(
                screens, deadlines, journal, serial, transfers, traceLine = trace,
                codeSince = { since -> TestSender.codeSince(PlannerInputs.notifications, since) },
                screenDecision = models.screenDecision(role, screenAllowed),
                stepRepair = models.stepRepair(screenAllowed),
                functions = functions,
                attachments = attachments,
            )
        }
        val sessions = SqliteAgentSessions(database)
        val feed = RunFeed(
            opener, RunTaskState(runStrings(this), cachedLabels()), mainExecutor,
            checker = models.resultCheck(),
            discard = { id ->
                serial.execute {
                    try {
                        transfers.clear(id)
                    } finally {
                        attachments.clear(id)
                    }
                }
            },
            ledger = tasks,
            trace = trace?.let { TurnTrace(SystemClock::elapsedRealtime, it) },
            allowAll = models::allowAll,
            archive = StoredChats(sessions, tasks, serial, mainExecutor),
            agent = { port, listener -> models.agent(sessions, port, offered::offered, listener) },
        )
        binder = RunBinder(feed, consent) { startService(Intent(this, RunService::class.java)) }
        stopWhenIdle = feed.observe { state -> if (state == null && !feed.running) stopSelf() }
        notice = RunNotice(this).follow(feed)
        serial.execute {
            val task = runCatching { tasks.selected() }.getOrNull()
            val session = runCatching { tasks.sessionId() }.getOrNull()
            val chat = runCatching { sessions.current() }.getOrNull()
            val pending = runCatching {
                transfers.pending {
                    packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
                        .mapTo(mutableSetOf()) { it.packageName }
                }
            }.getOrNull()
            mainExecutor.execute {
                // A null task or session means the ledger did not read. The feed then refuses
                // a new request instead of sending one with no durable duplicate guard.
                feed.load(session, task, chat?.messages.orEmpty(), chat?.id)
                if (pending != null) feed.restore(pending.runId, pending.plan)
            }
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    override fun onDestroy() {
        functionWatch.close()
        stopWhenIdle.close()
        notice.close()
        binder.feed.stop()
        val closing = database
        serial.execute { closing.close() }
        super.onDestroy()
    }

    private fun cachedLabels(): AppLabels {
        val known = mutableMapOf<PackageName, String>()
        return AppLabels { app ->
            known.getOrPut(app) {
                try {
                    packageManager.getApplicationLabel(
                        packageManager.getApplicationInfo(app.name, PackageManager.ApplicationInfoFlags.of(0)),
                    ).toString()
                } catch (_: PackageManager.NameNotFoundException) {
                    app.name
                }
            }
        }
    }

    private companion object {
        const val RUN_THREAD = "AlamosRun"
        const val FUNCTION_THREAD = "AlamosFunctions"
        val serial = Executors.newSingleThreadExecutor { Thread(it, RUN_THREAD) }
        val functionThread = Executors.newSingleThreadExecutor { Thread(it, FUNCTION_THREAD) }
    }
}
