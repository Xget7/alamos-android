package app.alamos.agent.platform.function

import android.app.appfunctions.AppFunctionManager
import android.app.appfunctions.AppFunctionName
import android.app.appfunctions.AppFunctionObserver
import android.content.Context
import android.util.Log
import java.util.concurrent.Executor

internal class AppFunctionWatch(context: Context, private val executor: Executor) {
    private val manager: AppFunctionManager? = context.getSystemService(AppFunctionManager::class.java)

    fun watch(changed: () -> Unit): AutoCloseable {
        val functions = manager ?: return AutoCloseable {}
        val observer = object : AppFunctionObserver {
            override fun onAppFunctionMetadataChanged(packages: Set<String>) = changed()

            override fun onAppFunctionStatesChanged(names: Set<AppFunctionName>) = changed()
        }
        return try {
            AutoCloseable(functions.observeAppFunctions(executor, observer)::cancel)
        } catch (error: RuntimeException) {
            Log.w(TAG, WATCH_FAILED, error)
            AutoCloseable {}
        }
    }

    private companion object {
        const val TAG = "AlamosFunctions"
        const val WATCH_FAILED = "The phone does not report changes of app functions. The list reads only at the start of the service."
    }
}
