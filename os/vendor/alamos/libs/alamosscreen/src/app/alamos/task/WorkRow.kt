package app.alamos.task

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosText
import app.alamos.ui.ShineLabel
import app.alamos.ui.dp
import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.TextRole

internal class WorkRow(
    context: Context,
    private val now: () -> Long,
    private val onToggle: (String) -> Unit,
) : LinearLayout(context) {
    private val label = ShineLabel(context, TextRole.ACTIVITY, AssistantColors.RECEIPT, AssistantColors.INK, tabular = true)
    private var item: WorkItem? = null
    private var described = ""
    private val tick = Runnable { render() }

    init {
        orientation = VERTICAL
        label.gravity = Gravity.CENTER_VERTICAL
        label.minHeight = context.dp(Size.ROUND_SMALL)
        label.maxLines = 1
        label.ellipsize = TextUtils.TruncateAt.END
        label.setOnClickListener { item?.takeIf { it.steps.isNotEmpty() }?.let { onToggle(it.key) } }
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun show(next: WorkItem, liveDescription: String) {
        if (next == item && liveDescription == described) return
        item = next
        described = liveDescription
        render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        render()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        render()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        render()
    }

    private fun render() {
        val shown = item ?: return
        removeCallbacks(tick)
        val span = shown.span
        val at = now()
        val running = span != null && span.endedAt == null
        if (span != null && running && isShown && windowVisibility == VISIBLE) {
            postDelayed(tick, MS_PER_SECOND - (at - span.startedAt).coerceAtLeast(0L) % MS_PER_SECOND)
        }
        val step = shown.steps.lastOrNull()
        val active = shown.live ?: step?.takeIf { running }?.let { context.stepLabel(it) }
        val name = active ?: shown.steps.takeIf { it.isNotEmpty() }?.let { context.summaryLabel(it) }
        val text = when {
            name == null -> context.getString(if (running) R.string.task_working_for else R.string.task_worked_for, timeOf(span, at))
            running -> context.getString(R.string.task_row_time, name, timeOf(span, at))
            else -> name
        }
        if (label.text.toString() != text) label.text = text
        label.accessibilityLiveRegion = if (name == null) ACCESSIBILITY_LIVE_REGION_NONE else ACCESSIBILITY_LIVE_REGION_POLITE
        label.show(
            when {
                shown.live != null -> AlamosIcon.BRAIN
                step == null -> null
                else -> iconOf(if (running) step else shown.steps.first())
            },
        )
        label.shines = shown.live != null || running && step?.let { it.state == ActivityState.RUNNING || it.web?.state == WebState.RUNNING } == true
        val opens = shown.steps.isNotEmpty()
        label.expanded = if (opens) shown.opened else null
        label.isClickable = opens
        val spoken = if (shown.live != null) described.ifEmpty { shown.live } else name ?: text
        val description = when {
            !opens -> spoken
            shown.opened -> context.getString(R.string.task_steps_hide, spoken)
            else -> context.getString(R.string.task_steps_show, spoken)
        }
        if (label.contentDescription != description) label.contentDescription = description
    }

    private fun timeOf(span: WorkSpan?, at: Long): String {
        val elapsed = span?.let { elapsedOf(it, at) } ?: Elapsed(0, 0)
        return if (elapsed.minutes == 0) context.getString(R.string.task_elapsed_seconds, elapsed.seconds)
            else context.getString(R.string.task_elapsed_minutes, elapsed.minutes, elapsed.seconds)
    }
}

internal fun Context.summaryLabel(steps: List<ToolActivity>): String {
    val summary = summaryOf(steps)
    val locale = resources.configuration.locales[0]
    val first = stepLabel(summary.named.first())
    val second = summary.named.getOrNull(1)?.let { step ->
        stepLabel(step).let { label -> if (step.leadsWithName) label else label.replaceFirstChar { it.lowercase(locale) } }
    }
    return when {
        second == null -> first
        summary.more == 0 -> getString(R.string.task_steps_two, first, second)
        else -> resources.getQuantityString(R.plurals.task_steps_more, summary.more, first, second, summary.more)
    }
}

internal class TurnLine(context: Context) : AlamosText(context, TextRole.ACTIVITY, AssistantColors.RECEIPT) {
    init {
        maxLines = LINES
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
        minHeight = context.dp(Size.CHIP)
    }

    fun show(value: String) {
        val text = value.trim()
        if (this.text.toString() != text) this.text = text
    }

    private companion object {
        const val LINES = 2
    }
}
