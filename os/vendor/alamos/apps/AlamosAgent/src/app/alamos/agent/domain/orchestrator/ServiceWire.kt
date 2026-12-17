package app.alamos.agent.domain.orchestrator

internal object ServiceField {
    const val REQUEST_ID = "requestId"
    const val SESSION_ID = "sessionId"
    const val TASK_ID = "taskId"
    const val REQUEST = "request"
    const val PRESENTATION = "presentation"
    const val TITLE = "title"
    const val DESCRIPTION = "description"
    const val INPUT_SOURCE = "inputSource"
    const val ALLOW_CLOUD_VISION = "allowCloudVision"
    const val MESSAGE = "message"
    const val PACKAGE = "package"
    const val FOREGROUND_APP = "foregroundApp"
    const val DEVICE_STATE = "deviceState"
    const val NOTIFICATIONS = "notifications"
    const val LOCALE = "locale"
    const val TIME_ZONE = "timeZone"
    const val SCREENSHOT_JPEG = "screenshotJpeg"
    const val STATUS = "status"
    const val PLAN = "plan"
    const val RUN = "run"
    const val SCREEN = "screen"
    const val OUTCOME = "outcome"
    const val STEP = "step"
    const val REASON = "reason"
    const val SUMMARY = "summary"
    const val CONFIRMED = "confirmed"
    const val GOAL = "goal"
    const val CONTRACT = "contract"
    const val CONTEXT = "context"
    const val TASK = "task"
    const val PURPOSE = "purpose"
    const val OBSERVATION = "observation"
    const val SUPERVISE = "supervise"
    const val ACTIONS = "actions"
    const val ACTION = "action"
    const val VERDICT = "verdict"
    const val ERROR = "error"
    const val CODE = "code"
    const val CAUSE = "cause"
    const val TRIED = "tried"
    const val RESULT = "result"
}

internal object ServiceStatus {
    const val DONE = "done"
    const val STOPPED = "stopped"
    const val NEEDS_CONFIRMATION = "needs_confirmation"
    const val FAILED = "failed"
    const val CONFIRMED = "confirmed"
    const val NOT_CONFIRMED = "not_confirmed"
    const val UNCHECKED = "unchecked"
    const val MATCH = "match"
    const val MISMATCH = "mismatch"
}

internal object ServiceErrorCode {
    const val MISSING_KEY = "missing_key"
    const val USAGE_LIMIT = "usage_limit"
    const val TIMEOUT = "timeout"
    const val REFUSED = "refused"
    const val TRUNCATED = "truncated"
    const val BAD_PLAN = "bad_plan"
}

internal object ServiceErrors {
    fun message(code: String?): ServiceMessage = when (code) {
        ServiceErrorCode.MISSING_KEY -> ServiceMessage.MISSING_KEY
        ServiceErrorCode.USAGE_LIMIT -> ServiceMessage.USAGE_LIMIT
        ServiceErrorCode.TIMEOUT -> ServiceMessage.TIMEOUT
        ServiceErrorCode.REFUSED -> ServiceMessage.REFUSED
        ServiceErrorCode.TRUNCATED -> ServiceMessage.TRUNCATED
        ServiceErrorCode.BAD_PLAN -> ServiceMessage.BAD_PLAN
        else -> ServiceMessage.SERVICE_ERROR
    }
}
