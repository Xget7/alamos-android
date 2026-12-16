package app.alamos.ui

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import app.alamos.ui.tokens.Motion
import kotlin.math.max

class AlamosColumn(context: Context) : LinearLayout(context) {
    private val spans = HashMap<View, ColumnSpan>()
    private val leaving = HashSet<View>()

    init {
        orientation = VERTICAL
    }

    fun leave(child: View) {
        spans.remove(child)
        if (!motionEnabled() || !child.isShown) return removeView(child)
        child.animate().cancel()
        overlay.add(child)
        leaving += child
        child.animate().alpha(0f).spring(Motion.fade).withEndAction {
            overlay.remove(child)
            leaving -= child
        }
    }

    fun clearLeaving() {
        for (ghost in leaving) {
            ghost.animate().cancel()
            overlay.remove(ghost)
        }
        leaving.clear()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val slides = motionEnabled()
        val shift = if (slides) clampOf(b - t) else 0
        val motion = ColumnMotion(shift)
        var showing = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) {
                spans.remove(child)
                continue
            }
            showing++
            val span = ColumnSpan(child.top, child.height)
            val old = spans.put(child, span)
            if (old == null || !slides) continue
            slide(child, motion.slide(from = old, to = span))
        }
        if (shift != 0) for (ghost in leaving) slide(ghost, -shift)
        if (spans.size > showing) spans.keys.retainAll { it.parent === this && it.visibility != GONE }
    }

    private fun slide(view: View, by: Int) {
        if (by == 0) return
        view.translationY += by
        view.animate().translationY(0f).spring(Motion.medium)
    }

    private fun clampOf(height: Int): Int {
        val scroll = parent as? ScrollView ?: return 0
        val room = scroll.height - scroll.paddingTop - scroll.paddingBottom
        return scroll.scrollY - scroll.scrollY.coerceIn(0, max(0, height - room))
    }
}
