package app.alamos.agent

import android.content.Context
import app.alamos.agent.domain.orchestrator.ServiceMessage
import app.alamos.agent.domain.orchestrator.ServiceMessages

internal fun serviceStrings(context: Context) = ServiceMessages { message ->
    val id = when (message) {
        ServiceMessage.FINAL_SCREEN_MISSING -> R.string.planner_final_screen_missing
        ServiceMessage.FINAL_SCREEN_TOO_LARGE -> R.string.planner_final_screen_too_large
        ServiceMessage.RESULT_UNCHECKED -> R.string.planner_result_unchecked
        ServiceMessage.BAD_CHECK_RESPONSE -> R.string.planner_bad_check_response
        ServiceMessage.BUSY -> R.string.planner_busy
        ServiceMessage.TIMEOUT -> R.string.planner_timeout
        ServiceMessage.UNREACHABLE -> R.string.planner_unreachable
        ServiceMessage.REQUEST_TOO_LARGE -> R.string.planner_request_too_large
        ServiceMessage.NOT_PAIRED -> R.string.planner_not_paired
        ServiceMessage.MISSING_KEY -> R.string.planner_missing_key
        ServiceMessage.USAGE_LIMIT -> R.string.planner_usage_limit
        ServiceMessage.REFUSED -> R.string.planner_refused
        ServiceMessage.TRUNCATED -> R.string.planner_truncated
        ServiceMessage.BAD_PLAN -> R.string.planner_bad_plan
        ServiceMessage.SERVICE_ERROR -> R.string.planner_service_error
        ServiceMessage.BAD_RESPONSE -> R.string.planner_bad_response
        ServiceMessage.STREAM_CUT -> R.string.planner_stream_cut
        ServiceMessage.ROUND_LIMIT -> R.string.planner_round_limit
        ServiceMessage.CONTEXT_FAILED -> R.string.planner_context_failed
    }
    context.getString(id)
}
