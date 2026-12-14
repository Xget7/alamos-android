package app.alamos.home

import android.content.Context
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextClock
import android.widget.TextView
import app.alamos.ui.HomeShelf
import app.alamos.ui.dp
import app.alamos.ui.setRole
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole
import java.util.Locale
import kotlin.math.roundToInt

class HomeHeader(context: Context) : ViewGroup(context) {
    private val ink = HomeLook.ink(context)

    private val clock = TextClock(context).apply {
        setRole(TextRole.DISPLAY, ink.clock)
        format12Hour = CLOCK_12_HOUR
        format24Hour = CLOCK_24_HOUR
    }

    private val date = TextClock(context).apply {
        setRole(TextRole.BODY, ink.date)
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), DATE_SKELETON)
        format12Hour = pattern
        format24Hour = pattern
    }

    private var shelfTop: Int? = null
    private var shelfInset = 0
    private val shelfChanged: (Int?) -> Unit = { top ->
        shelfTop = top
        if (top == null) reserveShelf(0) else post(::measureShelf)
    }

    private var placedX = UNPLACED
    private var placedY = UNPLACED

    private val shelfLayout = ViewTreeObserver.OnGlobalLayoutListener { measureShelf() }

    private val follow = ViewTreeObserver.OnPreDrawListener {
        place()
        true
    }

    init {
        clipChildren = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(clock)
        addView(date)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(follow)
        viewTreeObserver.addOnGlobalLayoutListener(shelfLayout)
        HomeShelf.attach(shelfChanged)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalLayoutListener(shelfLayout)
        HomeShelf.detach(shelfChanged)
        reserveShelf(0)
        viewTreeObserver.removeOnPreDrawListener(follow)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        clock.measure(free, free)
        date.measure(free, free)
        setMeasuredDimension(
            resolveSize(maxOf(clock.measuredWidth, date.measuredWidth), widthMeasureSpec),
            resolveSize(clock.measuredHeight + date.measuredHeight, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        placedX = UNPLACED
        placedY = UNPLACED
        place()
    }

    private fun launcherView(name: String): View? {
        val id = resources.getIdentifier(name, "id", context.packageName)
        return if (id == 0) null else rootView.findViewById(id)
    }

    private fun measureShelf() {
        val top = shelfTop ?: return
        val dock = launcherView("hotseat") ?: return
        if (!isAttachedToWindow || !dock.isLaidOut) return
        val position = IntArray(2)
        fun labelBottom(view: View): Int {
            if (view.visibility != VISIBLE) return 0
            if (view is ViewGroup) return (0 until view.childCount).maxOfOrNull { labelBottom(view.getChildAt(it)) } ?: 0
            if (view !is TextView || !view.isLaidOut || view.text.isNullOrBlank()) return 0
            view.getLocationOnScreen(position)
            return position[1] + view.height
        }
        val bottom = labelBottom(dock)
        if (bottom > 0) reserveShelf((bottom + shelfInset + context.dp(16) - top).coerceAtLeast(0))
    }

    private fun reserveShelf(inset: Int) {
        val delta = inset - shelfInset
        if (delta == 0) return
        val dock = launcherView("hotseat") ?: return
        val params = dock.layoutParams as? MarginLayoutParams ?: return
        params.bottomMargin += delta
        dock.layoutParams = params
        shelfInset = inset
    }

    private fun place() {
        var x = 0
        var y = 0
        var view: View? = this
        while (view != null) {
            x += view.left
            y += view.top
            view = view.parent as? View
        }
        if (x == placedX && y == placedY) return
        placedX = x
        placedY = y
        put(clock, CLOCK_BASELINE, x, y)
        put(date, DATE_BASELINE, x, y)
    }

    private fun put(text: TextView, baseline: Float, x: Int, y: Int) {
        val left = context.dp(Space.S24) - x
        val top = context.dp(baseline).roundToInt() - text.baseline - y
        text.layout(left, top, left + text.measuredWidth, top + text.measuredHeight)
    }

    companion object {
        const val ROWS = 2
        private const val CLOCK_12_HOUR = "h:mm"
        private const val CLOCK_24_HOUR = "H:mm"
        private const val DATE_SKELETON = "EEEEMMMMd"
        private const val CLOCK_BASELINE = 153.1f
        private const val DATE_BASELINE = 185.7f
        private const val UNPLACED = Int.MIN_VALUE
    }
}
