package app.alamos.agent.platform.function

import android.app.appfunctions.AppFunctionException
import android.app.appfunctions.AppFunctionManager
import android.app.appfunctions.ExecuteAppFunctionRequest
import android.app.appfunctions.ExecuteAppFunctionResponse
import android.app.appsearch.GenericDocument
import android.content.Context
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import app.alamos.agent.domain.function.FunctionCall
import app.alamos.agent.domain.function.FunctionCaller
import app.alamos.agent.domain.function.FunctionOutcome
import java.util.concurrent.Executor

class AppFunctionCaller(context: Context, private val executor: Executor) : FunctionCaller {
    private val manager: AppFunctionManager? = context.getSystemService(AppFunctionManager::class.java)

    override fun call(call: FunctionCall, done: (FunctionOutcome) -> Unit): AutoCloseable {
        val signal = CancellationSignal()
        val functions = manager
        if (functions == null) {
            executor.execute { done(FunctionOutcome.Unavailable) }
            return AutoCloseable(signal::cancel)
        }
        val parameters = GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "")
        call.text.forEach { (name, value) -> parameters.setPropertyString(name, value) }
        val request = ExecuteAppFunctionRequest.Builder(call.name.app, call.name.function)
            .setParameters(parameters.build())
            .build()
        functions.executeAppFunction(
            request,
            executor,
            signal,
            object : OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> {
                override fun onResult(response: ExecuteAppFunctionResponse) {
                    done(FunctionOutcome.Returned(
                        response.resultDocument.getPropertyString(ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE)))
                }

                override fun onError(error: AppFunctionException) {
                    done(FunctionOutcome.Failed(error.errorCode, error.errorMessage))
                }
            })
        return AutoCloseable(signal::cancel)
    }
}
