package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import app.alamos.ui.setRole
import android.widget.LinearLayout
import app.alamos.ui.AlamosButton
import app.alamos.ui.AlamosChip
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosIconButton
import app.alamos.ui.AlamosText
import app.alamos.ui.cardBackground
import app.alamos.ui.dp
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole
import app.alamos.ui.tokens.Tone

internal class PlanCard(context: Context, onClose: () -> Unit, onTalk: () -> Unit) : LinearLayout(context) {
    var onMenu: () -> Unit = {}
    var onSettings: (android.view.View) -> Unit = {}
    var onAction: (String) -> Unit = {}
    private var more = false
    private val surface = context.cardBackground(fill = AssistantColors.SURFACE)
    private val title = AlamosText(context, TextRole.TITLE, AssistantColors.INK).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        isAccessibilityHeading = true
    }
    private val chip = AlamosChip(context).apply {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val note = AlamosText(context, TextRole.PROSE, AssistantColors.SECONDARY)
    private val choices = ActionRow(context, fills = false, other = AssistantColors.card).apply {
        onAction = { this@PlanCard.onAction(it) }
    }
    private val inset = context.dp(Space.S16)

    private val leave = AlamosIconButton(context, 44).apply { setOnClickListener { onMenu() } }
    private val voice = AlamosIconButton(context, 44).apply {
        setOnClickListener { anchor ->
            if (more) onSettings(anchor) else onTalk()
        }
    }
    private val close = AlamosIconButton(context, Size.ROUND_SMALL).apply { setOnClickListener { onClose() } }
    private var planLayout: Boolean? = null
    private var talks = true

    init {
        orientation = VERTICAL
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            val edge = (context.dp(Size.ROUND) - context.dp(Size.TOUCH_TARGET)) / 2
            addView(leave, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = edge })
            addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(voice, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = edge })
            addView(close)
        }
        leave.show(AlamosIcon.MENU, AssistantColors.quiet, context.getString(R.string.task_open_menu))
        voice.show(AlamosIcon.VOICE, AssistantColors.answer, context.getString(R.string.task_talk))
        close.show(AlamosIcon.CLOSE, AssistantColors.answer, context.getString(R.string.task_close))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(Space.S12)
        })
        addView(note, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(Space.S12)
            marginEnd = context.dp(Space.S8)
        })
        addView(choices, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(Space.S16 - AlamosButton.INSET)
            bottomMargin = -context.dp(AlamosButton.INSET)
        })
        show(null)
    }

    fun talks(on: Boolean) {
        if (talks == on) return
        talks = on
        voice.isEnabled = on
        if (planLayout == false) voice.visibility = if (on) VISIBLE else INVISIBLE
    }

    fun show(state: TaskState?, titled: Boolean = true, named: String? = null) {
        val showsPlan = state != null
        more = named == context.getString(R.string.task_tab_tasks)
        val icon = if (more) AlamosIcon.SETTINGS else if (titled && state == null) AlamosIcon.PHONE else AlamosIcon.VOICE
        voice.show(icon, AssistantColors.quiet, context.getString(if (more) R.string.task_settings else R.string.task_talk))
        title.visibility = if (showsPlan) VISIBLE else INVISIBLE
        if (planLayout != showsPlan) {
            planLayout = showsPlan
            leave.visibility = if (showsPlan) GONE else VISIBLE
            voice.visibility = if (showsPlan) GONE else if (talks) VISIBLE else INVISIBLE
            close.visibility = if (showsPlan) VISIBLE else GONE
            title.gravity = if (showsPlan) Gravity.START else Gravity.CENTER
            title.setRole(if (showsPlan) TextRole.TITLE else TextRole.BODY, AssistantColors.INK)
            background = if (showsPlan) surface else null
            setPaddingRelative(
                if (showsPlan) inset else 0, if (showsPlan) context.dp(Space.S4) else 0,
                if (showsPlan) context.dp(Space.S8) else 0, if (showsPlan) inset else 0,
            )
        }
        val name = state?.title ?: named ?: context.getString(R.string.task_assistant_name)
        if (!TextUtils.equals(title.text, name)) title.text = name
        chip.visibility = if (state == null) GONE else VISIBLE
        val said = state?.cardNote
        if (!TextUtils.equals(note.text, said.orEmpty())) note.text = said.orEmpty()
        note.visibility = if (said == null) GONE else VISIBLE
        val offered = state?.cardActions.orEmpty()
        choices.show(offered)
        choices.visibility = if (offered.isEmpty()) GONE else VISIBLE
        if (state == null) return
        val label = context.getString(
            if (state.status == TaskStatus.RUNNING && state.steps.isEmpty()) R.string.task_planning else state.status.label,
        )
        if (!TextUtils.equals(chip.text, label)) {
            val color = state.status.dot
            chip.show(label, Tone(AssistantColors.CANVAS, color))
        }
    }
}
