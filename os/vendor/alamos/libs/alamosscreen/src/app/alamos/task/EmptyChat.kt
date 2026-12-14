package app.alamos.task

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import app.alamos.ui.AlamosText
import app.alamos.ui.dp
import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

internal class EmptyChat(context: Context) : LinearLayout(context) {
    val stack = SuggestionStack(context)

    private val greeting = AlamosText(context, TextRole.GREETING, AssistantColors.INK).apply {
        gravity = Gravity.CENTER
        isAccessibilityHeading = true
    }
    private val question = AlamosText(context, TextRole.GREETING, AssistantColors.SECONDARY).apply { gravity = Gravity.CENTER }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        addView(greeting, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(question, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(Space.S4) })
        addView(stack, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(Space.S24) })
    }

    fun show(part: DayPart, name: String?, cards: List<Suggestion>) {
        greeting.text = if (name.isNullOrBlank()) context.getString(R.string.task_hello)
            else context.getString(R.string.task_greeting_named, context.getString(R.string.task_hello), name.trim())
        question.text = context.getString(R.string.task_working_on)
        stack.show(cards)
    }
}
