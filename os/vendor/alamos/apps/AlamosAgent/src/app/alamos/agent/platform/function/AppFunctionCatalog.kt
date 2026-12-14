package app.alamos.agent.platform.function

import android.app.appfunctions.AppFunctionManager
import android.app.appfunctions.AppFunctionMetadata
import android.app.appfunctions.AppFunctionSearchSpec
import android.app.appfunctions.AppFunctionState
import android.app.appsearch.GenericDocument
import android.content.Context
import android.content.pm.PackageManager
import android.os.OutcomeReceiver
import android.util.Log
import app.alamos.agent.domain.command.StepClass
import app.alamos.agent.domain.function.FunctionCatalog
import app.alamos.agent.domain.function.FunctionName
import app.alamos.agent.domain.function.FunctionParameter
import app.alamos.agent.domain.function.PublishedFunction
import java.util.concurrent.Executor

internal class AppFunctionCatalog(context: Context, private val executor: Executor) : FunctionCatalog {
    private val manager: AppFunctionManager? = context.getSystemService(AppFunctionManager::class.java)
    private val packages: PackageManager = context.packageManager

    override fun read(done: (List<PublishedFunction>) -> Unit) {
        val functions = manager ?: return executor.execute { done(emptyList()) }
        val receiver = object : OutcomeReceiver<List<AppFunctionMetadata>, Exception> {
            override fun onResult(found: List<AppFunctionMetadata>) = states(functions, found, done)

            override fun onError(error: Exception) {
                Log.w(TAG, SEARCH_FAILED, error)
                done(emptyList())
            }
        }
        try {
            functions.searchAppFunctions(AppFunctionSearchSpec.Builder().build(), executor, receiver)
        } catch (error: RuntimeException) {
            Log.w(TAG, SEARCH_FAILED, error)
            executor.execute { done(emptyList()) }
        }
    }

    private fun states(functions: AppFunctionManager, found: List<AppFunctionMetadata>, done: (List<PublishedFunction>) -> Unit) {
        if (found.isEmpty()) return done(emptyList())
        val receiver = object : OutcomeReceiver<List<AppFunctionState>, Exception> {
            override fun onResult(states: List<AppFunctionState>) {
                val enabled = states.associate { it.functionName to it.isEnabled }
                done(published(found) { enabled[it.name] ?: byDefault(it) })
            }

            override fun onError(error: Exception) {
                Log.w(TAG, STATES_FAILED, error)
                done(published(found, ::byDefault))
            }
        }
        try {
            functions.getAppFunctionStates(found.map { it.name }, executor, receiver)
        } catch (error: RuntimeException) {
            Log.w(TAG, STATES_FAILED, error)
            executor.execute { done(published(found, ::byDefault)) }
        }
    }

    private fun published(found: List<AppFunctionMetadata>, enabled: (AppFunctionMetadata) -> Boolean): List<PublishedFunction> {
        val labels = mutableMapOf<String, String>()
        return found.filter(enabled).map { metadata ->
            val document = metadata.metadataDocument
            val app = metadata.name.packageName
            val target = document.getPropertyString(ALAMOS_FOR)?.takeIf { it.isNotBlank() } ?: app
            PublishedFunction(
                name = FunctionName(app, metadata.name.functionIdentifier),
                target = target,
                label = labels.getOrPut(target) { label(target) },
                does = document.getPropertyString(DESCRIPTION).orEmpty(),
                parameters = document.getPropertyDocumentArray(PARAMETERS).orEmpty().map(::parameter),
                alamosClass = document.getPropertyString(ALAMOS_CLASS)?.let { raw -> StepClass.entries.firstOrNull { it.wire == raw } },
                standard = document.getPropertyLongArray(ALAMOS_STANDARD)?.firstOrNull(),
                shows = document.getPropertyBoolean(ALAMOS_SHOWS),
            )
        }
    }

    private fun parameter(document: GenericDocument) = FunctionParameter(
        name = document.getPropertyString(NAME).orEmpty(),
        required = document.getPropertyBoolean(IS_REQUIRED),
        does = document.getPropertyString(DESCRIPTION).orEmpty(),
    )

    private fun byDefault(metadata: AppFunctionMetadata): Boolean =
        metadata.metadataDocument.getPropertyBooleanArray(AppFunctionMetadata.PROPERTY_ENABLED_BY_DEFAULT)?.firstOrNull() ?: true

    private fun label(target: String): String = try {
        packages.getApplicationLabel(packages.getApplicationInfo(target, PackageManager.ApplicationInfoFlags.of(0))).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        target
    }

    private companion object {
        const val TAG = "AlamosFunctions"
        const val SEARCH_FAILED = "The search for app functions failed."
        const val STATES_FAILED = "The states of the app functions did not read. The default states apply."
        const val DESCRIPTION = "description"
        const val PARAMETERS = "parameters"
        const val NAME = "name"
        const val IS_REQUIRED = "isRequired"
        const val ALAMOS_STANDARD = "alamosStandard"
        const val ALAMOS_CLASS = "alamosClass"
        const val ALAMOS_FOR = "alamosFor"
        const val ALAMOS_SHOWS = "alamosShows"
    }
}
