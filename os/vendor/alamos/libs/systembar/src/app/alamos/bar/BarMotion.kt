package app.alamos.bar

import app.alamos.ui.tokens.Cue
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Spring
import kotlin.math.ceil

object GroupMotion {
    const val ENTER_DELAY_MS = 100L
    const val MOVE_DP = 8f
    const val SMALL_SCALE = 0.5f

    private val fadeIn = Cue(ENTER_DELAY_MS.toFloat(), Motion.small)
    private val moveIn = Cue(ENTER_DELAY_MS.toFloat(), Motion.medium)
    private val fadeOut = Cue(0f, Motion.fade)
    private val moveOut = Cue(0f, Motion.small)

    val LEAVE_MS = endOf(fadeOut, moveOut)

    fun enterMillis(items: Int): Long =
        if (items <= 0) 0L else endOf(fadeIn.after(stagger(items - 1)), moveIn.after(stagger(items - 1)))

    fun enterAlpha(elapsedMs: Float, index: Int): Float = fadeIn.at(elapsedMs - stagger(index))

    fun enterMove(elapsedMs: Float, index: Int): Float = moveIn.at(elapsedMs - stagger(index))

    fun leaveAlpha(elapsedMs: Float): Float = fadeOut.at(elapsedMs)

    fun leaveMove(elapsedMs: Float): Float = moveOut.at(elapsedMs)

    private fun stagger(index: Int) = index * Motion.STAGGER.toFloat()
}

object ThinkMotion {
    const val ABSORB_SCALE = 0.2f
    const val CARD_FROM = 0.3f

    val absorb = Cue(0f, Motion.small)
    val card = Cue(200f, Motion.medium)
    val crossfade = Cue(200f, Motion.fade)

    val TOTAL_MS = endOf(absorb, card, crossfade)
}

object HearMotion {
    const val PILL_FROM = 0.6f
    const val CONTENT_PARTS = 5

    val compress = Cue(0f, Motion.small)
    val pill = Cue(150f, Motion.fade)
    val grow = Cue(250f, Motion.medium)
    val contentIn = Cue(380f, Motion.fade)

    val OPEN_MS = endOf(compress, pill, grow, contentIn.after(stagger(CONTENT_PARTS - 1)))

    fun content(elapsedMs: Float, index: Int): Float = contentIn.at(elapsedMs - stagger(index))

    val closeContent = Cue(0f, Motion.fade)
    val closeShrink = Cue(0f, Motion.small)
    val closeFade = Cue(180f, Motion.fade)

    val CLOSE_MS = endOf(closeContent, closeShrink, closeFade)

    private fun stagger(index: Int) = index * Motion.STAGGER.toFloat()
}

object NoteMotion {
    const val SHAKE_DELAY_MS = 200f
    const val OUT_DP = -6f
    const val ACROSS_DP = 5f
    const val REST_DP = 0f

    val swing = Spring(150)
    val settle = Motion.fade

    private val out = Cue(SHAKE_DELAY_MS, swing)
    private val across = out.after(swing.durationMs.toFloat())
    private val back = Cue(across.atMs + swing.durationMs, settle)

    val steps = listOf(OUT_DP to out, ACROSS_DP to across, REST_DP to back)

    val SHAKE_MS = endOf(back)

    fun shakeDp(elapsedMs: Float): Float {
        var from = REST_DP
        var at = REST_DP
        for ((to, cue) in steps) {
            at += (to - from) * cue.at(elapsedMs)
            from = to
        }
        return at
    }
}

object ThemeMotion {
    val change = Motion.medium
}

private fun endOf(vararg cues: Cue): Long = ceil(cues.maxOf { it.endMs }).toLong()
