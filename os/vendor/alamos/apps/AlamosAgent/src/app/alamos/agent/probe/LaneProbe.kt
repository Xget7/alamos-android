package app.alamos.agent.probe

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import app.alamos.agent.RunService
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanCheck
import app.alamos.agent.domain.command.PlanCheckResult
import app.alamos.agent.domain.function.PublishedFunction
import app.alamos.agent.platform.function.AppFunctionCatalog
import app.alamos.agent.run.RunBinder
import app.alamos.task.Message
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

class LaneProbe : Activity() {
    private var bound = false
    private var observer: AutoCloseable? = null
    private var consent: AutoCloseable? = null
    private var plan: Plan? = null
    private var runs: RunBinder? = null
    private var entered = false
    private var started = false
    private var asked = false
    private var shown = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            runs = service as RunBinder
            begin()
        }

        override fun onServiceDisconnected(name: ComponentName) = end()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.TYPE == ProbeText.USER_BUILD) {
            finish()
            return
        }
        val text = intent.getStringExtra(ProbeText.PLAN_EXTRA) ?: return reject(ProbeText.NO_PLAN)
        val raw = try {
            plain(JSONTokener(text).nextValue())
        } catch (e: org.json.JSONException) {
            return reject(ProbeText.BAD_JSON + e.message)
        }
        AppFunctionCatalog(this, mainExecutor).read { functions -> check(raw, functions) }
    }

    private fun check(raw: Any?, functions: List<PublishedFunction>) {
        if (isFinishing || isDestroyed) return
        when (val checked = PlanCheck(::installed).check(raw, functions = functions)) {
            is PlanCheckResult.Invalid -> reject(ProbeText.INVALID + checked.errors.joinToString(" | "))
            is PlanCheckResult.Valid -> {
                plan = checked.plan
                bound = bindService(Intent(this, RunService::class.java), connection, Context.BIND_AUTO_CREATE)
                if (!bound) reject(ProbeText.NO_SERVICE)
            }
        }
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        entered = true
        begin()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && asked) assist()
    }

    private fun begin() {
        val binder = runs ?: return
        val checked = plan ?: return
        if (!entered || started) return
        started = true
        val title = intent.getStringExtra(ProbeText.TITLE_EXTRA) ?: ProbeText.TITLE
        consent = binder.onConsent(::ask)
        if (!binder.start(title, listOf(Message(fromUser = true, text = title)), checked)) {
            report(ProbeText.BUSY)
            return end()
        }
        observer = binder.feed.observe(::show)
    }

    private fun assist() {
        if (shown || isFinishing) return
        shown = showAssist(Bundle())
        if (!shown) report(ProbeText.NO_ASSIST)
    }

    private fun installed(): Set<String> =
        packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0)).map { it.packageName }.toSet()

    private fun show(state: TaskState?) {
        val line = state?.let {
            ProbeText.STATE + it.status + " " + it.reached + "/" + it.steps.size + " " + it.step
        } ?: ProbeText.IDLE
        report(line)
        if (state == null) return
        if (state.status != TaskStatus.RUNNING) return end()
        if (state.reached > 0) assist()
    }

    private fun ask(sender: IntentSender) {
        asked = true
        try {
            startIntentSender(sender, null, 0, 0, 0)
        } catch (_: ActivityNotFoundException) {
            report(ProbeText.NO_CONSENT)
            runs?.feed?.stop()
        } catch (e: IntentSender.SendIntentException) {
            report(ProbeText.CONSENT_FAILED + e.message)
            runs?.feed?.stop()
        }
    }

    private fun reject(message: String) {
        report(message)
        end()
    }

    private fun end() {
        release()
        if (bound) unbindService(connection)
        bound = false
        report(ProbeText.DONE)
        if (!isFinishing) finish()
    }

    private fun report(message: String) {
        Log.i(ProbeText.TAG, message)
    }

    override fun onDestroy() {
        release()
        if (bound) unbindService(connection)
        bound = false
        super.onDestroy()
    }

    private fun release() {
        observer?.close()
        observer = null
        consent?.close()
        consent = null
    }

    private fun plain(value: Any?): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().associateWith { plain(value.get(it)) }
        is JSONArray -> (0 until value.length()).map { plain(value.get(it)) }
        JSONObject.NULL -> null
        else -> value
    }
}

private object ProbeText {
    const val TAG = "AlamosLaneProbe"
    const val USER_BUILD = "user"
    const val PLAN_EXTRA = "plan"
    const val TITLE_EXTRA = "title"
    const val TITLE = "Lane probe"
    const val NO_PLAN = "No plan extra."
    const val BAD_JSON = "The plan is not JSON: "
    const val INVALID = "Plan rejected: "
    const val NO_SERVICE = "RunService is not available."
    const val BUSY = "A run is active."
    const val NO_ASSIST = "The assistant did not show."
    const val NO_CONSENT = "This image has no ComputerControl consent screen."
    const val CONSENT_FAILED = "Consent failed: "
    const val STATE = "state "
    const val IDLE = "idle"
    const val DONE = "Probe ended."
}
