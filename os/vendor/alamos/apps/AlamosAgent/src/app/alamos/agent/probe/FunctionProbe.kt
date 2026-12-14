package app.alamos.agent.probe

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import app.alamos.agent.domain.function.FunctionCall
import app.alamos.agent.domain.function.FunctionName
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.agent.platform.function.AppFunctionCaller

class FunctionProbe : Activity() {
    private var running: AutoCloseable? = null
    private var ended = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.TYPE == FunctionProbeText.USER_BUILD) {
            finish()
            return
        }
        val app = intent.getStringExtra(FunctionProbeText.APP_EXTRA)
        val function = intent.getStringExtra(FunctionProbeText.FUNCTION_EXTRA)
        val name = intent.getStringExtra(FunctionProbeText.NAME_EXTRA)
        val value = intent.getStringExtra(FunctionProbeText.VALUE_EXTRA)
        if (app == null || function == null || name == null || value == null) {
            report(FunctionProbeText.NO_EXTRAS)
            finish()
            return
        }
        val granted = checkSelfPermission(Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM) == PackageManager.PERMISSION_GRANTED
        report(FunctionProbeText.GRANT + granted)
        val count = intent.getIntExtra(FunctionProbeText.COUNT_EXTRA, 1)
        next(AppFunctionCaller(this, mainExecutor), app, function, name, value, 1, count)
    }

    private fun next(
        caller: AppFunctionCaller,
        app: String,
        function: String,
        name: String,
        value: String,
        index: Int,
        count: Int,
    ) {
        if (index > count || ended) {
            report(FunctionProbeText.DONE)
            if (!isFinishing) finish()
            return
        }
        val start = SystemClock.elapsedRealtimeNanos()
        running = caller.call(FunctionCall(FunctionName(app, function), mapOf(name to value + index))) { outcome ->
            val micros = (SystemClock.elapsedRealtimeNanos() - start) / NANOS_PER_MICRO
            report(FunctionProbeText.CALL + index + FunctionProbeText.MICROS + micros + " " + line(outcome))
            next(caller, app, function, name, value, index + 1, count)
        }
    }

    private fun line(outcome: FunctionOutcome): String = when (outcome) {
        is FunctionOutcome.Returned -> FunctionProbeText.RETURNED + outcome.value
        is FunctionOutcome.Failed -> FunctionProbeText.FAILED + outcome.code + " " + outcome.message
        FunctionOutcome.Unavailable -> FunctionProbeText.UNAVAILABLE
    }

    private fun report(message: String) {
        Log.i(FunctionProbeText.TAG, message)
    }

    override fun onDestroy() {
        ended = true
        running?.close()
        super.onDestroy()
    }

    private companion object {
        const val NANOS_PER_MICRO = 1000L
    }
}

private object FunctionProbeText {
    const val TAG = "AlamosFunctionProbe"
    const val USER_BUILD = "user"
    const val APP_EXTRA = "app"
    const val FUNCTION_EXTRA = "function"
    const val NAME_EXTRA = "name"
    const val VALUE_EXTRA = "value"
    const val COUNT_EXTRA = "count"
    const val NO_EXTRAS = "Supply the app, function, name and value extras."
    const val GRANT = "EXECUTE_APP_FUNCTIONS_SYSTEM granted="
    const val CALL = "call "
    const val MICROS = " micros="
    const val RETURNED = "returned "
    const val FAILED = "failed "
    const val UNAVAILABLE = "AppFunctionManager is not available."
    const val DONE = "Probe ended."
}
