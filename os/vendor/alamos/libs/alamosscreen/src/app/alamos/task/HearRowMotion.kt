package app.alamos.task

import app.alamos.ui.tokens.Cue
import app.alamos.ui.tokens.Motion

object HearRowMotion {
    const val PARTS = 4
    const val MOVE_DP = 8f

    private val text = Cue(0f, Motion.fade)
    private val row = Cue(140f, Motion.fade)

    val ROW_AT_MS = row.atMs
    val TOTAL_MS = row.after(stagger(PARTS - 1)).endMs

    fun text(atMs: Float): Float = 1f - text.at(atMs)

    fun part(atMs: Float, index: Int): Float = row.at(atMs - stagger(index))

    private fun stagger(index: Int) = index * Motion.STAGGER.toFloat()
}
