package app.alamos.agent.domain.agent

import app.alamos.agent.domain.command.PlanWire
import app.alamos.agent.domain.executor.Escalation
import app.alamos.agent.domain.executor.Preview
import app.alamos.agent.domain.executor.PreviewMove
import app.alamos.agent.domain.executor.RepairTry
import app.alamos.agent.domain.executor.RunWire
import app.alamos.agent.domain.function.FunctionOutcome
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.snapshot.state.InstalledApp

internal object ToolName {
    const val START_TASK = "start_task"
    const val STOP_TASK = "stop_task"
    const val BROWSER_OPEN = "browser_open"
    const val BROWSER_FOLLOW = "browser_follow"
    val BROWSER = setOf(BROWSER_OPEN, BROWSER_FOLLOW)
}

internal object ToolField {
    const val OK = "ok"
    const val TEXT = "text"
    const val CANDIDATES = "candidates"
    const val RESOLVED_APPS = "resolvedApps"
    const val PACKAGE = "package"
    const val LABEL = "label"
    const val STATUS = "status"
    const val STEP = "step"
    const val REASON = "reason"
    const val EVIDENCE = "evidence"
    const val TITLE = "title"
    const val DESCRIPTION = "description"
    const val PLAN = "plan"
    const val URL = "url"
    const val LINK = "link"
    const val SCREEN = "screen"
    const val ESCALATION = "escalation"
    const val KIND = "kind"
    const val CAUSE = "cause"
    const val TRIED = "tried"
    const val RESULT = "result"
    const val ERROR = "error"
    const val CALLS = "calls"
}

internal object ToolText {
    const val NO_TASK_RUNNING = "No task is running."
    const val INTERRUPTED = "The phone stopped before this call ended. The result is not known."
    const val STOPPED_BY_USER = "The user stopped the turn. This call did not end."
    const val ROUND_LIMIT = "The phone reached the limit of model rounds for this message. This call did not run."
    const val BAD_ARGUMENTS = "The arguments are not a JSON object."
    const val READ_FAILED = "The phone could not run this read."
    const val CALL_FAILED = "The phone could not run this call."
    const val ONE_TASK = "Only one start_task call can run for one answer. No call of this answer ran."
    const val BAD_PRESENTATION = "The task needs a title of at most 80 characters and a description of at most 300 characters, each on one line."
    const val NO_PLAN = "The task needs a plan object."
    const val BAD_PLAN_VERSION = "The plan has an unknown version."
    const val FIRST_STEP_OPEN = "The first step of the plan must open an app or call a function."
    const val LOCKED = "The phone is locked."
    const val CHECK_FAILED = "The phone could not check the plan."
    const val TASK_OPEN = "Another task is open on the phone."
    const val ERROR_SEPARATOR = "; "
    const val MAX_TEXT = 3_000
    const val MAX_CALL_TEXT = 2_000
    const val MAX_TURN_TOOL_RESULT_CHARS = 6_000
    const val PREVIEW_NO_PAIRS = "No row matched a picture. The phone opened no item and changed nothing."
    const val PREVIEW_LIST_NOT_SHOWN = " The list did not show again after the back key presses."
    const val PREVIEW_LIST = "the list"
    const val FUNCTION_UNAVAILABLE = "unavailable: The phone has no AppFunction service."
    const val FUNCTION_CODE = "failed: The function gave the error code "
    const val FUNCTION_CODE_END = "."

    fun previewed(pairs: Int, screens: Int) =
        "Previewed the first of $pairs ${if (pairs == 1) "pair" else "pairs"} in $screens ${if (screens == 1) "screen" else "screens"}. Nothing changed."

    fun previewDropped(screens: Int) =
        " The size limit removed the last ${if (screens == 1) "screen" else "$screens screens"} from this result."

    fun previewHeading(number: Int, count: Int, move: PreviewMove?) = "Screen $number of $count: " +
        if (move == null) PREVIEW_LIST else "after ${move.verb.wire}" + move.label?.let { " \"$it\"" }.orEmpty()
}

internal enum class TaskResultStatus(val wire: String) {
    CONFIRMED("confirmed"),
    FAILED("failed"),
    NOT_CONFIRMED("not_confirmed"),
    STOPPED("stopped"),
    CONSENT_DECLINED("consent_declined"),
    REJECTED("rejected"),
    RUNNING("running"),
}

internal object ToolResults {
    fun read(ok: Boolean, text: String): String =
        JsonText.write(mapOf(ToolField.OK to ok, ToolField.TEXT to cut(text)))

    fun page(read: PageRead): String = when (read) {
        is PageRead.Page -> JsonText.write(mapOf(ToolField.OK to true, ToolField.TEXT to PageText.of(read)))
        is PageRead.Failed -> read(false, read.reason)
    }

    fun resolved(text: String, apps: List<InstalledApp>, candidates: List<InstalledApp> = emptyList()): String = JsonText.write(
        mapOf(
            ToolField.OK to true,
            ToolField.TEXT to cut(text),
            ToolField.CANDIDATES to candidates.map { mapOf(ToolField.PACKAGE to it.packageName, ToolField.LABEL to it.label) },
            ToolField.RESOLVED_APPS to apps.map { mapOf(ToolField.PACKAGE to it.packageName, ToolField.LABEL to it.label) },
        ),
    )

    fun task(
        status: TaskResultStatus,
        step: Int? = null,
        reason: String? = null,
        evidence: String? = null,
        screen: String? = null,
        escalation: Escalation? = null,
        calls: Map<Int, FunctionOutcome> = emptyMap(),
        screenLimit: Int = ToolText.MAX_TEXT,
    ): String =
        JsonText.write(buildMap {
            put(ToolField.STATUS, status.wire)
            step?.let { put(ToolField.STEP, it) }
            reason?.let { put(ToolField.REASON, cut(it)) }
            evidence?.let { put(ToolField.EVIDENCE, cut(it)) }
            screen?.let { put(ToolField.SCREEN, cut(it, screenLimit)) }
            escalation?.let { put(ToolField.ESCALATION, escalated(it)) }
            if (calls.isNotEmpty()) put(ToolField.CALLS, called(calls))
        })

    fun previewed(preview: Preview, calls: Map<Int, FunctionOutcome> = emptyMap()): String {
        if (preview.pairs == 0) return task(TaskResultStatus.CONFIRMED, evidence = ToolText.PREVIEW_NO_PAIRS, calls = calls)
        val count = preview.screens.size
        val blocks = preview.screens.mapIndexed { index, it -> ToolText.previewHeading(index + 1, count, it.move) + "\n" + it.block }
        val kept = (count downTo 1).firstOrNull { blocks.take(it).joinToString("\n").length <= ToolText.MAX_TURN_TOOL_RESULT_CHARS }
            ?: count.coerceAtMost(1)
        val text = blocks.take(kept).joinToString("\n").takeIf { kept > 0 }
        val evidence = ToolText.previewed(preview.pairs, count) +
            (if (preview.listShown) "" else ToolText.PREVIEW_LIST_NOT_SHOWN) +
            (if (kept < count) ToolText.previewDropped(count - kept) else "")
        return task(TaskResultStatus.CONFIRMED, evidence = evidence, screen = text, calls = calls, screenLimit = ToolText.MAX_TURN_TOOL_RESULT_CHARS)
    }

    private fun called(calls: Map<Int, FunctionOutcome>): List<Map<String, Any>> =
        calls.entries.sortedBy { it.key }.map { (index, outcome) ->
            mapOf(
                ToolField.STEP to index + 1,
                when (outcome) {
                    is FunctionOutcome.Returned -> ToolField.RESULT to cut(outcome.value.orEmpty(), ToolText.MAX_CALL_TEXT)
                    is FunctionOutcome.Failed -> ToolField.ERROR to cut(outcome.message?.takeIf { it.isNotBlank() } ?: (ToolText.FUNCTION_CODE + outcome.code + ToolText.FUNCTION_CODE_END), ToolText.MAX_CALL_TEXT)
                    FunctionOutcome.Unavailable -> ToolField.ERROR to ToolText.FUNCTION_UNAVAILABLE
                },
            )
        }

    private fun escalated(escalation: Escalation): Map<String, Any?> = buildMap {
        put(ToolField.KIND, escalation.kind.wire)
        escalation.cause?.let { put(ToolField.CAUSE, it.wire) }
        put(ToolField.TRIED, escalation.tried.map {
            when (it) {
                is RepairTry.Ran -> mapOf(ToolField.STEP to PlanWire.step(it.step), ToolField.RESULT to RunWire.result(it.result))
                is RepairTry.Rejected -> mapOf(
                    ToolField.STEP to RunWire.answer(it.answer),
                    ToolField.RESULT to RunWire.REJECTED,
                    ToolField.ERROR to RunWire.errors(it.errors),
                )
            }
        })
    }

    fun stop(stopped: Boolean): String = JsonText.write(
        if (stopped) mapOf(ToolField.OK to true) else mapOf(ToolField.OK to false, ToolField.TEXT to ToolText.NO_TASK_RUNNING),
    )

    fun interrupted(call: ToolCall): String =
        if (call.name == ToolName.START_TASK) task(TaskResultStatus.FAILED, reason = ToolText.INTERRUPTED)
        else read(false, ToolText.INTERRUPTED)

    fun refused(call: ToolCall, reason: String): String =
        if (call.name == ToolName.START_TASK) task(TaskResultStatus.REJECTED, reason = reason)
        else read(false, reason)

    fun stoppedByUser(call: ToolCall): String =
        if (call.name == ToolName.START_TASK) task(TaskResultStatus.STOPPED, reason = ToolText.STOPPED_BY_USER)
        else read(false, ToolText.STOPPED_BY_USER)

    fun resolvedPackages(content: String): List<String> {
        val root = runCatching { JsonText.read(content) }.getOrNull() as? Map<*, *> ?: return emptyList()
        if (root[ToolField.OK] != true) return emptyList()
        val apps = root[ToolField.RESOLVED_APPS] as? List<*> ?: return emptyList()
        return apps.mapNotNull { (it as? Map<*, *>)?.get(ToolField.PACKAGE) as? String }
    }

    private fun cut(text: String, max: Int = ToolText.MAX_TEXT): String =
        if (text.length <= max) text else text.take(max).dropLastWhile { it.isHighSurrogate() }
}
