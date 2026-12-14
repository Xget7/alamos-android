package app.alamos.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeAnimator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewPropertyAnimator
import android.view.animation.LinearInterpolator
import app.alamos.ui.tokens.Feedback
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Spring
import kotlin.math.abs

fun motionEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

internal fun timeScale(): Float = ValueAnimator.getDurationScale().takeIf { it > 0f } ?: 1f

fun Spring.curve(): TimeInterpolator = TimeInterpolator { progress(it * restMs) }

fun ViewPropertyAnimator.spring(spring: Spring, delayMs: Long = 0L): ViewPropertyAnimator =
    setDuration(spring.restMs).setInterpolator(spring.curve()).setStartDelay(delayMs)

fun View.enter(order: Int = 0, dropDp: Int = Motion.ENTER_DROP) {
    animate().cancel()
    if (!motionEnabled()) {
        alpha = 1f
        translationY = 0f
        return
    }
    alpha = 0f
    translationY = -context.dp(dropDp.toFloat())
    animate().alpha(1f).translationY(0f).spring(Motion.medium, staggerMs(order))
}

fun staggerMs(order: Int): Long = order.coerceIn(0, Motion.STAGGER_ITEMS).toLong() * Motion.STAGGER

fun Animator.spring(spring: Spring) {
    duration = spring.restMs
    interpolator = spring.curve()
}

class SpringValue(private val spring: Spring, start: Float, private val apply: (Float) -> Unit) {
    var target = start
        private set

    private var value = start
    private var moving = spring

    private var from = 0f
    private var speed = 0f
    private var span = 0f
    private var startMs = 0L
    private var frameMs = 0L
    private val clock = TimeAnimator().apply { setTimeListener { _, totalMs, _ -> frame(totalMs) } }

    fun to(next: Float, with: Spring = spring) {
        if (!motionEnabled()) return snap(next)
        val speedNow = if (clock.isRunning) moving.speed(from, speed, elapsed()) else 0f
        moving = with
        target = next
        from = value - next
        speed = speedNow
        span = moving.span(from, speed)
        if (moving.rests(from, speed, span)) return snap(next)
        startMs = frameMs
        if (!clock.isRunning) {
            frameMs = 0L
            startMs = 0L
            clock.start()
        }
    }

    fun snap(next: Float) {
        clock.cancel()
        target = next
        value = next
        speed = 0f
        apply(next)
    }

    fun end() = snap(target)

    private fun elapsed(): Float = (frameMs - startMs) / timeScale()

    private fun frame(totalMs: Long) {
        frameMs = totalMs
        if (!motionEnabled()) return snap(target)
        val at = elapsed()
        val offset = moving.offset(from, speed, at)
        if (moving.rests(offset, moving.speed(from, speed, at), span)) return snap(target)
        value = target + offset
        apply(value)
    }
}

class Timeline(private val step: (Float) -> Unit, private val ended: () -> Unit = {}) {
    private val clock = ValueAnimator().apply {
        interpolator = LinearInterpolator()
        addUpdateListener { step(it.animatedValue as Float) }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) = ended()
        })
    }

    fun run(fromMs: Float, toMs: Float) {
        clock.setFloatValues(fromMs, toMs)
        clock.duration = abs(toMs - fromMs).toLong()
        clock.start()
    }

    fun cancel() = clock.cancel()

    fun end() = clock.end()
}

class PressScale(private val view: View, private val pressedScale: Float) {
    private val scale = SpringValue(Motion.press, 1f) {
        view.scaleX = it
        view.scaleY = it
    }

    fun show(pressed: Boolean) {
        if (pressed) scale.to(pressedScale, Motion.press) else scale.to(1f, Motion.release)
    }

    companion object {
        fun shrink(view: View) = PressScale(view, Feedback.PRESSED_SCALE)

        fun liquid(view: View) = PressScale(view, Feedback.LIQUID_SCALE)
    }
}
