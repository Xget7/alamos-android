package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.widget.LinearLayout
import app.alamos.ui.AlamosButton
import app.alamos.ui.dp
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.Tone

internal class ActionRow(
    context: Context,
    private val fills: Boolean,
    private val other: Tone = AssistantColors.quiet,
) : LinearLayout(context) {
    var onAction: (String) -> Unit = {}
    private var shown: List<Action> = emptyList()

    fun show(actions: List<Action>) {
        if (actions == shown) return
        shown = actions
        removeAllViews()
        for (action in actions) {
            val button = AlamosButton(context, if (action.primary) AssistantColors.primary else other, CORNER)
            button.text = action.label
            button.setOnClickListener { onAction(action.id) }
            val params = if (fills) LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f) else LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            if (childCount > 0) params.marginStart = context.dp(Space.S8)
            addView(button, params)
        }
    }

    companion object {
        val CORNER = Radius.inner(Radius.R24, Space.S16)
    }
}
