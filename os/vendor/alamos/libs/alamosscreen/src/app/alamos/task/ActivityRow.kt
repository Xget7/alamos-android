package app.alamos.task

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosText
import app.alamos.ui.ShineLabel
import app.alamos.ui.dp
import app.alamos.ui.enter
import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

internal class ActivityRow(context: Context, private val expanded: MutableSet<String>) : LinearLayout(context) {
    private val label = ShineLabel(context, TextRole.ACTIVITY, AssistantColors.RECEIPT, AssistantColors.INK)
    private val details = AlamosText(context, TextRole.RECEIPT, AssistantColors.SECONDARY)
    private var shown: ToolActivity? = null
    private var live: String? = null

    init {
        orientation = VERTICAL
        label.gravity = Gravity.CENTER_VERTICAL
        label.maxLines = 1
        label.ellipsize = TextUtils.TruncateAt.END
        label.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        label.setOnClickListener {
            val id = shown?.id ?: return@setOnClickListener
            if (!expanded.add(id)) expanded.remove(id)
            place()
            if (details.visibility == VISIBLE) details.enter()
        }
        details.maxLines = DETAIL_LINES
        details.ellipsize = TextUtils.TruncateAt.END
        details.setPaddingRelative(0, 0, 0, context.dp(Space.S8))
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(details, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        details.visibility = GONE
        label.isClickable = false
    }

    fun show(activity: ToolActivity) {
        if (activity == shown) return
        shown = activity
        live = null
        label.minHeight = context.dp(Size.CHIP)
        label.show(null)
        label.shines = activity.state == ActivityState.RUNNING
        if (details.text.toString() != activity.detail) details.text = activity.detail
        place()
    }

    fun think(text: String, described: String) {
        shown = null
        if (live != text) {
            live = text
            label.text = text
        }
        if (label.contentDescription != described) label.contentDescription = described
        label.expanded = null
        label.minHeight = context.dp(Size.ROUND_SMALL)
        label.show(AlamosIcon.BRAIN)
        label.shines = true
        label.isClickable = false
        details.visibility = GONE
    }

    private fun place() {
        val activity = shown ?: return
        val opens = activity.detail.isNotEmpty()
        val open = opens && activity.id in expanded
        val name = context.activityLabel(activity)
        if (label.text.toString() != name) label.text = name
        label.contentDescription = if (opens) context.getString(R.string.task_act_details, name) else name
        label.isClickable = opens
        details.visibility = if (open) VISIBLE else GONE
    }

    private companion object {
        const val DETAIL_LINES = 8
    }
}

internal fun iconOf(activity: ToolActivity) = if (activity.web != null) AlamosIcon.BROWSER else when (activity.kind) {
    ActivityKind.APPS_FIND, ActivityKind.DEFAULT_APPS -> AlamosIcon.APPS
    ActivityKind.NOTIFICATIONS -> AlamosIcon.MAIL
    ActivityKind.FOREGROUND_APP, ActivityKind.WIFI_LIST, ActivityKind.OTHER -> AlamosIcon.PHONE
    ActivityKind.LOCATION -> AlamosIcon.BROWSER
    ActivityKind.ACCOUNTS -> AlamosIcon.PERSON
    ActivityKind.TASK_START -> AlamosIcon.PAPER_PLANE
    ActivityKind.TASK_STOP -> AlamosIcon.STOP
    ActivityKind.WAITING -> AlamosIcon.CLOCK
}

internal val ToolActivity.leadsWithName: Boolean
    get() = web == null && kind == ActivityKind.WAITING && state == ActivityState.DONE && agent.isNotBlank()

internal fun Context.stepLabel(activity: ToolActivity): String = activity.web?.let { webLabel(it) } ?: activityLabel(activity)

internal fun Context.activityLabel(activity: ToolActivity): String {
    val running = activity.state != ActivityState.DONE && activity.state != ActivityState.NOT_CONFIRMED
    val name = when (activity.kind) {
        ActivityKind.APPS_FIND -> getString(if (running) R.string.task_act_apps_running else R.string.task_act_apps_done)
        ActivityKind.DEFAULT_APPS -> getString(if (running) R.string.task_act_defaults_running else R.string.task_act_defaults_done)
        ActivityKind.NOTIFICATIONS -> getString(if (running) R.string.task_act_notifications_running else R.string.task_act_notifications_done)
        ActivityKind.FOREGROUND_APP -> getString(if (running) R.string.task_act_foreground_running else R.string.task_act_foreground_done)
        ActivityKind.LOCATION -> getString(if (running) R.string.task_act_location_running else R.string.task_act_location_done)
        ActivityKind.WIFI_LIST -> getString(if (running) R.string.task_act_wifi_running else R.string.task_act_wifi_done)
        ActivityKind.ACCOUNTS -> getString(if (running) R.string.task_act_accounts_running else R.string.task_act_accounts_done)
        ActivityKind.TASK_START -> getString(if (running) R.string.task_act_start_running else R.string.task_act_start_done)
        ActivityKind.TASK_STOP -> getString(if (running) R.string.task_act_stop_running else R.string.task_act_stop_done)
        ActivityKind.OTHER -> getString(if (running) R.string.task_act_other_running else R.string.task_act_other_done)
        ActivityKind.WAITING -> when {
            running && activity.agent.isNotBlank() -> getString(R.string.task_act_waiting_named, activity.agent)
            running -> getString(R.string.task_act_waiting)
            activity.agent.isNotBlank() -> getString(R.string.task_act_waited_named, activity.agent)
            else -> getString(R.string.task_act_waited)
        }
    }
    return when (activity.state) {
        ActivityState.RUNNING, ActivityState.DONE -> name
        ActivityState.NOT_CONFIRMED -> getString(R.string.task_act_not_confirmed, name)
        ActivityState.FAILED -> getString(R.string.task_act_failed, name)
        ActivityState.STOPPED -> getString(R.string.task_act_stopped, name)
    }
}
