package app.alamos.task

import android.content.Context
import app.alamos.ui.AlamosIcon

data class Suggestion(val icon: AlamosIcon, val title: String, val body: String, val prompt: String)

fun defaultSuggestions(context: Context): List<Suggestion> = listOf(
    Suggestion(
        AlamosIcon.NOTES,
        context.getString(R.string.task_suggest_skills_title),
        context.getString(R.string.task_suggest_skills_body),
        context.getString(R.string.task_suggest_skills_prompt),
    ),
    Suggestion(
        AlamosIcon.CLOCK,
        context.getString(R.string.task_suggest_timer_title),
        context.getString(R.string.task_suggest_timer_body),
        context.getString(R.string.task_suggest_timer_prompt),
    ),
    Suggestion(
        AlamosIcon.CHECK,
        context.getString(R.string.task_suggest_saver_title),
        context.getString(R.string.task_suggest_saver_body),
        context.getString(R.string.task_suggest_saver_prompt),
    ),
)
