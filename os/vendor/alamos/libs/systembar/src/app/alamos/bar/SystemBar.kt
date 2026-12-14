package app.alamos.bar

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosText
import app.alamos.ui.FrameLoop
import app.alamos.ui.GlassSource
import app.alamos.ui.GlassSurface
import app.alamos.ui.PressScale
import app.alamos.ui.SpringValue
import app.alamos.ui.ThinkingText
import app.alamos.ui.Timeline
import app.alamos.ui.dp
import app.alamos.ui.motionEnabled
import app.alamos.ui.tokens.GlassStyle
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole
import app.alamos.ui.voice.VoiceBars
import app.alamos.ui.voice.clock

class BarApp(val id: String, val label: CharSequence, val icon: Drawable)

class SystemBar(context: Context, private val glass: GlassSource? = null) : FrameLayout(context) {
    var onApp: (String) -> Unit = {}
    var onCollapse: () -> Unit = {}
    var onTalk: () -> Unit = {}
    var onType: () -> Unit = {}
    var onTask: () -> Unit = {}
    var onStop: () -> Unit = {}
    var onDiscard: () -> Unit = {}
    var onPause: () -> Unit = {}

    var level: () -> Float = { 0f }

    private val idle = Group(context)
    private val capture = Group(context)
    private val note = Group(context)

    private val apps = LinearLayout(context)
    private val pills = LinearLayout(context)
    private val task = TaskPill(context, glass)
    private val collapse = BarButton(context, 24, null, 24, 14)
    private val voice = BarButton(context, 64, glass, 37, 22)
    private val keys = BarButton(context, 64, glass, 37, 22)

    private val hear = HearCard(context, glass)
    private val trash = BarButton(context, Size.ROUND_SMALL, null, iconDp = Size.ICON)
    private val pause = BarButton(context, Size.ROUND_SMALL, null, iconDp = Size.ICON)
    private val time = AlamosText(context, TextRole.CAPTION, BarThemes.INK, tabular = true)
    private val bars = VoiceBars(context)
    private val send = BarButton(context, SEND_DP, null, Size.ROUND_SMALL, Size.ICON)
    private val card = ThinkingText(context, TextRole.LABEL, Palette.secondary(BarThemes.INK), BarThemes.INK)

    private val nothing = BarButton(context, Size.BAR_ITEM, glass)
    private val shake = Timeline({ nothing.surface.translationX = dp(NoteMotion.shakeDp(it)) })

    private var shown: BarState? = null
    private var lightness = 0f
    private val recorded = RecordClock()
    private var seconds = -1L

    private val recording = FrameLoop(this, needsMotion = false, ::frame)
    private val themeFade = SpringValue(ThemeMotion.change, 0f) { paint(it) }
    private val absorb = Timeline(::absorbAt)
    private val absorbFrom = FloatArray(RECORD_PARTS)
    private val morph = Timeline({ if (opening) openAt(it) else closeAt(it) }, { layered(squeezed, false) })
    private var opening = true
    private var squeezed = emptyList<View>()
    private var squeezeFrom = FloatArray(0)

    init {
        val slotInset = (dp(Size.TOUCH_TARGET) - dp(Size.BAR_ITEM)) / 2
        val sideInset = dp(if (resources.configuration.screenWidthDp >= 400) 28 else Space.S16)
        val edge = sideInset - slotInset
        val between = dp(GROUP_GAP) - slotInset

        unclip(this)
        apps.gravity = Gravity.CENTER_VERTICAL
        pills.gravity = Gravity.CENTER_VERTICAL
        pills.dividerDrawable = GradientDrawable().apply { setSize(dp(Space.INSIDE_GROUP), 0) }
        pills.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        pills.addView(task, LinearLayout.LayoutParams(WRAP, WRAP, 1f))
        pills.addView(voice, LinearLayout.LayoutParams(WRAP, WRAP))
        pills.addView(keys, LinearLayout.LayoutParams(WRAP, WRAP))
        val right = FrameLayout(context)
        right.addView(pills, LayoutParams(WRAP, MATCH, Gravity.END))
        val home = LinearLayout(context)
        home.addView(collapse, LinearLayout.LayoutParams(WRAP, MATCH))
        home.addView(apps, LinearLayout.LayoutParams(WRAP, MATCH))
        home.addView(right, LinearLayout.LayoutParams(0, MATCH, 1f).apply { marginStart = between })
        for (part in listOf(apps, pills, right, home)) unclip(part)
        idle.addView(
            home,
            LayoutParams(MATCH, MATCH).apply {
                marginStart = edge
                marginEnd = sideInset
            },
        )
        collapse.setOnClickListener { onCollapse() }
        task.setOnClickListener { onTask() }
        voice.setOnClickListener { onTalk() }
        keys.setOnClickListener { onType() }

        val inset = (dp(Size.TOUCH_TARGET) - dp(Size.ROUND_SMALL)) / 2
        val pad = (dp(Size.BAR_ITEM) - dp(Size.ROUND_SMALL)) / 2
        hear.row.addView(trash, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = pad - inset })
        hear.row.addView(pause, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(Space.S4) - 2 * inset })
        hear.row.addView(time, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(Space.S8) - inset })
        hear.row.addView(
            bars,
            LinearLayout.LayoutParams(0, MATCH, 1f).apply {
                marginStart = dp(Space.S8)
                marginEnd = dp(Space.S8)
            },
        )
        hear.row.addView(send, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = pad })
        capture.addView(
            hear,
            LayoutParams(MATCH, WRAP, Gravity.CENTER).apply {
                leftMargin = sideInset - hear.reach
                rightMargin = sideInset - hear.reach
            },
        )
        capture.addView(card, LayoutParams(WRAP, WRAP, Gravity.CENTER))
        trash.setOnClickListener { onDiscard() }
        pause.setOnClickListener { onPause() }
        send.setOnClickListener { onStop() }
        bars.contentDescription = context.getString(R.string.bar_recording)
        card.text = context.getString(R.string.bar_processing)
        card.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        card.visibility = INVISIBLE

        nothing.isClickable = false
        nothing.isFocusable = false
        nothing.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        note.addView(nothing, LayoutParams(WRAP, WRAP, Gravity.CENTER))

        val item = BarThemes.dark.item
        collapse.show(AlamosIcon.CHEVRON_DOWN, context.getString(R.string.bar_collapse), BarThemes.control(false), false)
        voice.show(AlamosIcon.VOICE, context.getString(R.string.bar_talk), item)
        keys.show(AlamosIcon.KEYBOARD, context.getString(R.string.bar_type), item)
        nothing.show(AlamosIcon.MIC_OFF, context.getString(R.string.bar_nothing_heard), item)
        trash.show(AlamosIcon.DISCARD, context.getString(R.string.bar_discard), BarThemes.inner, blurs = false)
        showPause(paused = false)
        send.show(AlamosIcon.PAPER_PLANE, context.getString(R.string.bar_stop), BarThemes.strong, blurs = false)
        bars.ink = BarThemes.INK

        for (group in listOf(idle, capture, note)) {
            unclip(group)
            addView(
                group,
                LayoutParams(MATCH, MATCH).apply {
                    topMargin = dp(ABOVE_ROW)
                    bottomMargin = dp(BELOW_ROW)
                },
            )
            group.show(false, emptyList(), moves = false)
        }
        show(BarState())
    }

    fun showApps(list: List<BarApp>) {
        apps.removeAllViews()
        val gutter = if (resources.configuration.screenWidthDp >= 400) 28 else Space.S16
        val free = resources.configuration.screenWidthDp - 2 * gutter - Size.TOUCH_TARGET - 2 * 64 - Space.S8 - GROUP_GAP
        val slots = (free / Size.TOUCH_TARGET).coerceIn(0, 3)
        for (app in list.take(slots)) {
            val slot = AppSlot(context, app, glass)
            slot.tint(BarThemes.appIcon, false)
            slot.setOnClickListener { onApp(app.id) }
            apps.addView(slot)
        }
    }

    fun show(state: BarState) {
        val before = shown
        if (state == before) return
        shown = state
        val moves = before != null && isShown && motionEnabled()

        if (before?.light != state.light) {
            val target = if (state.light) 1f else 0f
            if (moves) themeFade.to(target) else themeFade.snap(target)
        }
        val theme = BarThemes.at(lightness)
        state.task?.let { task.show(it, theme.item, blurs = theme.blurs) }
        task.visibility = if (state.task != null) VISIBLE else GONE
        keys.visibility = if (state.showsKeyboardPill) VISIBLE else GONE
        keys.isSelected = state.typing
        voice.isSelected = state.voiceSelected
        paint(lightness)

        val mode = state.shownMode
        if (before?.shownMode != mode) {
            val group = mode.group
            for ((part, name) in listOf(idle to BarGroup.IDLE, capture to BarGroup.CAPTURE, note to BarGroup.NOTE)) {
                val shows = group == name
                if (part.active != shows) part.show(shows, if (shows) entering(name, mode) else leaving(name, mode, moves), moves)
            }
            if (group == BarGroup.IDLE) for (part in squeezed) part.translationX = 0f
            showCapture(mode, before?.shownMode, moves)
            shake.cancel()
            nothing.surface.translationX = 0f
            if (mode == BarMode.NOTHING_HEARD && moves) shake.run(0f, NoteMotion.SHAKE_MS.toFloat())
        }
        if (before?.paused != state.paused) {
            showPause(state.paused)
            if (state.paused) {
                recorded.pause(System.nanoTime())
                bars.rest()
            } else {
                recorded.resume(System.nanoTime())
            }
            record()
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(dp(Size.BAR) + paddingBottom, MeasureSpec.EXACTLY))
    }

    override fun onDetachedFromWindow() {
        themeFade.end()
        absorb.cancel()
        morph.cancel()
        shake.cancel()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        recording.visible(isVisible)
    }

    private fun entering(group: BarGroup, mode: BarMode): List<View> = when (group) {
        BarGroup.IDLE -> listOf(collapse.surface) + slots().map { it.surface } + listOf(task.surface, voice.surface, keys.surface)
        BarGroup.CAPTURE -> if (mode == BarMode.PROCESSING) listOf(card) else emptyList()
        BarGroup.NOTE -> listOf(nothing.surface)
    }

    private fun leaving(group: BarGroup, next: BarMode, moves: Boolean): List<View> = when {
        group == BarGroup.CAPTURE -> listOf(card)
        group == BarGroup.IDLE && next == BarMode.CAPTURE && moves -> emptyList()
        else -> entering(group, BarMode.IDLE)
    }

    private fun paint(value: Float) {
        lightness = value
        val theme = BarThemes.at(value)
        nothing.tint(theme.item, theme.blurs)
        hear.tint(theme.item, theme.blurs)
        val control = BarThemes.control(shown?.light == true)
        collapse.tint(control, false)
        val listens = shown?.voiceSelected == true
        voice.tint(if (listens) theme.strong else control, blurs = false)
        val typing = shown?.typing == true
        keys.tint(if (typing) theme.strong else control, blurs = false)
        if (shown?.task != null) task.tint(theme.item, theme.blurs)
    }

    private fun showCapture(mode: BarMode, before: BarMode?, moves: Boolean) {
        absorb.cancel()
        morph.cancel()
        val records = mode == BarMode.CAPTURE
        for (button in listOf(trash, pause, send)) button.isEnabled = records
        if (mode != BarMode.PROCESSING) card.stop()
        val placed = hear.isLaidOut && capture.width > 0
        when (mode) {
            BarMode.CAPTURE -> {
                for (part in recordParts()) {
                    part.translationX = 0f
                    part.scaleX = 1f
                    part.scaleY = 1f
                }
                card.visibility = INVISIBLE
                bars.rest()
                recorded.start(System.nanoTime())
                seconds = -1
                time.text = clock(0)
                if (moves && before != BarMode.PROCESSING && placed) {
                    squeeze(if (before?.group == BarGroup.IDLE) entering(BarGroup.IDLE, BarMode.IDLE).filter { it.isShown } else emptyList())
                    morph(true, HearMotion.OPEN_MS)
                } else {
                    openAt(HearMotion.OPEN_MS.toFloat())
                }
            }
            BarMode.PROCESSING -> {
                card.visibility = VISIBLE
                if (moves && before == BarMode.CAPTURE && placed) {
                    val middle = capture.width / 2f
                    recordParts().forEachIndexed { index, part -> absorbFrom[index] = middle - centerIn(part, capture) }
                    card.alpha = 0f
                    card.start()
                    absorb.run(0f, ThinkMotion.TOTAL_MS.toFloat())
                } else {
                    hideHear()
                    card.start()
                }
            }
            else -> if (moves && before == BarMode.CAPTURE && placed) morph(false, HearMotion.CLOSE_MS) else hideHear()
        }
        record()
    }

    private fun squeeze(parts: List<View>) {
        val middle = idle.width / 2f
        layered(squeezed, false)
        squeezed = parts
        squeezeFrom = FloatArray(parts.size) { middle - centerIn(parts[it], idle) }
    }

    private fun morph(opens: Boolean, millis: Long) {
        opening = opens
        if (opens) layered(squeezed, true)
        if (opens) openAt(0f) else closeAt(0f)
        morph.run(0f, millis.toFloat())
    }

    private fun openAt(elapsedMs: Float) {
        val pull = HearMotion.compress.at(elapsedMs)
        val small = 1f - (1f - ThinkMotion.ABSORB_SCALE) * pull
        squeezed.forEachIndexed { index, part ->
            part.translationX = squeezeFrom[index] * pull
            part.scaleX = small
            part.scaleY = small
            part.alpha = 1f - pull
        }
        if (elapsedMs >= HearMotion.OPEN_MS) {
            hear.whole()
            for (part in recordParts()) part.alpha = 1f
            return
        }
        val h = hear.faceHeight.toFloat()
        val pop = HearMotion.pill.at(elapsedMs)
        val tall = h * mix(HearMotion.PILL_FROM, 1f, pop)
        val grow = HearMotion.grow.at(elapsedMs)
        centred(mix(tall, hear.faceWidth.toFloat(), grow), tall, pop)
        recordParts().forEachIndexed { index, part -> part.alpha = HearMotion.content(elapsedMs, index) }
    }

    private fun closeAt(elapsedMs: Float) {
        val gone = HearMotion.closeContent.at(elapsedMs)
        for (part in recordParts()) part.alpha = 1f - gone
        val h = hear.faceHeight.toFloat()
        val shrink = HearMotion.closeShrink.at(elapsedMs)
        centred(mix(hear.faceWidth.toFloat(), h, shrink), h, 1f - HearMotion.closeFade.at(elapsedMs))
    }

    private fun centred(wide: Float, tall: Float, fill: Float) {
        val x = hear.faceWidth / 2f
        val y = hear.faceHeight / 2f
        hear.shape(x - wide / 2f, y - tall / 2f, x + wide / 2f, y + tall / 2f, fill)
    }

    private fun hideHear() {
        for (part in recordParts()) part.alpha = 0f
        hear.shape(0f, 0f, 0f, 0f, 0f)
    }

    private fun absorbAt(elapsedMs: Float) {
        val pull = ThinkMotion.absorb.at(elapsedMs)
        val scale = 1f - (1f - ThinkMotion.ABSORB_SCALE) * pull
        recordParts().forEachIndexed { index, part ->
            part.translationX = absorbFrom[index] * pull
            part.scaleX = scale
            part.scaleY = scale
            part.alpha = 1f - pull
        }
        val w = hear.faceWidth.toFloat()
        val h = hear.faceHeight.toFloat()
        val half = mix(w, h, pull) / 2f
        val fade = ThinkMotion.crossfade.at(elapsedMs)
        hear.shape(w / 2f - half, 0f, w / 2f + half, h, 1f - fade)
        val size = ThinkMotion.CARD_FROM + (1f - ThinkMotion.CARD_FROM) * ThinkMotion.card.at(elapsedMs)
        card.alpha = fade
        card.scaleX = size
        card.scaleY = size
    }

    private fun centerIn(view: View, ancestor: View): Float {
        var left = view.width / 2f
        var at: View = view
        while (at !== ancestor) {
            left += at.left
            at = at.parent as? View ?: return left
        }
        return left
    }

    private fun recordParts(): List<View> = listOf(trash.surface, pause.surface, time, bars, send.surface)

    private fun showPause(paused: Boolean) {
        val icon = if (paused) AlamosIcon.VOICE else AlamosIcon.PAUSE
        val name = context.getString(if (paused) R.string.bar_resume else R.string.bar_pause)
        pause.show(icon, name, BarThemes.inner, blurs = false)
    }

    private fun record() {
        recording.wanted = shown?.records == true
    }

    private fun frame(nanos: Long, gapNanos: Long) {
        bars.advance(level(), gapNanos / NANOS, motionEnabled())
        val passed = (recorded.nanos(nanos) / NANOS).toLong()
        if (passed != seconds) {
            seconds = passed
            time.text = clock(passed)
        }
    }

    private fun dp(value: Int) = context.dp(value)

    private fun dp(value: Float) = context.dp(value)

    private fun slots(): List<AppSlot> = List(apps.childCount) { apps.getChildAt(it) as AppSlot }

    private fun unclip(group: ViewGroup) {
        group.clipChildren = false
        group.clipToPadding = false
    }

    private class Group(context: Context) : FrameLayout(context) {
        var active = true
            private set

        private var items = emptyList<View>()
        private var entering = false
        private var leaveFrom = FloatArray(0)
        private val move = context.dp(GroupMotion.MOVE_DP)
        private val motion = Timeline(::step) {
            layered(items, false)
            if (!active) visibility = INVISIBLE
        }

        fun show(shows: Boolean, parts: List<View>, moves: Boolean) {
            active = shows
            importantForAccessibility = if (shows) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            motion.cancel()
            items = parts
            if (shows) {
                visibility = VISIBLE
                entering = true
                if (!moves) return step(GroupMotion.enterMillis(parts.size).toFloat())
                step(0f)
                start(GroupMotion.enterMillis(parts.size))
            } else if (moves && visibility == VISIBLE) {
                entering = false
                leaveFrom = FloatArray(parts.size) { parts[it].alpha }
                start(GroupMotion.LEAVE_MS)
            } else {
                visibility = INVISIBLE
            }
        }

        private fun start(millis: Long) {
            layered(items, true)
            motion.run(0f, millis.toFloat())
        }

        private fun step(elapsedMs: Float) {
            items.forEachIndexed { index, item ->
                val shown: Float
                val placed: Float
                if (entering) {
                    shown = GroupMotion.enterAlpha(elapsedMs, index)
                    placed = GroupMotion.enterMove(elapsedMs, index)
                } else {
                    shown = leaveFrom[index] * (1f - GroupMotion.leaveAlpha(elapsedMs))
                    placed = 1f - GroupMotion.leaveMove(elapsedMs)
                }
                item.alpha = shown
                item.translationY = move * (1f - placed)
                val scale = GroupMotion.SMALL_SCALE + (1f - GroupMotion.SMALL_SCALE) * placed
                item.scaleX = scale
                item.scaleY = scale
            }
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean = active && super.dispatchTouchEvent(event)
    }

    private class AppSlot(context: Context, app: BarApp, private val glass: GlassSource?) : FrameLayout(context) {
        val surface = GlassSurface(context)
        private val icon = ImageView(context)
        private val press = PressScale.liquid(this)
        private var pressedShown = false
        private var touchX = 0f
        private var touchY = 0f

        init {
            isClickable = true
            isFocusable = true
            clipChildren = false
            contentDescription = app.label
            icon.setImageDrawable(app.icon)
            icon.scaleType = ImageView.ScaleType.FIT_XY
            surface.cornerDp = Radius.FULL
            val glyph = context.dp(30)
            surface.addView(icon, LayoutParams(glyph, glyph, Gravity.CENTER))
            val size = context.dp(36)
            addView(surface, LayoutParams(size, size, Gravity.CENTER))
        }

        fun tint(style: GlassStyle, blurs: Boolean) {
            surface.style = style
            surface.source = if (blurs) glass else null
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                touchX = event.x - surface.left
                touchY = event.y - surface.top
            }
            return super.onTouchEvent(event)
        }

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val target = MeasureSpec.makeMeasureSpec(context.dp(Size.TOUCH_TARGET), MeasureSpec.EXACTLY)
            super.onMeasure(target, target)
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            if (isPressed == pressedShown) return
            pressedShown = isPressed
            press.show(isPressed)
            surface.glow(touchX, touchY, isPressed)
        }
    }

    private companion object {
        const val MATCH = LayoutParams.MATCH_PARENT
        const val WRAP = LayoutParams.WRAP_CONTENT
        const val GROUP_GAP = Space.S12
        const val RECORD_PARTS = 5
        const val SEND_DP = 56
        const val ABOVE_ROW = Space.S4
        const val BELOW_ROW = Space.S4
        const val NANOS = 1e9f
    }
}

private fun layered(parts: List<View>, on: Boolean) {
    val type = if (on) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
    for (part in parts) {
        (part as? GlassSurface)?.holdsBackdrop = on
        if (part.layerType != type) part.setLayerType(type, null)
    }
}
