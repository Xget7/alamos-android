package app.alamos.task

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import app.alamos.ui.AlamosText
import app.alamos.ui.dp
import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.TextRole
import java.util.Date
import java.util.TimeZone

internal class EntryList(context: Context, private val now: () -> Long) : ScrollView(context) {
    var onTask: (TaskEntry) -> Unit = {}

    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var tasks: List<TaskEntry>? = null
    private var dirty = true

    init {
        column.isFocusableInTouchMode = true
        isVerticalScrollBarEnabled = false
        setBackgroundColor(AssistantColors.CANVAS)
        clipToPadding = false
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun show() {
        scrollTo(0, 0)
        if (dirty) render()
    }

    fun tasks(next: List<TaskEntry>) {
        if (next == tasks) return
        tasks = next
        changed()
    }

    fun progress(state: TaskState) {
        val entries = tasks ?: return
        val index = entries.indexOfFirst { it.id == state.taskId }
        if (index < 0) return
        val entry = entries[index]
        val detail = (state.result as? SummaryResult)?.text ?: state.step.ifBlank { entry.detail }
        val next = entry.copy(status = state.status, detail = detail)
        if (next == entry) return
        tasks(entries.toMutableList().apply { set(index, next) })
    }

    private fun changed() {
        dirty = true
        if (visibility == VISIBLE) render()
    }

    private fun render() {
        dirty = false
        column.removeAllViews()
        val entries = tasks ?: return
        val title = AlamosText(context, TextRole.TITLE, AssistantColors.INK).apply {
            setText(R.string.task_tab_tasks)
            isAccessibilityHeading = true
        }
        column.addView(title)
        if (entries.isEmpty()) {
            column.addView(AlamosText(context, TextRole.STATUS, AssistantColors.SECONDARY).apply {
                setText(R.string.task_jobs_empty)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) })
            return
        }
        val groups = entries.sortedByDescending { it.at }.groupBy {
            if (it.status == TaskStatus.RUNNING || it.status == TaskStatus.PROPOSED) R.string.task_jobs_active else R.string.task_jobs_previous
        }
        for (group in listOf(R.string.task_jobs_active, R.string.task_jobs_previous)) {
            val jobs = groups[group] ?: continue
            column.addView(AlamosText(context, TextRole.LABEL, AssistantColors.SECONDARY).apply {
                setText(group)
                isAccessibilityHeading = true
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(20) })
            jobs.forEach(::row)
        }
    }

    private fun row(entry: TaskEntry) {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(AssistantColors.SURFACE)
                cornerRadius = context.dp(18f)
            }
            val inset = context.dp(16)
            setPadding(inset, context.dp(12), inset, context.dp(12))
            isFocusable = true
            setOnClickListener { onTask(entry) }
        }
        val metadata = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        metadata.addView(View(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(entry.status.dot) }
        }, LinearLayout.LayoutParams(context.dp(7), context.dp(7)).apply { marginEnd = context.dp(6) })
        metadata.addView(AlamosText(context, TextRole.RECEIPT, AssistantColors.SECONDARY).apply { setText(entry.status.label) },
            LinearLayout.LayoutParams(0, -2, 1f))
        metadata.addView(AlamosText(context, TextRole.RECEIPT, AssistantColors.RECEIPT).apply {
            text = context.getString(R.string.task_entry_caption, dayOf(entry.at), timeOf(entry.at))
        })
        card.addView(metadata)
        card.addView(AlamosText(context, TextRole.BODY, AssistantColors.INK).apply {
            text = entry.title
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(5) })
        if (entry.detail.isNotBlank() && entry.detail != entry.title) card.addView(
            AlamosText(context, TextRole.STATUS, AssistantColors.SECONDARY).apply {
                text = entry.detail
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(3) })
        column.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
    }

    private fun dayOf(at: Long): String = when (daysBefore(at, now()) { TimeZone.getDefault().getOffset(it) }) {
        0 -> context.getString(R.string.task_day_today)
        1 -> context.getString(R.string.task_day_yesterday)
        else -> DateFormat.getMediumDateFormat(context).format(Date(at))
    }

    private fun timeOf(at: Long): String = DateFormat.getTimeFormat(context).format(Date(at))
}
