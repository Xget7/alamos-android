package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.view.Gravity
import android.graphics.Color
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosIconButton
import app.alamos.ui.tokens.Tone
import android.widget.LinearLayout
import app.alamos.ui.AlamosText
import app.alamos.ui.dp
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

/** Shows the latest step until the user selects an earlier one. */
internal class StepHistory(context: Context) : LinearLayout(context) {
    var onBrowse: () -> Unit = {}
    val pastStep: StepSnapshot? get() = steps.getOrNull(selected)?.takeIf { selected != latest }
    private val back = arrow(R.string.task_step_previous, -1)
    private val forward = arrow(R.string.task_step_next, 1)
    private val counter = AlamosText(context, TextRole.CAPTION, AssistantColors.SECONDARY)
    private var live = false
    private val photo = StepPhoto(context, 254)
    private val lanes = LinearLayout(context)
    private var screens = emptyList<ScreenProgress>()
    private var steps = emptyList<StepSnapshot>()
    private var selected = -1
    private val latest get() = if (screens.isEmpty()) steps.lastIndex else steps.size

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val navigation = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            isBaselineAligned = false
            addView(back)
            counter.gravity = Gravity.CENTER
            addView(counter, LayoutParams(LayoutParams.WRAP_CONTENT, context.dp(Size.TOUCH_TARGET)))
            addView(forward)
        }
        addView(navigation, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(photo, row())
        addView(lanes, row())
    }

    private fun arrow(label: Int, offset: Int) =
        AlamosIconButton(context, Size.ROUND).apply {
            show(AlamosIcon.CHEVRON_DOWN, Tone(Color.TRANSPARENT, AssistantColors.INK), context.getString(label))
            rotation = -90f * offset
            val size = context.dp(Size.TOUCH_TARGET)
            layoutParams = LayoutParams(size, size)
            setPadding(0, 0, 0, 0)
            setOnClickListener {
                select(selected + offset)
                onBrowse()
            }
        }

    fun show(next: List<StepSnapshot>, running: Boolean = false, progress: List<ScreenProgress> = emptyList()) {
        if (steps == next && live == running && screens == progress) return
        val previous = steps.getOrNull(selected)
        val followLatest = selected == latest
        screens = progress
        steps = next
        live = running
        val retained = if (followLatest) -1 else steps.indexOfFirst { it.number == previous?.number }
        select(if (retained >= 0) retained else latest)
    }

    private fun select(index: Int) {
        selected = index
        val step = steps.getOrNull(index)
        back.isEnabled = index > 0
        forward.isEnabled = index in 0 until latest
        back.alpha = if (back.isEnabled) 1f else 0.35f
        forward.alpha = if (forward.isEnabled) 1f else 0.35f
        val split = selected == latest && screens.isNotEmpty()
        counter.text = if (split) context.getString(R.string.task_screen_count, screens.size) else step?.let {
            context.getString(R.string.task_step_number, it.number)
        }.orEmpty()
        counter.contentDescription = step?.let { listOf(counter.text, it.title, it.status).joinToString(", ") }
        getChildAt(0).visibility = if (steps.isEmpty()) GONE else VISIBLE
        lanes.visibility = if (split) VISIBLE else GONE
        photo.visibility = if (split) GONE else VISIBLE
        photo.show(step.takeUnless { split })
        while (lanes.childCount > (if (split) screens.size else 0)) lanes.removeViewAt(lanes.childCount - 1)
        if (split) screens.forEachIndexed { position, screen ->
            val view = lanes.getChildAt(position) as? ScreenColumn ?: ScreenColumn(context).also {
                lanes.addView(it, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (position > 0) marginStart = context.dp(Space.S8)
                })
            }
            view.show(screen, live)
        }
    }

    private fun row() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

}

private class ScreenColumn(context: Context) : LinearLayout(context) {
    private val name = AlamosText(context, TextRole.CAPTION, AssistantColors.SECONDARY)
    private val photo = StepPhoto(context, 191)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        name.gravity = Gravity.CENTER
        addView(name)
        addView(photo, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(Space.S8)
        })
    }

    fun show(screen: ScreenProgress, running: Boolean) {
        name.text = screen.app
        val activity = screen.active?.takeIf { running } ?: screen.last?.status ?: context.getString(
            if (running) R.string.task_step_waiting else R.string.task_step_no_result,
        )
        name.contentDescription = "${screen.app}, $activity"
        photo.show(screen.last)
    }
}
